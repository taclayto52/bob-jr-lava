package com.bob.jr.commands;

import com.bob.jr.Intent;
import com.bob.jr.interfaces.ApplicationCommandInterface;
import com.bob.jr.utils.LimitsHelper;
import com.bob.jr.utils.RegexHelper;
import com.bob.jr.utils.ServerResources;
import com.bob.jr.utils.UserFacingException;
import discord4j.core.event.domain.interaction.ApplicationCommandInteractionEvent;
import discord4j.core.object.command.ApplicationCommand;
import discord4j.core.object.command.ApplicationCommandInteractionOptionValue;
import discord4j.core.object.command.ApplicationCommandOption;
import discord4j.core.object.entity.Member;
import discord4j.core.object.entity.Message;
import discord4j.discordjson.json.ApplicationCommandOptionData;
import discord4j.discordjson.json.ApplicationCommandRequest;
import discord4j.discordjson.json.ImmutableApplicationCommandOptionChoiceData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.bob.jr.utils.ApplicationCommandUtil.deferThenReply;
import static com.bob.jr.utils.ApplicationCommandUtil.findApplicationOption;
import static com.bob.jr.utils.ApplicationCommandUtil.getApplicationOptionString;
import static com.bob.jr.utils.ApplicationCommandUtil.getMember;

public class VoiceCommands implements CommandRegistrar {

    private final ServerResources serverResources;
    private final Logger logger = LoggerFactory.getLogger(VoiceCommands.class.getName());
    private final Map<String, ApplicationCommandInterface> voiceCommandMap = new HashMap<>();
    private final String TTS_COMMAND_HOOK = "tts";
    private final String VOICES_COMMAND_HOOK = "voices";
    private final String PITCH_COMMAND_HOOK = "pitch";

    private final String LISTEN_COMMAND_HOOK = "listen";
    private final String STOP_LISTEN_COMMAND_HOOK = "stop-listen";

    private static final String LISTENING_MESSAGE = """
            :ear: %s, I'm listening for you to say "Hey Bob", until someone uses `/leave` or you use `/stop-listen`. \
            I ignore everyone who hasn't asked me to listen, and I don't record anything.""";
    private static final String STOPPED_LISTENING_MESSAGE = ":see_no_evil: %s, I've stopped listening to you.";

    private final String TTS_COMMAND_TEXT_OPTION = "tts_text";
    private final String VOICES_COMMAND_LANGUAGE_OPTION = "voices_language";
    private final String PITCH_COMMAND_SET_OPTION = "pitch_set";

    private static final String PITCH_COMMAND_OPTION_UP = "pitch_up";
    private static final String PITCH_COMMAND_OPTION_DOWN = "pitch_down";

    public VoiceCommands(ServerResources serverResources) {
        this.serverResources = serverResources;
    }

    private ApplicationCommandRequest registerPitchCommand() {
        final var pitchUpOption = ImmutableApplicationCommandOptionChoiceData.builder()
                .name(PITCH_COMMAND_OPTION_UP)
                .value(PITCH_COMMAND_OPTION_UP).build();
        final var pitchDownOption = ImmutableApplicationCommandOptionChoiceData.builder()
                .name(PITCH_COMMAND_OPTION_DOWN)
                .value(PITCH_COMMAND_OPTION_DOWN).build();
        final var pitchCommandOption = ApplicationCommandOptionData.builder()
                .name(PITCH_COMMAND_SET_OPTION)
                .description("Direction to set pitch.")
                .type(ApplicationCommandOption.Type.STRING.getValue())
                .choices(List.of(pitchUpOption, pitchDownOption))
                .build();

        final var pitchApplicationCommand = ApplicationCommandRequest.builder()
                .name(PITCH_COMMAND_HOOK)
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description("Set your TTS pitch")
                .addAllOptions(List.of(pitchCommandOption))
                .build();

        voiceCommandMap.put(PITCH_COMMAND_HOOK, this::pitchCommand);
        return pitchApplicationCommand;
    }

