package com.bob.jr.TextToSpeech;

import com.google.cloud.texttospeech.v1.*;
import com.google.protobuf.ByteString;
import discord4j.core.object.entity.Member;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class TextToSpeech {

    private final Map<Member, MemberVoiceConfig> memberVoiceMap = new ConcurrentHashMap<>();
    private final TextToSpeechClient textToSpeechClient;
    private final Logger logger = LoggerFactory.getLogger(TextToSpeech.class);

    public TextToSpeech() throws IOException {
        this(TextToSpeechClient.create());
    }

    public TextToSpeech(final TextToSpeechClient textToSpeechClient) {
        this.textToSpeechClient = textToSpeechClient;
    }

    /**
     * Speaks text in a member's voice.
     *
     * @return a new audio file, which the caller must delete
     */
    public Path synthesizeText(final Member member, final String text) throws IOException {
        final MemberVoiceConfig memberVoiceConfig = getMemberVoice(member);
        final SynthesisInput input = SynthesisInput.newBuilder().setText(text).build();

        final ByteString audio = textToSpeechClient
                .synthesizeSpeech(input, memberVoiceConfig.getVoiceSelectionParams(), memberVoiceConfig.getAudioConfig())
                .getAudioContent();
        if (audio.isEmpty()) {
            throw new IOException("Google returned no audio");
        }

        // one file per request, so people speaking at the same time can't overwrite each other
        final Path file = Files.createTempFile("bob-jr-tts-", ".opus");
        try {
            return Files.write(file, audio.toByteArray());
        } catch (final IOException e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    public String getListOfVoices(final String language) {
        final String finalLanguage = Optional.ofNullable(language).orElse("en-us");

        logger.info("getting list of voices for language: {}", finalLanguage);
        final ListVoicesResponse listVoicesResponse = textToSpeechClient.listVoices(finalLanguage);
        return listVoicesResponse.getVoicesList()
                .stream()
                .map(Voice::getName)
                .reduce("", (accu, voiceName) -> String.format("%s%s%s", accu, accu != "" ? "," : "", voiceName));

    }

    public MemberVoiceConfig setMemberVoiceConfig(final Member member, final String gender, final String voiceName, final Double pitch, final Double speakingRate) {
        final MemberVoiceConfig memberVoiceConfig = getMemberVoice(member);
        memberVoiceConfig.setGenderInVoiceSelectionParams(gender);
        memberVoiceConfig.setVoiceNameInVoiceSelectionParams(voiceName);
        memberVoiceConfig.setPitchInAudioConfigBuilder(pitch);
        memberVoiceConfig.setSpeakingRateInAudioConfigBuilder(speakingRate);

        memberVoiceConfig.rebuildAll();
        return memberVoiceConfig;
    }

    public MemberVoiceConfig getMemberVoice(final Member member) {
        return memberVoiceMap.computeIfAbsent(member, key -> new MemberVoiceConfig());
    }

    public String getMemberVoiceString(final Member member) {
        return getMemberVoice(member).toString();
    }

}
