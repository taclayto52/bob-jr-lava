package com.bob.jr;

import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackEndReason;
import com.sedmelluq.discord.lavaplayer.track.TrackMarker;
import com.sedmelluq.discord.lavaplayer.track.TrackMarkerHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Decides what one server hears: a queue of music, and a queue of announcements that play over it.
 * <p>
 * Players deliver events while holding their own lock, so event handlers must never wait for this object's lock:
 * commands take the locks in the opposite order.
 */
public class TrackScheduler extends AudioEventAdapter {

    private static final Logger logger = LoggerFactory.getLogger(TrackScheduler.class);
    private static final int DEFAULT_VOLUME = 50;

    private final AudioPlayer musicPlayer;
    private final AudioPlayer announcementPlayer;
    private final Deque<AudioTrack> musicQueue = new ConcurrentLinkedDeque<>();
    // each track carries its Announcement as user data
    private final Deque<AudioTrack> announcementQueue = new ConcurrentLinkedDeque<>();

    public TrackScheduler(final AudioPlayer musicPlayer, final AudioPlayer announcementPlayer) {
        this.musicPlayer = musicPlayer;
        this.announcementPlayer = announcementPlayer;
        musicPlayer.addListener(this);
        announcementPlayer.addListener(this);
        setVolume(DEFAULT_VOLUME);
    }

    /**
     * Replaces whatever music is playing or queued.
     */
    public void play(final AudioTrack track, final PlaybackFailure failure) {
        play(List.of(track), failure);
    }

    /**
     * Replaces whatever music is playing or queued.
     *
     * @param failure told if the track that starts playing fails
     * @return the track that starts playing
     */
    public AudioTrack play(final AudioPlaylist playlist, final PlaybackFailure failure) {
        final List<AudioTrack> tracks = playlist.getTracks();
        final List<AudioTrack> toPlay;
        if (playlist.isSearchResult()) {
            // search results are alternatives to each other, not a list to play through
            toPlay = tracks.subList(0, 1);
        } else {
            // a link to a video inside a playlist starts at that video
            final AudioTrack linked = playlist.getSelectedTrack();
            toPlay = tracks.subList(linked == null ? 0 : Math.max(0, tracks.indexOf(linked)), tracks.size());
        }
        play(toPlay, failure);
        return toPlay.get(0);
    }

    private synchronized void play(final List<AudioTrack> tracks, final PlaybackFailure failure) {
        tracks.get(0).setUserData(failure);
        musicQueue.clear();
        musicPlayer.playTrack(tracks.get(0));
        musicQueue.addAll(tracks.subList(1, tracks.size()));
        // in case the first track already ended while the queue was still empty
        startNext(musicPlayer, musicQueue);
    }

    /**
     * Pauses the music for an announcement, after any announcements already waiting.
     */
    public synchronized void announce(final AudioTrack track, final Announcement announcement) {
        track.setUserData(announcement);
        final long latestStart = Math.max(0, track.getDuration() - announcement.lengthMs());
        final long startMs = Math.min(announcement.startMs(), latestStart);
        if (startMs > 0) {
            track.setPosition(startMs);
        }
        if (announcement.lengthMs() > 0) {
            track.setMarker(new TrackMarker(startMs + announcement.lengthMs(), state -> {
                if (state == TrackMarkerHandler.MarkerState.REACHED) {
                    announcementPlayer.stopTrack();
                }
            }));
        }
        announcementQueue.add(track);
        startNext(announcementPlayer, announcementQueue);
    }

    /**
     * Stops all music and announcements.
     */
    public synchronized void clear() {
        musicQueue.clear();
        musicPlayer.stopTrack();

        AudioTrack announcement;
        while ((announcement = announcementQueue.poll()) != null) {
            finishAnnouncement(announcement);
        }
        announcementPlayer.stopTrack();
    }

    /**
     * Music still to come, next track first.
     */
    public List<AudioTrack> getQueuedTracks() {
        return List.copyOf(musicQueue);
    }

    public Optional<AudioTrack> getPlayingTrack() {
        return Optional.ofNullable(musicPlayer.getPlayingTrack());
    }

    public int getVolume() {
        return musicPlayer.getVolume();
    }

    public void setVolume(final int volume) {
        musicPlayer.setVolume(volume);
        announcementPlayer.setVolume(volume);
    }

    @Override
    public void onTrackEnd(final AudioPlayer player, final AudioTrack track, final AudioTrackEndReason endReason) {
        if (player == announcementPlayer) {
            finishAnnouncement(track);
            startNext(announcementPlayer, announcementQueue);
        } else if (endReason.mayStartNext) {
            startNext(musicPlayer, musicQueue);
        } else if (endReason == AudioTrackEndReason.CLEANUP) {
            // nobody has been listening for a while, so don't leave a queue behind that nothing will start
            musicQueue.clear();
        }
    }

    @Override
    public void onTrackException(final AudioPlayer player, final AudioTrack track, final FriendlyException exception) {
        logger.error("Error playing '{}'", track.getInfo().title, exception);
        final PlaybackFailure failure = track.getUserData(PlaybackFailure.class);
        if (failure != null) {
            failure.report(exception);
        }
    }

    @Override
    public void onTrackStuck(final AudioPlayer player, final AudioTrack track, final long thresholdMs) {
        logger.warn("No audio from '{}' for {}ms", track.getInfo().title, thresholdMs);
        if (player == announcementPlayer) {
            // don't hold up the music
            player.stopTrack();
        } else if (!musicQueue.isEmpty()) {
            player.stopTrack();
            startNext(musicPlayer, musicQueue);
        }
        // with nothing else to play, leave it in case the stream recovers
    }

    /**
     * Starts the next track unless one is already playing.
     */
    private static void startNext(final AudioPlayer player, final Deque<AudioTrack> queue) {
        while (player.getPlayingTrack() == null) {
            final AudioTrack next = queue.poll();
            if (next == null) {
                return;
            }
            if (!player.startTrack(next, true)) {
                // something else started first; put it back, then check again in case that has already ended
                queue.addFirst(next);
            }
        }
    }

    private static void finishAnnouncement(final AudioTrack track) {
        final Announcement announcement = track.getUserData(Announcement.class);
        if (announcement != null) {
            announcement.onFinished().run();
        }
    }

}
