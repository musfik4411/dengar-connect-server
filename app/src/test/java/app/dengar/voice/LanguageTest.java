package app.dengar.voice;

import static app.dengar.voice.Session.*;
import static app.dengar.voice.Session.Target.*;
import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class LanguageTest {
    private final FakeServices phone = new FakeServices();
    private final Session session = new Session(phone);

    @Test public void futurePlansAndMeetingStatus() {
        assertEquals("मुझे आने वाले दिन दफ्तर जाना है लेकिन बैठक का समय अभी तय नहीं हुआ है",
                SmartHindi.normalize("मुझे कल ऑफिस जाना है बट मीटिंग का वक्त अभी तक फाइनलाइज नहीं हुआ है"));
        assertEquals("कल गया था", SmartHindi.normalize("कल गया था"));
    }

    @Test public void romanHindiPreservesMixedWords() {
        assertEquals("mujhe kal office jaana hai.", Hinglish.render("मुझे कल office जाना है।"));
        assertEquals("main paani chahta hoon", Hinglish.render("मैं पानी चाहता हूँ"));
        assertEquals("meeting ka waqt 10 AM", Hinglish.render("मीटिंग का वक़्त 10 AM"));
        assertEquals("Hello, namaste", Hinglish.render("Hello, नमस्ते"));
        assertEquals("Urdu وقت 12", Hinglish.render("Urdu وقت 12"));
    }

    private void start() {
        session.start();
        phone.speech.ready();
    }

    @Test public void choosingAnIdleTabDoesNotStartDownloadsOrRecording() {
        session.select(URDU);
        session.select(HINDI);
        assertTrue(phone.models.isEmpty());
        assertEquals(0, phone.opens);
        start();
        assertEquals(Arrays.asList(HINDI), phone.models);
    }

    @Test public void changeDuringSetupStartsOnlyOnceWithRequestedLanguage() {
        phone.autoPrepare = false;
        session.start();
        session.select(URDU);
        phone.preparations.get(0).accept(true);
        assertEquals(0, phone.opens);
        phone.preparations.get(1).accept(true);
        assertEquals(1, phone.opens);
        assertEquals(Phase.STARTING, session.phase());
    }

    @Test public void switchingDuringSpeechReplacesOnlyTheTranslation() {
        start();
        Speech listener = phone.speech;
        listener.partial("saya");
        phone.advance(240);
        session.select(HINDI);
        phone.advance(240);
        session.select(URDU);
        phone.advance(240);
        assertEquals(Arrays.asList(ENGLISH, HINDI, URDU), phone.languages);
        phone.translations.get(2).accept("میں");
        phone.translations.get(0).accept("I");
        phone.translations.get(1).accept("मैं");
        assertEquals("میں", session.output(session.draft()).text);
        assertSame(listener, phone.speech);
        assertEquals(0, phone.releases);
        assertEquals("", session.copy(Copy.TRANSLATION));
        listener.partial("saya di sini");
        phone.advance(240);
        listener.result("saya di sini", 0.9f);
        phone.translations.get(3).accept("stale");
        assertNull(session.output(session.lines.get(0)).text);
        phone.translations.get(4).accept("میں یہاں ہوں");
        assertEquals("میں یہاں ہوں", session.copy(Copy.TRANSLATION));
    }

    @Test public void finalResultsAreCachedIndependentlyEvenWhenTheyArriveOutOfOrder() {
        start();
        phone.speech.result("terima kasih", 1);
        session.stop();
        session.select(HINDI);
        session.select(URDU);
        phone.translations.get(2).accept("شکریہ");
        phone.translations.get(1).accept("धन्यवाद");
        phone.translations.get(0).accept("Thank you");
        assertEquals("terima kasih\nشکریہ", session.copy(Copy.BOTH));
        session.select(ENGLISH);
        assertEquals("Thank you", session.copy(Copy.TRANSLATION));
        session.select(HINDI);
        assertEquals("धन्यवाद", session.copy(Copy.TRANSLATION));
        assertEquals(3, phone.translations.size());
        assertFalse(session.active());
    }

    @Test public void failureLoadingAnotherModelKeepsTheRecorderAndCanRecover() {
        start();
        phone.autoPrepare = false;
        session.select(HINDI);
        phone.speech.result("air", -1);
        phone.preparations.get(1).accept(false);
        assertTrue(session.active());
        assertEquals(Model.FAILED, session.model());
        assertEquals("air", session.copy(Copy.INDONESIAN));
        session.retryModel();
        phone.preparations.get(2).accept(true);
        phone.translations.get(0).accept("पानी");
        assertEquals("पानी", session.copy(Copy.TRANSLATION));
    }

    @Test public void backlogIsBoundedNewestFirstAndCopyRespectsSpeechOrder() {
        start();
        for (String word : Arrays.asList("satu","dua","tiga")) {
            phone.speech.result(word, -1);
            phone.advance(250);
        }
        session.stop();
        session.select(HINDI);
        assertEquals(Arrays.asList("satu", "dua", "tiga", "tiga", "dua"), phone.sources);
        phone.translations.get(4).accept("दो");
        phone.translations.get(5).accept("एक");
        phone.translations.get(3).accept("तीन");
        assertEquals("एक\nदो\nतीन", session.copy(Copy.TRANSLATION));
    }

    @Test public void stopOrClearCannotBeReversedByDownloads() {
        phone.autoPrepare = false;
        session.start();
        session.select(HINDI);
        session.stop();
        phone.preparations.get(0).accept(true);
        phone.preparations.get(1).accept(true);
        assertEquals(0, phone.opens);
        phone.autoPrepare = true;
        start();
        phone.speech.result("siang", -1);
        session.select(URDU);
        session.clear();
        phone.translations.get(0).accept("दोपहर");
        phone.translations.get(1).accept("دوپہر");
        assertTrue(session.lines.isEmpty());
        assertFalse(session.active());
    }

    @Test public void timingDistinguishesNewRecognitionFromHistory() {
        start();
        phone.speech.end();
        phone.advance(320);
        phone.speech.result("teh", 1);
        phone.advance(22);
        phone.translations.get(0).accept("tea");
        assertTrue(session.timingReport().contains("End signal to result 342 ms"));
        session.select(HINDI);
        phone.advance(35);
        phone.translations.get(1).accept("चाय");
        assertFalse(session.timingReport().contains("End signal"));
        assertTrue(session.timingReport().contains("Translation 35 ms"));
    }

    @Test public void standaloneGreetingHasAnExplicitCorrectionWithoutChangingLongerSentences() {
        start();
        phone.speech.result("Apa kabar?", -1);
        assertEquals("How are you?", session.copy(Copy.TRANSLATION));
        session.select(URDU);
        assertEquals("آپ کیسے ہیں؟", session.copy(Copy.TRANSLATION));
        session.select(HINDI);
        assertEquals("आप कैसे हैं?", session.copy(Copy.TRANSLATION));
        assertTrue(session.timingReport().contains("Phrasebook"));
        phone.advance(250);
        phone.speech.result("apa kabar keluargamu", -1);
        assertEquals(Arrays.asList("apa kabar keluargamu"), phone.sources);
    }
}
