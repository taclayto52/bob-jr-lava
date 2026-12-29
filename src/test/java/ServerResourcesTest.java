import com.bob.jr.TextToSpeech.TextToSpeech;
import com.bob.jr.utils.ServerResources;
import com.bob.jr.utils.UserFacingException;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventListener;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import discord4j.common.util.Snowflake;
import discord4j.core.object.entity.Member;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class ServerResourcesTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Snowflake SERVER = Snowflake.of(1);
    private static final Snowflake OTHER_SERVER = Snowflake.of(2);

    @TempDir
    Path directory;
    private final AudioPlayerManager manager = Tracks.playerManager();
    private final TextToSpeech textToSpeech = mock(TextToSpeech.class);
    private final Member member = mock(Member.class);
    private final ServerResources resources = new ServerResources(null, manager, textToSpeech);

    @BeforeEach
    public void setup() {
        when(member.getGuildId()).thenReturn(SERVER);
    }

    @AfterEach
    public void shutdown() {
        manager.shutdown();
    }

    @Test
    public void serversPlaySeparately() throws IOException {
        final var file = Tracks.writeFile(directory, "song", 1000).toString();
        resources.playMusic(SERVER, file).block(TIMEOUT);
        resources.playMusic(OTHER_SERVER, file).block(TIMEOUT);
        resources.scheduler(SERVER).setVolume(10);

        resources.scheduler(OTHER_SERVER).clear();

        assertTrue(resources.scheduler(SERVER).getPlayingTrack().isPresent());
        assertTrue(resources.scheduler(OTHER_SERVER).getPlayingTrack().isEmpty());
        assertEquals(50, resources.scheduler(OTHER_SERVER).getVolume());
    }

    @Test
    public void trackThatLoadsButCannotPlayIsReported() throws IOException {
        final var track = Tracks.load(manager, Tracks.writeFile(directory, "blocked", 1000));
        final var player = mock(AudioPlayer.class);
        final var blockedManager = mock(AudioPlayerManager.class);
        final var listeners = new ArrayList<AudioEventListener>();
        doAnswer(call -> listeners.add(call.getArgument(0))).when(player).addListener(any());
        doAnswer(call -> {
            ((AudioEventAdapter) listeners.get(0)).onTrackException(player, track,
                    new FriendlyException("This video requires login.", FriendlyException.Severity.COMMON, null));
            return null;
        }).when(player).playTrack(track);
        when(blockedManager.createPlayer()).thenReturn(player);
        when(blockedManager.loadItemOrdered(any(), eq("blocked"), any())).thenAnswer(call -> {
            call.getArgument(2, AudioLoadResultHandler.class).trackLoaded(track);
            return null;
        });

        final var error = assertThrows(UserFacingException.class,
                () -> new ServerResources(null, blockedManager, null).playMusic(SERVER, "blocked").block(TIMEOUT));
        assertTrue(error.getMessage().endsWith("This video requires login."), error.getMessage());
    }

    @Test
    public void nothingFoundIsReported() {
        final var error = assertThrows(UserFacingException.class,
                () -> resources.playMusic(SERVER, directory.resolve("missing").toString()).block(TIMEOUT));
        assertEquals("Couldn't find anything to play for that.", error.getMessage());
    }

    @Test
    public void speechLeavesMusicAloneAndIsDeletedAfterwards() throws IOException {
        final var speech = Tracks.writeFile(directory, "speech", 1000);
        when(textToSpeech.synthesizeText(member, "hello")).thenReturn(speech);
        resources.playMusic(SERVER, Tracks.writeFile(directory, "song", 1000).toString()).block(TIMEOUT);

        resources.speak(member, "hello").block(TIMEOUT);
        assertEquals("song", Tracks.name(resources.scheduler(SERVER).getPlayingTrack().orElseThrow()));
        assertTrue(Files.exists(speech));

        resources.scheduler(SERVER).clear();
        assertFalse(Files.exists(speech));
    }

    @Test
    public void speechThatCannotBePlayedIsDeleted() throws IOException {
        final var speech = Files.writeString(directory.resolve("speech"), "not audio");
        when(textToSpeech.synthesizeText(member, "hello")).thenReturn(speech);

        assertThrows(UserFacingException.class, () -> resources.speak(member, "hello").block(TIMEOUT));
        assertFalse(Files.exists(speech));
    }

    @Test
    public void missingTextToSpeechIsReported() {
        final var withoutSpeech = new ServerResources(null, manager, null);
        assertThrows(UserFacingException.class, () -> withoutSpeech.speak(member, "hello").block(TIMEOUT));
    }
}
