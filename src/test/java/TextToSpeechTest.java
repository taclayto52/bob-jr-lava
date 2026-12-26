import com.bob.jr.TextToSpeech.MemberVoiceConfig;
import com.bob.jr.TextToSpeech.TextToSpeech;
import com.google.api.core.ApiFuture;
import com.google.api.core.ApiFutures;
import com.google.api.gax.rpc.ApiCallContext;
import com.google.api.gax.rpc.UnaryCallable;
import com.google.cloud.texttospeech.v1.*;
import com.google.cloud.texttospeech.v1.stub.TextToSpeechStub;
import com.google.protobuf.ByteString;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests our own text to speech logic against a fake Google client: no network or credentials needed.
 */
public class TextToSpeechTest {

    private final FakeStub google = new FakeStub();
    @TempDir
    Path tempDir;
    private File outputFile;
    private TextToSpeech textToSpeech;

    @BeforeEach
    public void setup() {
        outputFile = tempDir.resolve("output.opus").toFile();
        textToSpeech = new TextToSpeech(TextToSpeechClient.create(google), outputFile);
    }

    @Test
    public void synthesizeWritesReturnedAudioToFile() throws IOException {
        final String location = textToSpeech.synthesizeText(null, "hello");

        assertEquals(outputFile.getPath(), location);
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(outputFile.toPath()));
    }

    @Test
    public void synthesizeSendsTextWithDefaultVoice() {
        textToSpeech.synthesizeText("hello");

        final var defaults = new MemberVoiceConfig();
        assertEquals("hello", google.synthesizeRequest.getInput().getText());
        assertEquals(defaults.getVoiceSelectionParams(), google.synthesizeRequest.getVoice());
        assertEquals(defaults.getAudioConfig(), google.synthesizeRequest.getAudioConfig());
    }

    @Test
    public void voicesAreCommaSeparated() {
        assertEquals("voice-a,voice-b", textToSpeech.getListOfVoices("en-gb"));
        assertEquals("en-gb", google.listRequest.getLanguageCode());
    }

    @Test
    public void voicesDefaultToUsEnglish() {
        textToSpeech.getListOfVoices(null);
        assertEquals("en-us", google.listRequest.getLanguageCode());
    }

    @Test
    public void memberVoiceSettingsApplyAfterRebuild() {
        final var config = new MemberVoiceConfig();
        config.setGenderInVoiceSelectionParams("male");
        config.setVoiceNameInVoiceSelectionParams("voice-a");
        config.setPitchInAudioConfigBuilder(2.5);
        config.setSpeakingRateInAudioConfigBuilder(1.5);
        config.rebuildAll();

        assertEquals(SsmlVoiceGender.MALE, config.getVoiceSelectionParams().getSsmlGender());
        assertEquals("voice-a", config.getVoiceSelectionParams().getName());
        assertEquals(2.5, config.getAudioConfig().getPitch());
        assertEquals(1.5, config.getAudioConfig().getSpeakingRate());
    }

    private static class FakeStub extends TextToSpeechStub {
        private SynthesizeSpeechRequest synthesizeRequest;
        private ListVoicesRequest listRequest;

        @Override
        public UnaryCallable<SynthesizeSpeechRequest, SynthesizeSpeechResponse> synthesizeSpeechCallable() {
            return new UnaryCallable<>() {
                @Override
                public ApiFuture<SynthesizeSpeechResponse> futureCall(final SynthesizeSpeechRequest request, final ApiCallContext context) {
                    synthesizeRequest = request;
                    return ApiFutures.immediateFuture(SynthesizeSpeechResponse.newBuilder()
                            .setAudioContent(ByteString.copyFrom(new byte[]{1, 2, 3})).build());
                }
            };
        }

        @Override
        public UnaryCallable<ListVoicesRequest, ListVoicesResponse> listVoicesCallable() {
            return new UnaryCallable<>() {
                @Override
                public ApiFuture<ListVoicesResponse> futureCall(final ListVoicesRequest request, final ApiCallContext context) {
                    listRequest = request;
                    return ApiFutures.immediateFuture(ListVoicesResponse.newBuilder()
                            .addVoices(Voice.newBuilder().setName("voice-a"))
                            .addVoices(Voice.newBuilder().setName("voice-b")).build());
                }
            };
        }

        @Override
        public void close() {
        }

        @Override
        public void shutdown() {
        }

        @Override
        public boolean isShutdown() {
            return true;
        }

        @Override
        public boolean isTerminated() {
            return true;
        }

        @Override
        public void shutdownNow() {
        }

        @Override
        public boolean awaitTermination(final long duration, final TimeUnit unit) {
            return true;
        }
    }
}
