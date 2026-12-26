package com.bob.jr.commands;

import com.bob.jr.Intent;
import com.bob.jr.interfaces.ApplicationCommandInterface;
import com.bob.jr.utils.LimitsHelper;
import com.bob.jr.utils.RegexHelper;
import com.bob.jr.utils.ServerResources;
import discord4j.core.event.domain.interaction.ApplicationCommandInteractionEvent;
import discord4j.core.object.VoiceState;
import discord4j.core.object.command.ApplicationCommand;
import discord4j.core.object.command.ApplicationCommandInteractionOptionValue;
import discord4j.core.object.command.ApplicationCommandOption;
import discord4j.core.object.entity.Member;
import discord4j.core.object.entity.Message;
import discord4j.core.object.entity.channel.VoiceChannel;
import discord4j.discordjson.json.ApplicationCommandOptionData;
import discord4j.discordjson.json.ApplicationCommandRequest;
import discord4j.discordjson.json.ImmutableApplicationCommandOptionChoiceData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.bob.jr.utils.ApplicationCommandUtil.deferThenReply;
import static com.bob.jr.utils.ApplicationCommandUtil.findApplicationOption;
import static com.bob.jr.utils.ApplicationCommandUtil.getApplicationOptionString;

public class VoiceCommands implements CommandRegistrar {

    private final ServerResources serverResources;
    private final CommandStore commandStore;
    private final Logger logger = LoggerFactory.getLogger(VoiceCommands.class.getName());
    private final Map<String, ApplicationCommandInterface> voiceCommandMap = new HashMap<>();
    private final String TTS_COMMAND_HOOK = "tts";
    private final String VOICES_COMMAND_HOOK = "voices";
    private final String PITCH_COMMAND_HOOK = "pitch";

    private final String TTS_COMMAND_TEXT_OPTION = "tts_text";
    private final String VOICES_COMMAND_LANGUAGE_OPTION = "voices_language";
    private final String PITCH_COMMAND_SET_OPTION = "pitch_set";

    private static final String PITCH_COMMAND_OPTION_UP = "pitch_up";
    private static final String PITCH_COMMAND_OPTION_DOWN = "pitch_down";

    public VoiceCommands(ServerResources serverResources, CommandStore commandStore) {
        this.serverResources = serverResources;
        this.commandStore = commandStore;
    }

    public Disposable registerPitchCommand() {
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
        return commandStore.registerCommand(pitchApplicationCommand);
    }

    public Disposable registerTtsCommand() {
        final var playCommandOption = ApplicationCommandOptionData.builder()
                .name(TTS_COMMAND_TEXT_OPTION)
                .description("Text to turn to speech.")
                .type(ApplicationCommandOption.Type.STRING.getValue())
                .required(true)
                .build();

        final ApplicationCommandRequest ttsApplicationCommand = ApplicationCommandRequest.builder()
                .name(TTS_COMMAND_HOOK)
                .type(ApplicationCommand.Type.CHAT_INPUT.getValue())
                .description("Play an audio source")
                .addAllOptions(List.of(playCommandOption))
                .build();

        voiceCommandMap.put(TTS_COMMAND_HOOK, this::ttsCommand);
        return commandStore.registerCommand(ttsApplicationCommand);
    }

    public Disposable registerVoicesCommand() {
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
        return commandStore.registerCommand(voicesApplicationCommand);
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
        final var member = applicationCommandInteractionEvent.getInteraction().getMember().orElseThrow();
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
        final var member = applicationCommandInteractionEvent.getInteraction().getMember().orElseThrow();

        final var text = getApplicationOptionString(applicationCommandInteractionEvent, TTS_COMMAND_TEXT_OPTION);
        return deferThenReply(applicationCommandInteractionEvent, ttsFunction(member, text, true).thenReturn("Playing TTS"));
    }

    public Mono<Void> ttsFunction(Member member, String tts, boolean joinChannel) {
        final Mono<Void> joinMono = joinChannel ?
                member.getVoiceState()
                        .flatMap(VoiceState::getChannel)
                        .cast(VoiceChannel.class)
                        .flatMap(serverResources::joinVoiceChannel)
                        .then() :
                Mono.empty();

        return joinMono
                .then(Mono.fromCallable(() -> serverResources.textToSpeech().synthesizeText(member, tts))
                        .subscribeOn(Schedulers.boundedElastic()))
                .doOnNext(fileLocation -> serverResources.audioPlayerManager().loadItem(fileLocation, serverResources.trackScheduler()))
                .then();
    }

    public Map<String, ApplicationCommandInterface> getApplicationCommandInterfaces() {
        return voiceCommandMap;
    }

    @Override
    public Disposable registerCommands() {
        return Flux.fromIterable(List.of(registerTtsCommand(), registerVoicesCommand(), registerPitchCommand()))
                .doOnComplete(() -> logger.info("Finished registering {}", VoiceCommands.class.getName()))
                .blockLast();
    }
}
