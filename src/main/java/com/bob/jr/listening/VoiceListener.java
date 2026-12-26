package com.bob.jr.listening;

import discord4j.common.util.Snowflake;
import discord4j.voice.AudioReceiver;
import discord4j.voice.VoiceConnection;
import discord4j.voice.json.Ready;
import discord4j.voice.json.Speaking;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Disposable;
import reactor.core.Disposables;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Receives one server's voice audio and passes on only what comes from people who asked to be listened to.
 * Everyone else's is dropped here, before it's decoded.
 */
// deprecated because Discord doesn't officially support bots receiving audio, but there's no other way to do it
@SuppressWarnings("deprecation")
public class VoiceListener extends AudioReceiver {

    private static final Logger logger = LoggerFactory.getLogger(VoiceListener.class);
    private static final int RTP_HEADER_LENGTH = 12;

    private final Snowflake guildId;
    private final BiConsumer<Speaker, byte[]> opusConsumer;
    private final Set<Snowflake> optedIn = ConcurrentHashMap.newKeySet();
    // Discord labels audio with a stream number, and says separately whose it is
    private final Map<Integer, Snowflake> usersByStream = new ConcurrentHashMap<>();
    private final Disposable.Swap events = Disposables.swap();
    private VoiceConnection connection;
    // so the logs show whether audio is getting through
    private volatile boolean heardAnything;

    /**
     * @param opusConsumer called on a network thread, so it must not block
     */
    public VoiceListener(final Snowflake guildId, final BiConsumer<Speaker, byte[]> opusConsumer) {
        this.guildId = guildId;
        this.opusConsumer = opusConsumer;
    }

    /**
     * @return false if they already had
     */
    public boolean optIn(final Snowflake userId) {
        return optedIn.add(userId);
    }

    public void optOut(final Snowflake userId) {
        optedIn.remove(userId);
    }

    public void optOutEveryone() {
        optedIn.clear();
    }

    public boolean isListeningTo(final Snowflake userId) {
        return optedIn.contains(userId);
    }

    public boolean isListening() {
        return !optedIn.isEmpty();
    }

    /**
     * Keeps track of who is speaking on a connection. Must be called for each new connection.
     */
    public synchronized void follow(final VoiceConnection newConnection) {
        if (newConnection == connection) {
            return;
        }
        connection = newConnection;
        heardAnything = false;
        usersByStream.clear();
        events.update(newConnection.events().subscribe(event -> {
            if (event instanceof Ready) {
                // stream numbers are handed out again after reconnecting
                usersByStream.clear();
            } else if (event instanceof Speaking speaking) {
                usersByStream.put(speaking.getData().getSsrc(), Snowflake.of(speaking.getData().getUserId()));
            }
        }, error -> logger.warn("Lost track of who is speaking in server {}", guildId.asString(), error)));
    }

    @Override
    public void receive() {
        // an error or leftover data here would break every packet after this one
        try {
            read(getBuffer());
        } catch (final RuntimeException e) {
            logger.debug("Dropping a voice packet", e);
        } finally {
            getBuffer().clear();
        }
    }

    private void read(final ByteBuffer packet) {
        final int stream = packet.getInt(8);
        final var userId = usersByStream.get(stream);
        if (userId == null || !isListeningTo(userId)) {
            return;
        }

        // discord4j strips the contents of a header extension, but leaves its 4 byte start and any contributor ids,
        // so the superclass would treat them as audio
        final int flags = packet.get(0);
        final boolean hasExtension = (flags & 0x10) != 0;
        final int contributors = flags & 0x0F;
        packet.position(RTP_HEADER_LENGTH + 4 * contributors + (hasExtension ? 4 : 0));
        final byte[] opus = new byte[packet.remaining()];
        packet.get(opus);
        if (!heardAnything) {
            heardAnything = true;
            logger.info("Receiving voice audio in server {}", guildId.asString());
        }
        opusConsumer.accept(new Speaker(guildId, userId), opus);
    }

    @Override
    public void receive(final char sequence, final int timestamp, final int ssrc, final byte[] audio) {
        // receive() does everything
    }
}
