import com.bob.jr.TextToSpeech.TextToSpeech;
import org.junit.jupiter.api.Test;

import java.io.IOException;

public class TextToSpeechTest {

    @Test
    public void verifyTextToSpeech() throws IOException{
        TextToSpeech textToSpeech = new TextToSpeech();
        textToSpeech.synthesizeText("ERROR ERROR ERROR!");
    }

}
