import com.bob.jr.TextToSpeech.TextToSpeech;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;

public class TextToSpeechTest {

    // calls the live Google API, so it only runs when asked for
    @Test
    @EnabledIfEnvironmentVariable(named = "RUN_LIVE_TTS_TEST", matches = "true")
    public void verifyTextToSpeech() throws IOException{
        TextToSpeech textToSpeech = new TextToSpeech();
        textToSpeech.synthesizeText("ERROR ERROR ERROR!");
    }

}
