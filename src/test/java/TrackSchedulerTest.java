import com.bob.jr.Announcement;
import com.bob.jr.LavaPlayerAudioProvider;
import com.bob.jr.PlaybackFailure;
import com.bob.jr.TrackScheduler;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.BasicAudioPlaylist;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

public class TrackSchedulerTest {

    @TempDir
    Path directory;
    private final AudioPlayerManager manager = Tracks.playerManager();
    private final AudioPlayer music = manager.createPlayer();
    private final AudioPlayer announcements = manager.createPlayer();
    private final TrackScheduler scheduler = new TrackScheduler(music, announcements);
    private final LavaPlayerAudioProvider provider = new LavaPlayerAudioProvider(music, announcements);

    @AfterEach
    public void shutdown() {
        manager.shutdown();
    }

    private AudioTrack track(final String name, final int lengthMs) throws IOException {
        return Tracks.load(manager, Tracks.writeFile(directory, name, lengthMs));
    }

    private List<AudioTrack> tracks(final String... names) throws IOException {
        final List<AudioTrack> tracks = new ArrayList<>();
        for (final String name : names) {
            tracks.add(track(name, 100));
        }
        // unlike ArrayList, this rejects looking up a missing selected track
        return List.copyOf(tracks);
    }

    private String playing() {
        return scheduler.getPlayingTrack().map(Tracks::name).orElse("nothing");
    }

    private List<String> queued() {
        return scheduler.getQueuedTracks().stream().map(Tracks::name).toList();
    }

    /**
     * Reads audio the way Discord would until the condition holds.
     */
    private void listenUntil(final BooleanSupplier condition) throws InterruptedException {
        final long deadline = System.nanoTime() + 10_000_000_000L;
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "timed out; playing " + playing());
            if (!provider.provide()) {
                Thread.sleep(1);
            }
        }
    }

    @Test
    public void playlistPlaysThroughInOrder() throws Exception {
        scheduler.play(new BasicAudioPlaylist("list", tracks("a", "b", "c"), null, false), new PlaybackFailure());

        assertEquals("a", playing());
        assertEquals(List.of("b", "c"), queued());
        listenUntil(() -> playing().equals("b"));
        assertEquals(List.of("c"), queued());
        listenUntil(() -> playing().equals("c"));
        listenUntil(() -> playing().equals("nothing"));
    }

    @Test
    public void playlistStartsAtTheLinkedTrack() throws Exception {
        final var tracks = tracks("a", "b", "c");
        scheduler.play(new BasicAudioPlaylist("list", tracks, tracks.get(1), false), new PlaybackFailure());

        assertEquals("b", playing());
        assertEquals(List.of("c"), queued());
    }

    @Test
    public void searchPlaysOnlyTheFirstResult() throws Exception {
        scheduler.play(new BasicAudioPlaylist("search", tracks("a", "b"), null, true), new PlaybackFailure());

        assertEquals("a", playing());
        assertEquals(List.of(), queued());
    }

    @Test
    public void playingATrackReplacesTheQueue() throws Exception {
        scheduler.play(new BasicAudioPlaylist("list", tracks("a", "b"), null, false), new PlaybackFailure());
        scheduler.play(track("c", 100), new PlaybackFailure());

        assertEquals("c", playing());
        assertEquals(List.of(), queued());
    }

    @Test
    public void announcementsPauseMusicAndPlayInTurn() throws Exception {
        final var song = track("song", 60_000);
        final var finished = new ArrayList<String>();
        scheduler.play(song, new PlaybackFailure());
        listenUntil(() -> song.getPosition() > 0);
        final long positionBefore = song.getPosition();

        scheduler.announce(track("one", 200), new Announcement("one", 0, 0, () -> finished.add("one")));
        scheduler.announce(track("two", 200), new Announcement("two", 0, 0, () -> finished.add("two")));
        listenUntil(() -> finished.size() == 2);

        assertEquals(List.of("one", "two"), finished);
        assertEquals("song", playing());
        assertEquals(positionBefore, song.getPosition());
        listenUntil(() -> song.getPosition() > positionBefore);
    }

    @Test
    public void clipStopsAfterItsLength() throws Exception {
        final var finished = new AtomicInteger();
        final var clip = track("clip", 60_000);
        scheduler.announce(clip, new Announcement("clip", 10_000, 500, finished::incrementAndGet));

        listenUntil(() -> finished.get() == 1);

        assertNull(announcements.getPlayingTrack());
        assertTrue(clip.getPosition() >= 10_400 && clip.getPosition() <= 11_000, "stopped at " + clip.getPosition());
    }

    @Test
    public void clearStopsEverythingAndFinishesEachAnnouncementOnce() throws Exception {
        final var finished = new AtomicInteger();
        scheduler.play(new BasicAudioPlaylist("list", tracks("a", "b"), null, false), new PlaybackFailure());
        scheduler.announce(track("one", 1000), new Announcement("one", 0, 0, finished::incrementAndGet));
        scheduler.announce(track("two", 1000), new Announcement("two", 0, 0, finished::incrementAndGet));

        scheduler.clear();

        assertEquals("nothing", playing());
        assertEquals(List.of(), queued());
        assertNull(announcements.getPlayingTrack());
        assertEquals(2, finished.get());
    }

    @Test
    public void stalledTrackIsOnlySkippedForAnother() throws Exception {
        final var tracks = tracks("a", "b");
        scheduler.play(new BasicAudioPlaylist("list", tracks, null, false), new PlaybackFailure());

        scheduler.onTrackStuck(music, tracks.get(0), 10_000);
        assertEquals("b", playing());
        scheduler.onTrackStuck(music, tracks.get(1), 10_000);
        assertEquals("b", playing());
    }
}
