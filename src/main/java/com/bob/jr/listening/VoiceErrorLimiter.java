package com.bob.jr.listening;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import org.slf4j.Marker;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lets discord4j report that it can't receive audio once a minute. Otherwise it does for every packet, 50 times a second.
 */
public class VoiceErrorLimiter extends TurboFilter {

    private static final long INTERVAL_NANOS = Duration.ofMinutes(1).toNanos();
    private static final Set<String> LOGGERS = Set.of("discord4j.voice.PacketTransformer", "discord4j.voice.LocalVoiceReceiveTask");

    private final Map<String, Long> lastLogged = new ConcurrentHashMap<>();

    @Override
    public FilterReply decide(final Marker marker, final Logger logger, final Level level, final String format, final Object[] params, final Throwable t) {
        if (level != Level.ERROR || !LOGGERS.contains(logger.getName())) {
            return FilterReply.NEUTRAL;
        }
        final long now = System.nanoTime();
        final long logged = lastLogged.compute(logger.getName(),
                (name, last) -> last == null || now - last >= INTERVAL_NANOS ? now : last);
        return logged == now ? FilterReply.NEUTRAL : FilterReply.DENY;
    }
}
