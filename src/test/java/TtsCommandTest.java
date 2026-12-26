import com.bob.jr.TextToSpeech.TextToSpeech;
import com.bob.jr.TrackScheduler;
import com.bob.jr.commands.VoiceCommands;
import com.bob.jr.utils.ServerResources;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import discord4j.core.object.VoiceState;
import discord4j.core.object.entity.Member;
import discord4j.core.object.entity.channel.VoiceChannel;
import discord4j.core.spec.AudioChannelJoinSpec;
import discord4j.voice.AudioProvider;
import discord4j.voice.VoiceConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Tests the /tts flow with Discord, Google and the audio player faked.
 */
public class TtsCommandTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final Member member = mock(Member.class);
    private final VoiceState voiceState = mock(VoiceState.class);
    private final VoiceChannel voiceChannel = mock(VoiceChannel.class);
    private final TextToSpeech textToSpeech = mock(TextToSpeech.class);
    private final AudioPlayerManager playerManager = mock(AudioPlayerManager.class);
    private final TrackScheduler trackScheduler = mock(TrackScheduler.class);
    private VoiceCommands voiceCommands;

    @BeforeEach
    public void setup() {
        doReturn(Mono.just(voiceState)).when(member).getVoiceState();
        doReturn(Mono.just(voiceChannel)).when(voiceState).getChannel();
        when(textToSpeech.synthesizeText(member, "hello")).thenReturn("hello.opus");

        voiceCommands = new VoiceCommands(new ServerResources(mock(AudioProvider.class), trackScheduler, null, null,
                playerManager, textToSpeech, null), null);
    }

    @Test
    public void joinsThenSynthesizesThenPlays() {
        doReturn(Mono.just(mock(VoiceConnection.class))).when(voiceChannel).join(any(AudioChannelJoinSpec.class));

        voiceCommands.ttsFunction(member, "hello", true).block(TIMEOUT);

        final var order = inOrder(voiceChannel, textToSpeech, playerManager);
        order.verify(voiceChannel).join(any(AudioChannelJoinSpec.class));
        order.verify(textToSpeech).synthesizeText(member, "hello");
        order.verify(playerManager).loadItem("hello.opus", trackScheduler);
    }

    @Test
    public void failedVoiceConnectionIsReportedAndNothingPlays() {
        doReturn(Mono.error(new IllegalStateException("4017"))).when(voiceChannel).join(any(AudioChannelJoinSpec.class));

        final var error = assertThrows(IllegalStateException.class,
                () -> voiceCommands.ttsFunction(member, "hello", true).block(TIMEOUT));

        assertEquals("4017", error.getMessage());
        verifyNoInteractions(textToSpeech, playerManager);
    }
}
