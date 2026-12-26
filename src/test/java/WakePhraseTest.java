import com.bob.jr.TextToSpeech.TextToSpeech;
import com.bob.jr.listening.Speaker;
import com.bob.jr.listening.VoiceListener;
import com.bob.jr.listening.WakePhraseSpotter;
import com.bob.jr.utils.ServerResources;
import com.bob.jr.utils.UserFacingException;
import discord4j.common.util.Snowflake;
import discord4j.core.GatewayDiscordClient;
import discord4j.core.object.VoiceState;
import discord4j.core.object.entity.Member;
import discord4j.core.object.entity.channel.VoiceChannel;
import discord4j.core.spec.AudioChannelJoinSpec;
import discord4j.voice.AudioReceiver;
import discord4j.voice.VoiceConnection;
import discord4j.voice.VoiceConnectionRegistry;
import discord4j.voice.VoiceGatewayEvent;
import discord4j.voice.json.Ready;
import discord4j.voice.json.Speaking;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Tests listening with real speech and the real model, but a fake Discord. The clips are computer-generated speech, as
 * Opus packets that each follow a two byte length.
 */
@SuppressWarnings("deprecation")
public class WakePhraseTest {

    private static final Snowflake SERVER = Snowflake.of(1);
    private static final Snowflake CHANNEL = Snowflake.of(2);
    private static final Snowflake USER = Snowflake.of(3);
    private static final int STREAM = 77;
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final Sinks.Many<VoiceGatewayEvent> events = Sinks.many().multicast().directBestEffort();
    private final VoiceConnection connection = mock(VoiceConnection.class);
    private final List<byte[]> heard = new ArrayList<>();
    private final VoiceListener listener = new VoiceListener(SERVER, (speaker, opus) -> heard.add(opus));

    @BeforeEach
    public void setup() {
        when(connection.events()).thenReturn(events.asFlux());
        when(connection.isConnected()).thenReturn(Mono.just(true));
        when(connection.getChannelId()).thenReturn(Mono.just(CHANNEL));
    }

    private static List<byte[]> speech(final String name) throws IOException {
        final var packets = new ArrayList<byte[]>();
        try (var in = new DataInputStream(WakePhraseTest.class.getResourceAsStream("/speech/" + name + ".opus-packets"))) {
            while (in.available() > 0) {
                packets.add(in.readNBytes(in.readUnsignedShort()));
            }
        }
        return packets;
    }

    /**
     * Does what discord4j does with a decrypted packet.
     */
    private static void send(final AudioReceiver receiver, final int firstByte, final byte[] extraHeader, final byte[] opus) {
        receiver.getBuffer().put((byte) firstByte).put((byte) 0x78).putChar((char) 1).putInt(2).putInt(STREAM)
                .put(extraHeader).put(opus);
        receiver.getBuffer().flip();
        receiver.receive();
    }

    private static void send(final AudioReceiver receiver, final byte[] opus) {
        send(receiver, 0x90, new byte[]{(byte) 0xBE, (byte) 0xDE, 0, 1}, opus);
    }

    @Test
    public void hearsOnlyTheWakePhrase() throws Exception {
        final var woken = new LinkedBlockingQueue<Speaker>();
        final var spotter = new WakePhraseSpotter(woken::add);
        spotter.start();
        final var bob = new Speaker(SERVER, USER);
        final var rob = new Speaker(SERVER, Snowflake.of(4));

        spotter.accept(rob, new byte[]{1, 2, 3}); // not valid, and mustn't stop it working
        for (final byte[] opus : speech("hey-rob")) {
            spotter.accept(rob, opus);
        }
        for (final byte[] opus : speech("hey-bob")) {
            spotter.accept(bob, opus);
        }

        assertEquals(bob, woken.poll(TIMEOUT.toSeconds(), TimeUnit.SECONDS));
        assertNull(woken.poll(1, TimeUnit.SECONDS));
    }

    @Test
    public void dropsAudioFromAnyoneWhoHasNotOptedIn() {
        listener.follow(connection);
        send(listener, new byte[]{1});
        events.tryEmitNext(new Speaking(USER.asString(), STREAM, true));
        send(listener, new byte[]{2});
        listener.optIn(USER);
        send(listener, new byte[]{3});
        listener.optOut(USER);
        send(listener, new byte[]{4});

        assertEquals(1, heard.size());
        assertArrayEquals(new byte[]{3}, heard.get(0));
    }