    private ApplicationCommandRequest registerTtsCommand() {
        final var playCommandOption = ApplicationCommandOptionData.builder()
                .name(TTS_COMMAND_TEXT_OPTION)
                .description("Text to turn to speech.")
                .type(ApplicationCommandOption.Type.STRING.getValue())
                .required(true)
                .build();

        final ApplicationCommandRequest ttsApplicationCommand = ApplicationCommandRequest.builder()
                .name(TTS_COMMAND_HOOK)
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description("Say something in your voice channel")
                .addAllOptions(List.of(playCommandOption))
                .build();

        voiceCommandMap.put(TTS_COMMAND_HOOK, this::ttsCommand);
        return ttsApplicationCommand;
    }

    private ApplicationCommandRequest registerVoicesCommand() {
        final var voicesLanguageOption = ApplicationCommandOptionData.builder()
                .name(VOICES_COMMAND_LANGUAGE_OPTION)
                .description("Language to list voices in (defaults to us_en).")
                .type(ApplicationCommandOption.Type.STRING.getValue())
                .required(false)
                .build();

        final var voicesApplicationCommand = ApplicationCommandRequest.builder()
                .name(VOICES_COMMAND_HOOK)
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description("Get list of available voices.")
                .addAllOptions(List.of(voicesLanguageOption))
                .build();

        voiceCommandMap.put(VOICES_COMMAND_HOOK, this::voicesCommand);
        return voicesApplicationCommand;
    }

    private ApplicationCommandRequest registerListenCommand() {
        voiceCommandMap.put(LISTEN_COMMAND_HOOK, this::listenCommand);
        return ApplicationCommandRequest.builder()
                .name(LISTEN_COMMAND_HOOK)
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description("Have the bot answer when you say \"Hey Bob\"")
                .build();
    }

    private ApplicationCommandRequest registerStopListenCommand() {
        voiceCommandMap.put(STOP_LISTEN_COMMAND_HOOK, this::stopListenCommand);
        return ApplicationCommandRequest.builder()
                .name(STOP_LISTEN_COMMAND_HOOK)
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description("Have the bot stop listening to you")
                .build();
    }

    public Mono<Void> listenCommand(final Intent intent) {
        return reply(intent, listenFunction(intent.messageCreateEvent().getMember().orElseThrow()));
    }

    public Mono<Void> listenCommand(final ApplicationCommandInteractionEvent event) {
        return deferThenReply(event, listenFunction(getMember(event)));
    }

    public Mono<Void> stopListenCommand(final Intent intent) {
        return reply(intent, stopListenFunction(intent.messageCreateEvent().getMember().orElseThrow()));
    }

    public Mono<Void> stopListenCommand(final ApplicationCommandInteractionEvent event) {
        return deferThenReply(event, stopListenFunction(getMember(event)));
    }

    private Mono<String> listenFunction(final Member member) {
        return serverResources.startListening(member)
                .then(Mono.fromSupplier(() -> String.format(LISTENING_MESSAGE, member.getDisplayName())));
    }

    private Mono<String> stopListenFunction(final Member member) {
        return serverResources.stopListening(member)
                .then(Mono.fromSupplier(() -> String.format(STOPPED_LISTENING_MESSAGE, member.getDisplayName())));
    }

    private static Mono<Void> reply(final Intent intent, final Mono<String> message) {
        return message
                .flatMap(text -> intent.messageCreateEvent().getMessage().getChannel()
                        .flatMap(channel -> channel.createMessage(text)))
                .then();
    }

    public Mono<Void> voicesCommand(Intent intent) {
        return intent.messageCreateEvent().getMessage().getChannel()
                .flatMap(channel -> voicesFunction(intent.intentContext()).flatMap(channel::createMessage))
                .then();
    }

    public Mono<Void> voicesCommand(ApplicationCommandInteractionEvent applicationCommandInteractionEvent) {
        final var language = findApplicationOption(applicationCommandInteractionEvent, VOICES_COMMAND_LANGUAGE_OPTION)
                .map(ApplicationCommandInteractionOptionValue::asString)
                .orElse(null);
        return deferThenReply(applicationCommandInteractionEvent, voicesFunction(language));
    }

    private Mono<String> voicesFunction(final String language) {
        return Mono.fromCallable(() -> serverResources.textToSpeech().getListOfVoices(language))
                .subscribeOn(Schedulers.boundedElastic())
                .map(voices -> voices.isEmpty() ? "No voices found for that language." : LimitsHelper.truncateList(voices, LimitsHelper.MESSAGE_LIMIT));
    }

