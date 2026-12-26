package com.bob.jr.commands;

import com.bob.jr.Intent;
import com.bob.jr.interfaces.ApplicationCommandInterface;
import com.bob.jr.utils.ServerResources;
import discord4j.common.util.Snowflake;
import discord4j.core.event.domain.interaction.ApplicationCommandInteractionEvent;
import discord4j.core.object.VoiceState;
import discord4j.core.object.command.ApplicationCommand;
import discord4j.core.object.entity.Member;
import discord4j.core.object.entity.Message;
import discord4j.discordjson.json.ApplicationCommandRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.util.*;

import static com.bob.jr.utils.ApplicationCommandUtil.*;

public class BasicCommands implements CommandRegistrar {
    private static Logger logger = LoggerFactory.getLogger(BasicCommands.class);
    private final ServerResources serverResources;

    private final Map<String, ApplicationCommandInterface> basicCommandMap = new HashMap<>();
    private final String JOIN_COMMAND_HOOK = "join";
    private final String LEAVE_COMMAND_HOOK = "leave";
    private final String STOP_COMMAND_HOOK = "stop";

    public BasicCommands(ServerResources serverResources) {
        this.serverResources = serverResources;
    }

    private ApplicationCommandRequest registerJoinCommand() {
        final ApplicationCommandRequest joinApplicationCommand = ApplicationCommandRequest.builder()
                .name("join")
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description("Have the bot join the channel")
                .build();

        basicCommandMap.put(JOIN_COMMAND_HOOK, this::joinCommand);
        return joinApplicationCommand;
    }


    public Mono<Void> pingCommand(Intent intent) {
        return Mono.justOrEmpty(intent.messageCreateEvent().getMessage())
                .flatMap(Message::getChannel)
                .doOnSuccess(channel -> channel.createMessage("Pong!").block())
                .then();
    }

    private ApplicationCommandRequest registerLeaveCommand() {
        final ApplicationCommandRequest leaveApplicationCommand = ApplicationCommandRequest.builder()
                .name("leave")
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description("Have the bot leave its voice channel")
                .build();


        basicCommandMap.put(LEAVE_COMMAND_HOOK, this::leaveCommand);
        return leaveApplicationCommand;
    }

    private ApplicationCommandRequest registerStopCommand() {
        final ApplicationCommandRequest leaveApplicationCommand = ApplicationCommandRequest.builder()
                .name("stop")
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description(String.format("Stop whatever %s is doing", Objects.requireNonNull(serverResources.gatewayClient().getSelf().block()).getUsername()))
                .build();


        basicCommandMap.put(STOP_COMMAND_HOOK, this::stopCommand);
        return leaveApplicationCommand;
    }

    public Mono<Void> joinCommandFunction(Member member) {
        return serverResources.joinMemberChannel(member);
    }

    // since the operations are functionally the same after we get the member, we should generalize that
    public Mono<Void> joinCommand(ApplicationCommandInteractionEvent applicationCommandInteractionEvent) {
        logger.info("received join command");
        final var member = getMember(applicationCommandInteractionEvent);
        return deferThenReply(applicationCommandInteractionEvent,
                joinCommandFunction(member).thenReturn("joining the channel!"));
    }

    public Mono<Void> joinCommand(Intent intent) {
        return Mono.justOrEmpty(intent.messageCreateEvent().getMember().orElseThrow())
                .flatMap(this::joinCommandFunction)
                .then();
    }

    public Mono<Void> leaveCommandFunction(Snowflake guildSnowflake) {
        serverResources.stopListeningToEveryone(guildSnowflake);
        serverResources.scheduler(guildSnowflake).clear();
        // completes without doing anything if the bot isn't in a voice channel
        return serverResources.gatewayClient().getMemberById(guildSnowflake, serverResources.gatewayClient().getSelfId())
                .flatMap(Member::getVoiceState)
                .flatMap(VoiceState::getChannel)
                .flatMap(channel -> channel.getVoiceConnection())
                .flatMap(voiceConnection -> voiceConnection.disconnect());
    }

    public Mono<Void> leaveCommand(ApplicationCommandInteractionEvent applicationCommandInteractionEvent) {
        return leaveCommandFunction(getGuildId(applicationCommandInteractionEvent))
                .then(applicationCommandInteractionEvent.reply("Leaving the channel!"))
                .then();
    }

    public Mono<Void> leaveCommand(Intent intent) {
        return Mono.justOrEmpty(intent.messageCreateEvent().getGuildId())
                .flatMap(this::leaveCommandFunction)
                .then();
    }

    public void stopCommandFunction(Snowflake guildSnowflake) {
        serverResources.scheduler(guildSnowflake).clear();
    }

    public Mono<Void> stopCommand(ApplicationCommandInteractionEvent applicationCommandInteractionEvent) {
        stopCommandFunction(getGuildId(applicationCommandInteractionEvent));
        return applicationCommandInteractionEvent.reply("Stopped!").then();
    }

    // just stop for god's sake
    public Mono<Void> stopCommand(Intent intent) {
        stopCommandFunction(intent.messageCreateEvent().getGuildId().orElseThrow());
        return Mono.empty();
    }

    @Override
    public Map<String, ApplicationCommandInterface> getApplicationCommandInterfaces() {
        return basicCommandMap;
    }

    @Override
    public List<ApplicationCommandRequest> getApplicationCommandRequests() {
        return List.of(registerJoinCommand(), registerLeaveCommand(), registerStopCommand());
    }
}