    @Test
    public void forgetsWhoIsWhoWhenReconnecting() {
        listener.follow(connection);
        listener.optIn(USER);
        events.tryEmitNext(new Speaking(USER.asString(), STREAM, true));
        events.tryEmitNext(mock(Ready.class));
        send(listener, new byte[]{1});

        assertTrue(heard.isEmpty());
    }

    @Test
    public void findsTheAudioAfterAnyHeader() {
        listener.follow(connection);
        listener.optIn(USER);
        events.tryEmitNext(new Speaking(USER.asString(), STREAM, true));

        send(listener, 0x80, new byte[0], new byte[]{1});
        send(listener, 0x90, new byte[4], new byte[]{2});
        send(listener, 0x92, new byte[12], new byte[]{3});
        // too short for the header it claims to have
        send(listener, 0x9F, new byte[4], new byte[0]);
        send(listener, 0x80, new byte[0], new byte[]{4});

        assertEquals(List.of(1, 2, 3, 4), heard.stream().map(opus -> (int) opus[0]).toList());
        heard.forEach(opus -> assertEquals(1, opus.length));
    }

    @Test
    public void saysHiWhenInvoked(@TempDir final Path directory) throws Exception {
        final var client = mock(GatewayDiscordClient.class);
        final var registry = mock(VoiceConnectionRegistry.class);
        final var channel = mock(VoiceChannel.class);
        final var member = mock(Member.class);
        final var voiceState = mock(VoiceState.class);
        final var textToSpeech = mock(TextToSpeech.class);
        when(client.getVoiceConnectionRegistry()).thenReturn(registry);
        when(registry.getVoiceConnection(SERVER)).thenReturn(Mono.just(connection));
        doReturn(Mono.just(channel)).when(client).getChannelById(CHANNEL);
        when(client.getMemberById(SERVER, USER)).thenReturn(Mono.just(member));
        when(member.getGuildId()).thenReturn(SERVER);
        when(member.getId()).thenReturn(USER);
        doReturn(Mono.just(voiceState)).when(member).getVoiceState();
        doReturn(Mono.just(channel)).when(voiceState).getChannel();
        when(channel.getGuildId()).thenReturn(SERVER);
        when(channel.getVoiceConnection()).thenReturn(Mono.empty());
        when(channel.join(any(AudioChannelJoinSpec.class))).thenReturn(Mono.just(connection));
        when(channel.sendConnectVoiceState(anyBoolean(), anyBoolean())).thenReturn(Mono.empty());
        when(textToSpeech.synthesizeText(member, "Hi")).thenReturn(Tracks.writeFile(directory, "hi", 60_000));
        final var resources = new ServerResources(client, Tracks.playerManager(), textToSpeech);

        resources.startListening(member).block(TIMEOUT);

        final var joined = ArgumentCaptor.forClass(AudioChannelJoinSpec.class);
        verify(channel).join(joined.capture());
        assertTrue(joined.getValue().selfDeaf());
        verify(channel).sendConnectVoiceState(false, false);

        events.tryEmitNext(new Speaking(USER.asString(), STREAM, true));
        for (final byte[] opus : speech("hey-bob")) {
            send(joined.getValue().receiver(), opus);
        }
        verify(textToSpeech, timeout(TIMEOUT.toMillis())).synthesizeText(member, "Hi");
        final var provider = joined.getValue().provider();
        final long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (!provider.provide() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(provider.getBuffer().remaining() > 0);

        resources.stopListening(member).block(TIMEOUT);
        verify(channel).sendConnectVoiceState(false, true);
    }

    @Test
    public void doesNotListenIfItCannotAnswerOrJoin() {
        final var member = mock(Member.class);
        when(member.getGuildId()).thenReturn(SERVER);
        when(member.getId()).thenReturn(USER);
        when(member.getVoiceState()).thenReturn(Mono.empty());

        assertThrows(UserFacingException.class,
                () -> new ServerResources(null, Tracks.playerManager(), null).startListening(member).block(TIMEOUT));
        assertThrows(UserFacingException.class,
                () -> new ServerResources(null, Tracks.playerManager(), mock(TextToSpeech.class)).startListening(member).block(TIMEOUT));
    }
}
