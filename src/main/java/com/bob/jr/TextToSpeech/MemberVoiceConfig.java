package com.bob.jr.TextToSpeech;

import com.google.cloud.texttospeech.v1.AudioConfig;
import com.google.cloud.texttospeech.v1.AudioEncoding;
import com.google.cloud.texttospeech.v1.SsmlVoiceGender;
import com.google.cloud.texttospeech.v1.VoiceSelectionParams;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MemberVoiceConfig {

    private static final Pattern LANGUAGE_CODE = Pattern.compile("^([A-Za-z]{2,3}-[A-Za-z0-9]{2,4})-");

    private VoiceSelectionParams voiceSelectionParams;
    private AudioConfig audioConfig;
    private final VoiceSelectionParams.Builder voiceSelectionParamsBuilder;
    private final AudioConfig.Builder audioConfigBuilder;

//    private static final String defaultVoiceString = "cmn-CN-Chirp3-HD-Achernar";
    private static final String defaultVoiceString = "pl-PL-Chirp3-HD-Fenrir";
    private static final VoiceSelectionParams.Builder defaultVoiceSelectionParamsBuilder = VoiceSelectionParams.newBuilder()
            .setLanguageCode("pl-PL")
            .setName(defaultVoiceString);
    private static final VoiceSelectionParams defaultVoiceSelectionParams = defaultVoiceSelectionParamsBuilder.build();
    private static final AudioConfig.Builder defaultAudioConfigBuilder = AudioConfig.newBuilder().setAudioEncoding(AudioEncoding.OGG_OPUS);
    private static final AudioConfig defaultAudioConfig = defaultAudioConfigBuilder
            .setSpeakingRate(0.75)
            .build();

    public MemberVoiceConfig() {
        this(defaultVoiceSelectionParams, defaultAudioConfig);
    }

    public MemberVoiceConfig(VoiceSelectionParams voiceSelectionParams, AudioConfig audioConfig) {
        this.voiceSelectionParams = voiceSelectionParams;
        this.audioConfig = audioConfig;
        this.voiceSelectionParamsBuilder = defaultVoiceSelectionParamsBuilder.clone();
        this.audioConfigBuilder = defaultAudioConfigBuilder.clone();
    }

    public VoiceSelectionParams getVoiceSelectionParams() {
        return voiceSelectionParams;
    }

    public void setGenderInVoiceSelectionParams(String gender) {
        Optional<String> genderOptional = Optional.ofNullable(gender);

        genderOptional.ifPresent(genderPres -> {
            SsmlVoiceGender ssmlVoiceGender = switch (genderPres.toLowerCase(Locale.ENGLISH)) {
                case "male" -> SsmlVoiceGender.MALE;
                case "female" -> SsmlVoiceGender.FEMALE;
                default -> SsmlVoiceGender.NEUTRAL;
            };
            voiceSelectionParamsBuilder.setSsmlGender(ssmlVoiceGender);
        });
    }

    public void setVoiceNameInVoiceSelectionParams(String voiceName) {
        Optional<String> voiceNameOptional = Optional.ofNullable(voiceName);
        voiceNameOptional.ifPresent(name -> {
            voiceSelectionParamsBuilder.setName(name);
            // Google wants the language to match the voice, and voice names start with it: en-US-Standard-A
            final Matcher languageCode = LANGUAGE_CODE.matcher(name);
            if (languageCode.find()) {
                voiceSelectionParamsBuilder.setLanguageCode(languageCode.group(1));
            }
        });
    }

    public void setPitchInAudioConfigBuilder(Double pitch) {
        Optional<Double> pitchOptional = Optional.ofNullable(pitch);
        pitchOptional.ifPresent(audioConfigBuilder::setPitch);
    }

    public void setSpeakingRateInAudioConfigBuilder(Double speakingRate) {
        Optional<Double> speakingRateOptional = Optional.ofNullable(speakingRate);
        speakingRateOptional.ifPresent(speakingRatePres -> audioConfigBuilder.setSpeakingRate(speakingRate));
    }

    public void rebuildAudioConfig() {
        this.audioConfig = this.audioConfigBuilder.build();
    }

    public void rebuildVoiceSelectionParamsBuilder() {
        this.voiceSelectionParams = this.voiceSelectionParamsBuilder.build();
    }

    public void rebuildAll() {
        rebuildAudioConfig();
        rebuildVoiceSelectionParamsBuilder();
    }

    public void setVoiceSelectionParams(VoiceSelectionParams voiceSelectionParams) {
        this.voiceSelectionParams = voiceSelectionParams;
    }

    public AudioConfig getAudioConfig() {
        return audioConfig;
    }

    public void setAudioConfig(AudioConfig audioConfig) {
        this.audioConfig = audioConfig;
    }

    @Override
    public String toString() {
        return String.format("gender: %s%n" +
                        "voice: %s%n" +
                        "pitch: %f%n" +
                        "speaking rate: %f",
                voiceSelectionParams.getSsmlGender().getValueDescriptor(), voiceSelectionParams.getName(), audioConfig.getPitch(), audioConfig.getSpeakingRate());
    }

}
