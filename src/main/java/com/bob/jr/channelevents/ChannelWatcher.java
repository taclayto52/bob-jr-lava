package com.bob.jr.channelevents;

import com.bob.jr.Announcement;
import com.bob.jr.utils.ServerResources;
import discord4j.common.util.Snowflake;
import discord4j.core.event.domain.VoiceStateUpdateEvent;
import discord4j.core.object.VoiceState;
import discord4j.core.object.entity.Member;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Optional;
import java.util.Random;

public class ChannelWatcher {

    private static final Logger logger = LoggerFactory.getLogger(ChannelWatcher.class);
    private static final int CLIP_LENGTH_MS = 5000;
    private final ServerResources serverResources;

    public ChannelWatcher(final ServerResources serverResources) {
        this.serverResources = serverResources;
    }

    /**
     * Announces people joining or leaving the bot's own channel. Never fails, so one bad event can't end the subscription.
     */
    public Mono<Void> voiceStateUpdateEventHandler(final VoiceStateUpdateEvent event) {
        return Mono.defer(() -> announceJoinOrLeave(event))
                .onErrorResume(throwable -> {
                    logger.error("Error announcing a voice channel change", throwable);
                    return Mono.empty();
                });
    }

    private Mono<Void> announceJoinOrLeave(final VoiceStateUpdateEvent event) {
        final boolean joined = event.isJoinEvent();
        final Optional<Snowflake> channelId;
        if (joined) {
            channelId = event.getCurrent().getChannelId();
        } else if (event.isLeaveEvent()) {
            channelId = event.getOld().flatMap(VoiceState::getChannelId);
        } else {
            return Mono.empty();
        }

        return Mono.justOrEmpty(channelId)
                .filterWhen(id -> serverResources.connectedChannelId(event.getCurrent().getGuildId()).map(id::equals))
                .flatMap(id -> event.getCurrent().getMember())
                .filter(member -> !member.isBot())
                .flatMap(member -> announce(member, joined));
    }

    private Mono<Void> announce(final Member member, final boolean joined) {
        if (joined && member.getUsername().toLowerCase(Locale.ROOT).contains("vsepr")) {
            return playClip(member.getGuildId(), serverResources.handleFile("Bimpson.webm"), -1, serverResources);
        }
        return serverResources.speak(member, String.format("%s %s", member.getDisplayName(), joined ? "joined!" : "left!"));
    }

    /**
     * Plays a few seconds of a sound file.
     *
     * @param startSeconds where to start, or -1 for a random place
     */
    public static Mono<Void> playClip(final Snowflake guildId, final String location, final int startSeconds, final ServerResources serverResources) {
        final long startMs = 1000L * (startSeconds == -1 ? new Random().nextInt(80) : startSeconds);
        return serverResources.playAnnouncement(guildId, new Announcement(location, startMs, CLIP_LENGTH_MS, () -> {
        }));
    }
}
