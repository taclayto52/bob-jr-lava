package com.bob.jr.utils;

import discord4j.common.util.Snowflake;
import discord4j.core.event.domain.interaction.ApplicationCommandInteractionEvent;

import discord4j.core.object.command.ApplicationCommandInteractionOption;
import discord4j.core.object.command.ApplicationCommandInteractionOptionValue;
import discord4j.core.object.entity.Member;
import reactor.core.publisher.Mono;

import java.util.NoSuchElementException;
import java.util.Optional;

public interface ApplicationCommandUtil {

    static String getApplicationOptionString(final ApplicationCommandInteractionEvent applicationCommandInteractionEvent,
                                             final String optionName) throws NoSuchElementException {
        return applicationCommandInteractionEvent
                .getInteraction().getCommandInteraction().orElseThrow()
                .getOption(optionName).orElseThrow()
                .getValue().orElseThrow()
                .asString();
    }

    static boolean getApplicationOptionBoolean(final ApplicationCommandInteractionEvent applicationCommandInteractionEvent,
                                               final String optionName) throws NoSuchElementException {
        return applicationCommandInteractionEvent
                .getInteraction().getCommandInteraction().orElseThrow()
                .getOption(optionName).orElseThrow()
                .getValue().orElseThrow()
                .asBoolean();
    }

    static long getApplicationOptionLong(final ApplicationCommandInteractionEvent applicationCommandInteractionEvent,
                                         final String optionName) throws NoSuchElementException {
        return applicationCommandInteractionEvent
                .getInteraction().getCommandInteraction().orElseThrow()
                .getOption(optionName).orElseThrow()
                .getValue().orElseThrow()
                .asLong();
    }

    /**
     * Value of an option the user may have left out.
     */
    static Optional<ApplicationCommandInteractionOptionValue> findApplicationOption(final ApplicationCommandInteractionEvent applicationCommandInteractionEvent,
                                                                                    final String optionName) {
        return applicationCommandInteractionEvent
                .getInteraction().getCommandInteraction()
                .flatMap(commandInteraction -> commandInteraction.getOption(optionName))
                .flatMap(ApplicationCommandInteractionOption::getValue);
    }

    static Snowflake getGuildId(final ApplicationCommandInteractionEvent event) {
        return event.getInteraction().getGuildId().orElseThrow(ApplicationCommandUtil::notInServer);
    }

    static Member getMember(final ApplicationCommandInteractionEvent event) {
        return event.getInteraction().getMember().orElseThrow(ApplicationCommandUtil::notInServer);
    }

    private static UserFacingException notInServer() {
        return new UserFacingException("That only works in a server.");
    }

    /**
     * Acknowledges the command before doing slow work, since Discord drops interactions not answered within 3 seconds.
     */
    static Mono<Void> deferThenReply(final ApplicationCommandInteractionEvent event, final Mono<String> work) {
        return event.deferReply()
                .then(work)
                .flatMap(message -> event.editReply(message))
                .then();
    }

}
