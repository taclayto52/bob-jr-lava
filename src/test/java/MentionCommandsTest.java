import com.bob.jr.Intent;
import com.bob.jr.MentionCommands;
import com.bob.jr.interfaces.Command;
import com.bob.jr.utils.UserFacingException;
import discord4j.common.util.Snowflake;
import discord4j.core.event.domain.message.MessageCreateEvent;
import discord4j.core.object.entity.Guild;
import discord4j.core.object.entity.Member;
import discord4j.core.object.entity.Message;
import discord4j.core.object.entity.Role;
import discord4j.core.object.entity.User;
import discord4j.core.object.entity.channel.MessageChannel;
import discord4j.core.spec.MessageCreateMono;
import discord4j.core.spec.MessageCreateSpec;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

public class MentionCommandsTest {

    private static final Snowflake SELF = Snowflake.of(1);
    private final List<Intent> received = new ArrayList<>();
    private final MessageChannel channel = mock(MessageChannel.class);
    private final Map<String, Command> commands = Map.of(
            "stop", record(Mono.empty()),
            "play", record(Mono.empty()),
            "fail", record(Mono.error(new UserFacingException("No luck."))));
    private final MentionCommands mentionCommands = new MentionCommands(SELF, commands);

    private Command record(final Mono<Void> result) {
        return intent -> {
            received.add(intent);
            return result;
        };
    }

    private MessageCreateEvent message(final String content, final long author, final boolean inServer) {
        final var event = mock(MessageCreateEvent.class);
        final var message = mock(Message.class);
        final var user = mock(User.class);
        final var guild = mock(Guild.class);
        final var self = mock(Member.class);
        final var role = mock(Role.class);
        when(event.getMessage()).thenReturn(message);
        when(event.getGuildId()).thenReturn(inServer ? Optional.of(Snowflake.of(9)) : Optional.empty());
        when(event.getGuild()).thenReturn(inServer ? Mono.just(guild) : Mono.empty());
        when(guild.getSelfMember()).thenReturn(Mono.just(self));
        when(self.getRoles()).thenReturn(Flux.just(role));
        when(role.getMention()).thenReturn("<@&5>");
        when(message.getContent()).thenReturn(content);
        when(message.getAuthor()).thenReturn(Optional.of(user));
        when(message.getChannel()).thenReturn(Mono.just(channel));
        when(user.getId()).thenReturn(Snowflake.of(author));
        doReturn(MessageCreateMono.of(channel)).when(channel).createMessage(anyString());
        doReturn(Mono.empty()).when(channel).createMessage(any(MessageCreateSpec.class));
        return event;
    }

    private void handle(final MessageCreateEvent... events) {
        Flux.just(events).concatMap(mentionCommands::handle).blockLast(Duration.ofSeconds(5));
    }

    @Test
    public void directMessagesAndFailuresDoNotStopLaterCommands() {
        final var broken = message("<@1> play", 2, true);
        when(broken.getMessage().getContent()).thenThrow(new IllegalStateException());

        handle(message("hello", 2, false), broken, message("<@1> fail", 2, true), message("<@1> stop", 2, true));

        assertEquals(List.of("fail", "stop"), received.stream().map(Intent::intentName).toList());
        verify(channel).createMessage("No luck.");
    }

    @Test
    public void commandsAreParsed() {
        handle(message("<@1> Stop", 2, true), message("<@!1> PLAY Some Song", 2, true), message("<@&5> play x", 2, true));

        assertEquals(List.of("stop", "play", "play"), received.stream().map(Intent::intentName).toList());
        assertNull(received.get(0).intentContext());
        assertEquals("Some Song", received.get(1).intentContext());
    }

    @Test
    public void unrelatedAndOwnMessagesAreIgnored() {
        handle(message("stop", 2, true), message("<@1> stop", SELF.asLong(), true));

        assertEquals(List.of(), received);
    }
}
