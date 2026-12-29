package com.bob.jr;

import com.sedmelluq.discord.lavaplayer.format.StandardAudioDataFormats;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.track.playback.MutableAudioFrame;
import discord4j.voice.AudioProvider;

import java.nio.ByteBuffer;

public class LavaPlayerAudioProvider extends AudioProvider {

    private final AudioPlayer player;
    private final AudioPlayer announcementPlayer;
    private final MutableAudioFrame frame = new MutableAudioFrame();

    public LavaPlayerAudioProvider(final AudioPlayer player, final AudioPlayer announcementPlayer) {
        super(ByteBuffer.allocate(StandardAudioDataFormats.DISCORD_OPUS.maximumChunkSize()));

        frame.setBuffer(getBuffer());
        this.player = player;
        this.announcementPlayer = announcementPlayer;
    }

    @Override
    public boolean provide() {
        // music only advances when it's read, so leaving it unread during an announcement pauses it
        final AudioPlayer activePlayer = announcementPlayer.getPlayingTrack() != null ? announcementPlayer : player;
        final boolean didProvide = activePlayer.provide(frame);

        if (didProvide) {
            getBuffer().flip();
        }
        return didProvide;
    }

}
