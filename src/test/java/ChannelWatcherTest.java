import com.bob.jr.channelevents.ChannelWatcher;
import com.bob.jr.utils.ServerResources;
import discord4j.common.util.Snowflake;
import discord4j.core.event.domain.VoiceStateUpdateEvent;
import discord4j.core.object.VoiceState;
import discord4j.core.object.entity.Member;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class ChannelWatcherTest {

    private static final Snowflake SERVER = Snowflake.of(1);
    private static final Snowflake BOT_CHANNEL = Snowflake.of(2);
    private static final Snowflake OTHER_CHANNEL = Snowflake.of(3);
    private final ServerResources resources = mock(ServerResources.class);
    private final Member member = mock(Member.class);
    private final ChannelWatcher watcher = new ChannelWatcher(resources);

    @BeforeEach
    public void setup() {
        when(member.getUsername()).thenReturn("sam");
        when(member.getDisplayName()).thenReturn("Sam");
        when(resources.connectedChannelId(SERVER)).thenReturn(Mono.just(BOT_CHANNEL));
        when(resources.speak(any(), any())).thenReturn(Mono.empty());
    }

    private VoiceStateUpdateEvent event(final boolean joined, final Snowflake channelId) {
        final var event = mock(VoiceStateUpdateEvent.class);
        final var current = mock(VoiceState.class);
        final var old = mock(VoiceState.class);
        when(event.isJoinEvent()).thenReturn(joined);
        when(event.isLeaveEvent()).thenReturn(!joined);
        when(event.getCurrent()).thenReturn(current);
        when(event.getOld()).thenReturn(joined ? Optional.empty() : Optional.of(old));
        when(current.getGuildId()).thenReturn(SERVER);
        when(current.getMember()).thenReturn(Mono.just(member));
        when(current.getChannelId()).thenReturn(joined ? Optional.of(channelId) : Optional.empty());
        when(old.getChannelId()).thenReturn(Optional.of(channelId));
        return event;
    }

    private void handle(final VoiceStateUpdateEvent... events) {
        Flux.just(events).concatMap(watcher::voiceStateUpdateEventHandler).blockLast(Duration.ofSeconds(5));
    }

    @Test
    public void failedSpeechDoesNotStopLaterAnnouncements() {
        when(resources.speak(member, "Sam joined!"))
                .thenThrow(new IllegalStateException("Google is down"))
                .thenReturn(Mono.error(new IllegalStateException("Google is still down")));

        handle(event(true, BOT_CHANNEL), event(true, BOT_CHANNEL), event(false, BOT_CHANNEL));

        verify(resources, times(2)).speak(member, "Sam joined!");
        verify(resources).speak(member, "Sam left!");
    }

    @Test
    public void onlyTheBotsChannelIsAnnounced() {
        handle(event(true, OTHER_CHANNEL), event(false, OTHER_CHANNEL));
        when(resources.connectedChannelId(SERVER)).thenReturn(Mono.empty());
        handle(event(true, BOT_CHANNEL));

        verify(resources, never()).speak(any(), any());
    }

    @Test
    public void botsAreNotAnnounced() {
        when(member.isBot()).thenReturn(true);
        handle(event(true, BOT_CHANNEL));

        verify(resources, never()).speak(any(), any());
    }
}
