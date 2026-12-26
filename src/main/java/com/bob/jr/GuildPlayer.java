package com.bob.jr;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import discord4j.voice.AudioProvider;

/**
 * Everything one server needs to play audio. Servers never share these, so they can't affect each other.
 */
public class GuildPlayer {

    private final TrackScheduler scheduler;
    private final AudioProvider audioProvider;

    public GuildPlayer(final AudioPlayerManager playerManager) {
        final var musicPlayer = playerManager.createPlayer();
        final var announcementPlayer = playerManager.createPlayer();
        scheduler = new TrackScheduler(musicPlayer, announcementPlayer);
        audioProvider = new LavaPlayerAudioProvider(musicPlayer, announcementPlayer);
    }

    public TrackScheduler scheduler() {
        return scheduler;
    }

    public AudioProvider audioProvider() {
        return audioProvider;
    }
}