    public Mono<Void> myVoiceAll(Intent intent) {
        final var tts = serverResources.textToSpeech();
        return Mono.justOrEmpty(intent.messageCreateEvent().getMessage())
                .flatMap(Message::getChannel)
                .flatMap(channel -> {
                    Optional<Member> member = intent.messageCreateEvent().getMember();
                    String returnMessage;
                    if (intent.intentContext() != null) {
                        String[] voiceParams = intent.intentContext().split(" ");
                        String gender = voiceParams.length >= 1 ? voiceParams[0] : null;
                        String voiceName = voiceParams.length >= 2 ? voiceParams[1] : null;
                        Double pitch = voiceParams.length >= 3 ? Double.valueOf(voiceParams[2]) : null;
                        Double speakingRate = voiceParams.length >= 4 ? Double.valueOf(voiceParams[3]) : null;
                        returnMessage = tts.setMemberVoiceConfig(member.get(), gender, voiceName, pitch, speakingRate).toString();
                    } else {
                        returnMessage = tts.getMemberVoiceString(member.get());
                    }
                    return channel.createMessage(returnMessage);
                })
                .then();
    }

    public Mono<Void> myVoice(Intent intent) {
        final var tts = serverResources.textToSpeech();
        return Mono.justOrEmpty(intent.messageCreateEvent().getMessage())
                .flatMap(Message::getChannel)
                .flatMap(channel -> {
                    Optional<Member> member = intent.messageCreateEvent().getMember();
                    String returnMessage;
                    if (intent.intentContext() != null) {
                        returnMessage = tts.setMemberVoiceConfig(member.get(), null, intent.intentContext().trim(), null, null).toString();
                    } else {
                        returnMessage = String.format(":hear_no_evil: No voice provided! To see list of voices try `@BobJr voices`");
                    }
                    return channel.createMessage(returnMessage);
                })
                .then();
    }

    public Mono<Void> pitchCommand(Intent intent) {
        final var member = intent.messageCreateEvent().getMember().orElseThrow();
        return intent.messageCreateEvent().getMessage().getChannel()
                .flatMap(channel -> channel.createMessage(pitchFunction(member, Optional.ofNullable(intent.intentContext()))))
                .then();
    }

    public Mono<Void> pitchCommand(final ApplicationCommandInteractionEvent applicationCommandInteractionEvent) {
        final var member = getMember(applicationCommandInteractionEvent);
        // the registered choices are "pitch_up" and "pitch_down"; pitchFunction expects "up" and "down"
        final var pitchValue = findApplicationOption(applicationCommandInteractionEvent, PITCH_COMMAND_SET_OPTION)
                .map(ApplicationCommandInteractionOptionValue::asString)
                .map(choice -> switch (choice) {
                    case PITCH_COMMAND_OPTION_UP -> "up";
                    case PITCH_COMMAND_OPTION_DOWN -> "down";
                    default -> choice;
                });
        return applicationCommandInteractionEvent.reply(pitchFunction(member, pitchValue)).then();
    }

    private String pitchFunction(final Member member, final Optional<String> pitchValueOp) {
        final String defaultValue = "DEFAULT_VALUE";
        final String pitchValue = pitchValueOp.orElse(defaultValue);
        final var tts = serverResources.textToSpeech();

        final double currentPitch = tts.getMemberVoice(member).getAudioConfig().getPitch();

        final StringBuilder stringBuilder = new StringBuilder();
        switch (pitchValue) {
            case "up":
                tts.getMemberVoice(member).setPitchInAudioConfigBuilder(Math.min(currentPitch + .5, LimitsHelper.PitchLimits.upperLimit));
                break;
            case "down":
                tts.getMemberVoice(member).setPitchInAudioConfigBuilder(Math.max(currentPitch - .5, LimitsHelper.PitchLimits.lowerLimit));
                break;
            case defaultValue:
                break;
            default:
                if (pitchValue.matches(RegexHelper.POS_NEG_DECIMAL_REGEX)) {
                    final double doubleValue = Double.parseDouble(pitchValue) > 0 ?
                            Math.min(Double.parseDouble(pitchValue), LimitsHelper.PitchLimits.upperLimit) :
                            Math.max(Double.parseDouble(pitchValue), LimitsHelper.PitchLimits.lowerLimit);
                    tts.getMemberVoice(member).setPitchInAudioConfigBuilder(doubleValue);
                } else {
                    stringBuilder.append(String.format(":no_entry_sign: Invalid input provided.%n"));
                }
        }
        tts.getMemberVoice(member).rebuildAudioConfig();
        stringBuilder.append(String.format("Current pitch value: %s",
                tts.getMemberVoice(member).getAudioConfig().getPitch()));
        return stringBuilder.toString();
    }

