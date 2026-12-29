package com.bob.jr;

import com.bob.jr.interfaces.Command;
import com.bob.jr.utils.UserFacingException;
import discord4j.common.util.Snowflake;
import discord4j.core.event.domain.message.MessageCreateEvent;
import discord4j.core.object.entity.Guild;
import discord4j.core.object.entity.Role;
import discord4j.core.object.entity.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs commands given by mentioning the bot, or one of its roles, in a server's text channel.
 */
public class MentionCommands {

    private static final Logger logger = LoggerFactory.getLogger(MentionCommands.class);
    private final Snowflake selfId;
    private final Map<String, Command> commands;
    private final ConcurrentHashMap<Snowflake, List<String>> roleMentions = new ConcurrentHashMap<>();

    public MentionCommands(final Snowflake selfId, final Map<String, Command> commands) {
        this.selfId = selfId;
        this.commands = commands;
    }

    /**
     * Never fails, so one bad message can't end the subscription.
     */
    public Mono<Void> handle(final MessageCreateEvent event) {
        final var fromSelf = event.getMessage().getAuthor().map(User::getId).filter(selfId::equals).isPresent();
        if (event.getGuildId().isEmpty() || fromSelf) {
            return Mono.empty();
        }

        return Mono.defer(() -> getMentions(event))
                .flatMap(mentions -> Mono.justOrEmpty(parse(event.getMessage().getContent(), mentions, event)))
                .flatMap(this::execute)
                .onErrorResume(throwable -> {
                    logger.error("Error handling a message", throwable);
                    return Mono.empty();
                });
    }

    private Mono<Void> execute(final Intent intent) {
        final var command = commands.get(intent.intentName());
        if (command == null) {
            return Mono.empty();
        }
        return Mono.defer(() -> command.execute(intent))
                .onErrorResume(throwable -> {
                    logger.error("Error handling mention command '{}'", intent.intentName(), throwable);
                    return intent.messageCreateEvent().getMessage().getChannel()
                            .flatMap(channel -> channel.createMessage(UserFacingException.messageFor(throwable)))
                            .then();
                });
    }

    private Mono<List<String>> getMentions(final MessageCreateEvent event) {
        final var guildId = event.getGuildId().orElseThrow();
        return Mono.justOrEmpty(roleMentions.get(guildId))
                .switchIfEmpty(event.getGuild()
                        .flatMap(Guild::getSelfMember)
                        .flatMap(self -> self.getRoles().map(Role::getMention).collectList())
                        .doOnNext(mentions -> roleMentions.put(guildId, mentions))
                        .onErrorResume(throwable -> {
                            logger.warn("Couldn't look up the bot's roles: {}", throwable.getMessage());
                            return Mono.empty();
                        })
                        .defaultIfEmpty(List.of()))
                .map(forRoles -> {
                    final List<String> mentions = new ArrayList<>(List.of("<@" + selfId.asString() + ">", "<@!" + selfId.asString() + ">"));
                    mentions.addAll(forRoles);
                    return mentions;
                });
    }

    static Optional<Intent> parse(final String message, final List<String> mentions, final MessageCreateEvent event) {
        return mentions.stream()
                .filter(message::contains)
                .findFirst()
                .map(mention -> {
                    // the first word is the command and the rest, if any, is its context
                    final String[] words = message.replace(mention, "").trim().split(" ", 2);
                    return new Intent(words[0].toLowerCase(Locale.ENGLISH), words.length > 1 ? words[1] : null, event);
                });
    }
}
