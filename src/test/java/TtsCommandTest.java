import com.bob.jr.TextToSpeech.TextToSpeech;
import com.bob.jr.commands.VoiceCommands;
import com.bob.jr.utils.ServerResources;
import com.bob.jr.utils.UserFacingException;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import discord4j.common.util.Snowflake;
import discord4j.core.object.VoiceState;
import discord4j.core.object.entity.Member;
import discord4j.core.object.entity.channel.VoiceChannel;
import discord4j.core.spec.AudioChannelJoinSpec;
import discord4j.voice.VoiceConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Tests the /tts flow with Discord, Google and the audio player faked.
 */
public class TtsCommandTest {

    private static final Snowflake SERVER = Snowflake.of(1);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final Member member = mock(Member.class);
    private final VoiceState voiceState = mock(VoiceState.class);
    private final VoiceChannel voiceChannel = mock(VoiceChannel.class);
    private final TextToSpeech textToSpeech = mock(TextToSpeech.class);
    private final AudioPlayerManager playerManager = mock(AudioPlayerManager.class);
    private VoiceCommands voiceCommands;

    @BeforeEach
    public void setup() throws IOException {
        when(playerManager.createPlayer()).thenAnswer(call -> {
            final var player = mock(AudioPlayer.class);
            when(player.startTrack(any(), anyBoolean())).thenReturn(true);
            return player;
        });
        when(member.getGuildId()).thenReturn(SERVER);
        when(voiceChannel.getGuildId()).thenReturn(SERVER);
        doReturn(Mono.just(voiceState)).when(member).getVoiceState();
        doReturn(Mono.just(voiceChannel)).when(voiceState).getChannel();
        doReturn(Mono.empty()).when(voiceChannel).getVoiceConnection();
        when(textToSpeech.synthesizeText(member, "hello")).thenReturn(Path.of("hello.opus"));
        // finish loading straight away
        when(playerManager.loadItemOrdered(any(), eq("hello.opus"), any())).thenAnswer(call -> {
            call.getArgument(2, AudioLoadResultHandler.class).trackLoaded(mock(AudioTrack.class));
            return null;
        });

        voiceCommands = new VoiceCommands(new ServerResources(null, playerManager, textToSpeech));
    }

    @Test
    public void joinsThenSynthesizesThenPlays() throws IOException {
        final var connection = connection(true);
        doReturn(Mono.just(connection)).when(voiceChannel).join(any(AudioChannelJoinSpec.class));

        voiceCommands.ttsFunction(member, "hello", true).block(TIMEOUT);

        final var order = inOrder(voiceChannel, textToSpeech, playerManager);
        order.verify(voiceChannel).join(any(AudioChannelJoinSpec.class));
        order.verify(textToSpeech).synthesizeText(member, "hello");
        order.verify(playerManager).loadItemOrdered(any(), eq("hello.opus"), any());
    }

    private static VoiceConnection connection(final boolean connected) {
        final var connection = mock(VoiceConnection.class);
        when(connection.isConnected()).thenReturn(Mono.just(connected));
        when(connection.events()).thenReturn(Flux.never());
        return connection;
    }

    @Test
    public void joinsAgainIfTheConnectionWasOnItsWayOut() {
        final var dead = connection(false);
        final var live = connection(true);
        doReturn(Mono.just(dead), Mono.just(live)).when(voiceChannel).join(any(AudioChannelJoinSpec.class));

        voiceCommands.ttsFunction(member, "hello", true).block(TIMEOUT);

        verify(voiceChannel, times(2)).join(any(AudioChannelJoinSpec.class));
    }

    @Test
    public void doesNotRejoinTheCurrentChannel() {
        final var connection = connection(true);
        doReturn(Mono.just(connection)).when(voiceChannel).getVoiceConnection();

        voiceCommands.ttsFunction(member, "hello", true).block(TIMEOUT);

        verify(voiceChannel, never()).join(any(AudioChannelJoinSpec.class));
    }

    @Test
    public void notBeingInAVoiceChannelIsReported() {
        doReturn(Mono.empty()).when(member).getVoiceState();

        assertThrows(UserFacingException.class, () -> voiceCommands.ttsFunction(member, "hello", true).block(TIMEOUT));
        verifyNoInteractions(textToSpeech);
    }

    @Test
    public void failedVoiceConnectionIsReportedAndNothingPlays() {
        doReturn(Mono.error(new IllegalStateException("4017"))).when(voiceChannel).join(any(AudioChannelJoinSpec.class));

        final var error = assertThrows(IllegalStateException.class,
                () -> voiceCommands.ttsFunction(member, "hello", true).block(TIMEOUT));

        assertEquals("4017", error.getMessage());
        verifyNoInteractions(textToSpeech);
        verify(playerManager, never()).loadItemOrdered(any(), anyString(), any());
    }
}
