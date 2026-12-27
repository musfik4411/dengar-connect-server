package app.dengar.voice;

import static org.junit.Assert.*;
import org.robolectric.RuntimeEnvironment;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class CallVoiceTest {
    @Test public void rejectsInvalidSpeedAndUnsupportedVoiceLanguage() {
        AtomicReference<Boolean> result=new AtomicReference<>();
        CallVoice voice=new CallVoice(RuntimeEnvironment.getApplication(),(id,ok)->result.set(ok));
        voice.say(1,"hi-IN","नमस्ते",Float.NaN,"");
        assertEquals(Boolean.FALSE,result.get());
        result.set(null);
        voice.say(2,"hi-IN","नमस्ते",2f,"");
        assertEquals(Boolean.FALSE,result.get());
        AtomicReference<String> voices=new AtomicReference<>();
        voice.voices("xx-XX",voices::set);
        assertEquals("[]",voices.get());
        voice.close();
    }
}