    public Mono<Void> speakingRate(Intent intent) {
        final var tts = serverResources.textToSpeech();
        return Mono.justOrEmpty(intent.messageCreateEvent().getMessage())
                .flatMap(Message::getChannel)
                .flatMap(channel -> {
                    final String defaultValue = "DEFAULT_VALUE";
                    Member member = intent.messageCreateEvent().getMember().get();
                    double currentSpeakingRate = tts.getMemberVoice(member).getAudioConfig().getSpeakingRate();
                    final String context = Optional.ofNullable(intent.intentContext()).orElse(defaultValue);
                    final StringBuilder stringBuilder = new StringBuilder();
                    switch (context) {
                        case "up":
                            tts.getMemberVoice(member).setSpeakingRateInAudioConfigBuilder(Math.min(currentSpeakingRate + .5, LimitsHelper.SpeakingRateLimits.upperLimit));
                            break;
                        case "down":
                            tts.getMemberVoice(member).setSpeakingRateInAudioConfigBuilder(Math.max(currentSpeakingRate - .5, LimitsHelper.SpeakingRateLimits.lowerLimit));
                            break;
                        case defaultValue:
                            break;
                        default:
                            if (context.matches(RegexHelper.POS_DECIMAL_REGEX)) {
                                final double doubleValue = Double.parseDouble(context) > 0 ?
                                        Math.min(Double.parseDouble(context), LimitsHelper.SpeakingRateLimits.upperLimit) :
                                        Math.max(Double.parseDouble(context), LimitsHelper.SpeakingRateLimits.lowerLimit);
                                tts.getMemberVoice(member).setSpeakingRateInAudioConfigBuilder(doubleValue);
                            } else {
                                stringBuilder.append(String.format(":no_entry_sign: Invalid input provided.%n"));
                            }
                    }
                    tts.getMemberVoice(member).rebuildAudioConfig();
                    stringBuilder.append(String.format("Current speaking rate value: %s",
                            tts.getMemberVoice(member).getAudioConfig().getSpeakingRate()));
                    return channel.createMessage(stringBuilder.toString());
                })
                .then();
    }

    public Mono<Void> ttsCommand(Intent intent) {
        // join channel
        final var member = intent.messageCreateEvent().getMember().orElseThrow();

        return ttsFunction(member, intent.intentContext(), true);
    }

    public Mono<Void> ttsCommand(ApplicationCommandInteractionEvent applicationCommandInteractionEvent) {
        final var member = getMember(applicationCommandInteractionEvent);

        final var text = getApplicationOptionString(applicationCommandInteractionEvent, TTS_COMMAND_TEXT_OPTION);
        return deferThenReply(applicationCommandInteractionEvent, ttsFunction(member, text, true).thenReturn("Playing TTS"));
    }

    public Mono<Void> ttsFunction(Member member, String tts, boolean joinChannel) {
        if (tts == null || tts.isBlank()) {
            return Mono.error(new UserFacingException("Tell me what to say."));
        }
        final Mono<Void> joinMono = joinChannel ? serverResources.joinMemberChannel(member) : Mono.empty();
        return joinMono.then(Mono.defer(() -> serverResources.speak(member, tts)));
    }

    @Override
    public Map<String, ApplicationCommandInterface> getApplicationCommandInterfaces() {
        return voiceCommandMap;
    }

    @Override
    public List<ApplicationCommandRequest> getApplicationCommandRequests() {
        return List.of(registerTtsCommand(), registerVoicesCommand(), registerPitchCommand(),
                registerListenCommand(), registerStopListenCommand());
    }
}
