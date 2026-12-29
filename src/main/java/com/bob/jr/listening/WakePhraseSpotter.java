package com.bob.jr.listening;

import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;
import com.sedmelluq.discord.lavaplayer.natives.opus.OpusDecoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Listens for people saying "Hey Bob". Everything happens on this machine, and audio is only ever held in memory.
 */
public class WakePhraseSpotter {

    private static final Logger logger = LoggerFactory.getLogger(WakePhraseSpotter.class);
    // "Hey Bob" in the pieces the model knows. A higher number after # means fewer false alarms but more misses.
    private static final String WAKE_PHRASE = "\u2581HE Y \u2581BO B :1.0 #0.25";
    private static final List<String> MODEL_FILES = List.of("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt");
    // the model wants 16kHz, which Opus can decode to directly
    private static final int SAMPLE_RATE = 16_000;
    private static final int MAX_FRAME_SAMPLES = SAMPLE_RATE * 120 / 1000;
    private static final int MAX_PACKET_BYTES = 2048;
    // about 10 seconds of one person talking
    private static final int MAX_WAITING_PACKETS = 500;
    private static final long PAUSE_NANOS = Duration.ofMillis(400).toNanos();
    // the model only recognises the end of a phrase once it has heard what follows
    private static final float[] TRAILING_SILENCE = new float[SAMPLE_RATE * 8 / 10];

    private final Consumer<Speaker> onWakePhrase;
    private final BlockingQueue<Packet> packets = new ArrayBlockingQueue<>(MAX_WAITING_PACKETS);
    private boolean started;

    // only used by the listening thread
    private final Map<Speaker, Utterance> utterances = new HashMap<>();
    private final ByteBuffer opusBuffer = ByteBuffer.allocateDirect(MAX_PACKET_BYTES);
    private final ShortBuffer sampleBuffer = ByteBuffer.allocateDirect(MAX_FRAME_SAMPLES * Short.BYTES)
            .order(ByteOrder.nativeOrder()).asShortBuffer();
    private KeywordSpotter model;

    /**
     * @param onWakePhrase called on the listening thread, so it must not block
     */
    public WakePhraseSpotter(final Consumer<Speaker> onWakePhrase) {
        this.onWakePhrase = onWakePhrase;
    }

    /**
     * Loads the model, unless it already is. It takes about 100MB, so only call this once someone wants it.
     */
    public synchronized void start() {
        if (started) {
            return;
        }
        model = loadModel();
        final var thread = new Thread(this::listen, "wake-phrase");
        thread.setDaemon(true);
        thread.start();
        started = true;
    }

    /**
     * Queues 20ms or so of someone's audio, or drops it if we've fallen behind.
     */
    public void accept(final Speaker speaker, final byte[] opus) {
        packets.offer(new Packet(speaker, opus));
    }

    private void listen() {
        while (true) {
            try {
                final var packet = packets.poll(100, TimeUnit.MILLISECONDS);
                if (packet != null) {
                    hear(packet);
                }
                finishPausedUtterances();
            } catch (final InterruptedException e) {
                return;
            } catch (final RuntimeException e) {
                logger.warn("Couldn't process someone's voice: {}", e.toString());
            }
        }
    }

    private void hear(final Packet packet) {
        if (packet.opus().length == 0 || packet.opus().length > MAX_PACKET_BYTES) {
            return;
        }
        final var utterance = utterances.computeIfAbsent(packet.speaker(), speaker -> new Utterance());
        utterance.lastHeard = System.nanoTime();
        opusBuffer.clear().put(packet.opus()).flip();
        utterance.decoder.decode(opusBuffer, sampleBuffer);
        final var samples = new float[sampleBuffer.remaining()];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = sampleBuffer.get(i) / 32768f;
        }
        spot(packet.speaker(), utterance, samples);
    }

    /**
     * Discord sends nothing while someone is quiet, so a gap means they've stopped talking.
     */
    private void finishPausedUtterances() {
        final var iterator = utterances.entrySet().iterator();
        while (iterator.hasNext()) {
            final var entry = iterator.next();
            final var utterance = entry.getValue();
            if (System.nanoTime() - utterance.lastHeard > PAUSE_NANOS) {
                iterator.remove();
                try {
                    spot(entry.getKey(), utterance, TRAILING_SILENCE);
                } finally {
                    utterance.close();
                }
            }
        }
    }

    private void spot(final Speaker speaker, final Utterance utterance, final float[] samples) {
        utterance.stream.acceptWaveform(samples, SAMPLE_RATE);
        while (model.isReady(utterance.stream)) {
            model.decode(utterance.stream);
            if (!model.getResult(utterance.stream).getKeyword().isEmpty()) {
                model.reset(utterance.stream);
                onWakePhrase.accept(speaker);
            }
        }
    }

    private static KeywordSpotter loadModel() {
        Path directory = null;
        try {
            // the native library can only read real files
            directory = Files.createTempDirectory("bob-jr-wake-phrase-");
            for (final String file : MODEL_FILES) {
                try (var resource = WakePhraseSpotter.class.getResourceAsStream("/wakeword/" + file)) {
                    if (resource == null) {
                        throw new IOException("Missing wake phrase model file " + file);
                    }
                    Files.copy(resource, directory.resolve(file));
                }
            }
            final var phrases = Files.writeString(directory.resolve("phrases.txt"), WAKE_PHRASE + "\n");

            final var transducer = OnlineTransducerModelConfig.builder()
                    .setEncoder(directory.resolve("encoder.onnx").toString())
                    .setDecoder(directory.resolve("decoder.onnx").toString())
                    .setJoiner(directory.resolve("joiner.onnx").toString())
                    .build();
            final var modelConfig = OnlineModelConfig.builder()
                    .setTransducer(transducer)
                    .setTokens(directory.resolve("tokens.txt").toString())
                    .setNumThreads(1)
                    .build();
            return new KeywordSpotter(KeywordSpotterConfig.builder()
                    .setOnlineModelConfig(modelConfig)
                    .setKeywordsFile(phrases.toString())
                    .build());
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteDirectory(directory);
        }
    }

    private static void deleteDirectory(final Path directory) {
        if (directory == null) {
            return;
        }
        try (var files = Files.list(directory)) {
            for (final Path file : files.toList()) {
                Files.delete(file);
            }
            Files.delete(directory);
        } catch (final IOException e) {
            logger.warn("Couldn't delete {}: {}", directory, e.toString());
        }
    }

    private record Packet(Speaker speaker, byte[] opus) {
    }

    /**
     * What someone has said since they last paused.
     */
    private class Utterance {
        private final OpusDecoder decoder = new OpusDecoder(SAMPLE_RATE, 1);
        private final OnlineStream stream = model.createStream();
        private long lastHeard;

        private void close() {
            decoder.close();
            stream.release();
        }
    }
}
