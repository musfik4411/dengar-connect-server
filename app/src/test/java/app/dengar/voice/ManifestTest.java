package app.dengar.voice;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import org.junit.Test;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSpeechRecognizer;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class ManifestTest {
    @Test @Config(sdk = {26, 36}) public void appLoadsWithoutStartingSpeech() {
        Context context = RuntimeEnvironment.getApplication();
        assertEquals("Dengar", context.getString(context.getApplicationInfo().labelRes));
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            assertEquals(View.VISIBLE, controller.get().findViewById(R.id.toggle).getVisibility());
            assertNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        }
    }

    @Test public void privateServerLinkValidation() {
        String token="a".repeat(48);
        assertTrue(CallActivity.valid("https://private-call.trycloudflare.com#"+token));
        assertTrue(CallActivity.valid("https://dengar-private.onrender.com#"+token));
        assertFalse(CallActivity.valid("https://dengar-private.onrender.com.attacker.example#"+token));
        assertFalse(CallActivity.valid("http://dengar-private.onrender.com#"+token));
        assertFalse(CallActivity.valid("https://attacker.example#"+token));
        assertFalse(CallActivity.valid("https://private-call.trycloudflare.com/#"+token+"."+token));
    }

    @Test public void localTermsAndNaturalPhrases(){
        LocalWords.load(RuntimeEnvironment.getApplication());
        LocalWords g=LocalWords.shared;
        assertEquals("Aku mau makan paratha",g.new Phrase("मुझे पराठा खाना है।").direct(Session.Target.INDONESIAN));
        assertEquals("मुझे Binjai जाना है",g.new Phrase("Aku mau ke Binjai").direct(Session.Target.HINDI));
        assertEquals("aloo paratha",g.new Phrase("आलू पराठा").direct(Session.Target.ENGLISH));
        assertTrue(g.new Phrase("parathasomething").words.isEmpty());
        assertEquals("paratha",LocalWords.mark("paratha").toString());
    }

    @Test public void expandedVocabulary(){
        LocalWords.load(RuntimeEnvironment.getApplication());
        LocalWords g=LocalWords.shared;
        for(String term:new String[]{"Gelas","piring","sendok","jilbab","baju","celana","sate","Nasi goreng",
                "bakso","घी","चपाती","Rajiv Chowk","Sun Plaza","Amul","Priya","haldi","mangga","bayam"})
            assertTrue(term,g.pattern.matcher(term).matches());
        assertEquals("ghee",g.new Phrase("घी").direct(Session.Target.INDONESIAN));
        assertEquals("ghee",Hinglish.render("घी"));
        assertEquals("sendok dan 87651109",g.new Phrase("sendok dan sate").masked);
        assertEquals("nasi goreng kampung",g.new Phrase("Nasi Goreng Kampung").direct(Session.Target.HINDI));
        assertTrue(g.hindi.size()<=150 && g.indonesian.size()<=150);
    }

    @Test public void localTermsRestoreAndRejectMissingMarkers(){
        LocalWords.load(RuntimeEnvironment.getApplication());
        var phrase=LocalWords.shared.new Phrase("paratha di Binjai");
        assertEquals("Binjai paratha",phrase.restore("87651209 87651109"));
        assertNull(phrase.restore("87651109"));
        assertNull(phrase.restore("87651109 87651109 87651209"));
    }

    @Test public void onlyExpectedPermissions() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        var info = context.getPackageManager().getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS);
        var expected = new HashSet<>(Arrays.asList("android.permission.MODIFY_AUDIO_SETTINGS", "android.permission.CAMERA", "android.permission.RECORD_AUDIO",
                "android.permission.POST_NOTIFICATIONS", "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_MICROPHONE", "android.permission.WAKE_LOCK",
                "android.permission.ACCESS_NETWORK_STATE", "android.permission.INTERNET",
                context.getPackageName() + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"));
        assertEquals(expected, new HashSet<>(Arrays.asList(info.requestedPermissions)));
    }

    @Test public void platformRecognizerDeliversIndonesianAndReleases() {
        Context context = RuntimeEnvironment.getApplication();
        PhoneServices services = new PhoneServices(context);
        services.setBoost(false);
        FakeServices fake = new FakeServices();
        Session s = new Session(fake);
        s.start();
        services.listen(Session.Target.ENGLISH, fake.speech);
        shadowOf(Looper.getMainLooper()).idle();
        var recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        assertEquals("id-ID", recognizer.getLastRecognizerIntent()
                .getStringExtra(RecognizerIntent.EXTRA_LANGUAGE));
        recognizer.triggerOnReadyForSpeech(new Bundle());
        Bundle input = new Bundle();
        input.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,
                new ArrayList<>(Arrays.asList("di sini", "alternate")));
        recognizer.triggerOnPartialResults(input);
        assertEquals("di sini", s.draft().source);
        input.putFloatArray(SpeechRecognizer.CONFIDENCE_SCORES, new float[]{0.1f});
        recognizer.triggerOnEndOfSpeech();
        recognizer.triggerOnResults(input);
        assertTrue(s.lines.get(0).check);
        assertNull(s.draft());
        services.releaseRecognizer();
        assertTrue(recognizer.isDestroyed());
        services.close();
        s.close();
    }
}
