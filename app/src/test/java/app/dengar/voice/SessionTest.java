package app.dengar.voice;

import static app.dengar.voice.Session.*;
import static org.junit.Assert.*;

import java.util.Arrays;
import org.junit.Test;

public class SessionTest {
    private final FakeServices f = new FakeServices();
    private final Session s = new Session(f);

    private void listen() {
        s.start();
        f.speech.ready();
    }

    @Test public void singleUtteranceStopsAndStillDeliversTranslation() {
        s.singleUtterance = true;
        listen();
        f.speech.result("saya ingin air", 1f);
        assertFalse(s.active());
        f.advance(2000);
        assertEquals(1, f.opens);
        f.translations.get(0).accept("I want water");
        assertEquals("I want water", s.output(s.lines.get(0)).text);
        s.start();
        assertEquals(2, f.opens);
        f.speech.ready();
        f.speech.error(Issue.SILENCE);
        f.advance(2000);
        assertFalse(s.active());
        assertEquals(2, f.opens);
    }

    @Test public void singleUtteranceRetriesBusyRecognizerOnce() {
        s.singleUtterance = true;
        listen();
        f.speech.error(Issue.BUSY);
        f.advance(1000);
        assertEquals(2, f.opens);
        f.speech.ready();
        f.speech.result("saya ingin air", 1f);
        assertFalse(s.active());
        f.translations.get(0).accept("I want water");
        assertEquals("I want water", s.output(s.lines.get(0)).text);
    }

    @Test public void singleUtterancePreservesUnclearPartialAsUnconfirmed() {
        s.singleUtterance = true;
        listen();
        f.speech.partial("saya ingin air");
        f.speech.error(Issue.UNCLEAR);
        assertFalse(s.active());
        assertTrue(s.lines.get(0).unconfirmed);
        f.translations.get(0).accept("I want water");
        assertEquals("I want water", s.output(s.lines.get(0)).text);
    }

    @Test public void finalOnlyWhileListeningContinues() {
        assertFalse(s.aloud());
        s.toggleRead();
        listen();
        f.speech.partial("air");
        f.advance(500);
        f.translations.get(0).accept("water");
        assertNull(f.spoken);
        f.speech.result("air panas", 1f);
        f.advance(600);
        assertEquals(2, f.opens);
        f.translations.get(1).accept("hot water");
        assertEquals("hot water", f.spoken);
        f.speech.ready();
        f.speech.result("terima kasih", 1f);
        f.translations.get(2).accept("thank you");
        assertEquals("hot water", f.spoken);
        f.finished.accept(true);
        assertEquals("thank you", f.spoken);
        f.finished.accept(true);
        assertEquals("thank you", s.output(s.lines.get(1)).text);
        f.advance(1000);
        assertEquals(3, f.opens);
        f.speech.ready();
        f.speech.beginning();
        f.speech.result("sampai jumpa", 1f);
        f.translations.get(3).accept("see you");
        assertEquals("see you", f.spoken);
    }

    @Test public void frozenOverlapWaitsAndEchoOfSecondIsSilent() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        f.advance(300);
        f.speech.ready();
        f.speech.partial("saya mau air");
        f.advance(300);
        f.translations.get(0).accept("I want water");
        f.speech.error(Issue.UNCLEAR);
        f.advance(1000);
        assertEquals("How are you?", f.spoken);
        f.finished.accept(true);
        assertEquals("I want water", f.spoken);
        f.speech.ready();
        f.speech.result("ai wan water", 1f);
        f.translations.get(1).accept("I want water!");
        f.finished.accept(true);
        assertNull(f.spoken);
    }

    @Test public void queuedAudioKeepsOrderAndStopClearsBacklog() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        for (String source : new String[]{"air", "makan"}) {
            f.advance(350);
            f.speech.ready();
            f.speech.result(source, 1f);
        }
        f.translations.get(1).accept("eat");
        f.finished.accept(true);
        assertNull(f.spoken);
        f.translations.get(0).accept("water");
        assertEquals("water", f.spoken);
        s.stop();
        f.finished.accept(true);
        assertNull(f.spoken);
    }

    @Test public void unrelatedRecognitionDuringQueuedPlaybackCannotCascade() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        f.advance(300);
        f.speech.ready();
        f.speech.result("ingin minum air", 1f);
        f.translations.get(0).accept("I want water");
        f.finished.accept(true);
        assertEquals("I want water", f.spoken);
        f.advance(300);
        f.speech.ready();
        f.speech.partial("teknisi");
        f.advance(300);
        f.translations.get(1).accept("technician");
        f.speech.error(Issue.UNCLEAR);
        f.finished.accept(true);
        f.advance(1500);
        assertNull(f.spoken);
        assertTrue(s.active());
    }

    @Test public void distortedEchoCannotReplayAfterDelayedNoMatch() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        f.advance(300);
        f.speech.ready();
        f.speech.partial("hau ar yu");
        f.advance(300);
        f.translations.get(0).accept("how are you");
        f.finished.accept(true);
        f.advance(2000);
        f.speech.error(Issue.UNCLEAR);
        f.advance(1500);
        assertNull(f.spoken);
        assertTrue(s.active());
    }

    @Test public void lateTextWithoutOnsetCannotRestartSpeaker() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        f.advance(300);
        f.speech.ready();
        f.finished.accept(true);
        f.advance(2000);
        f.speech.result("apa kabar", 1f);
        assertNull(f.spoken);
    }

    @Test public void delayedFinalAfterEchoDoesNotSpeak() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        f.advance(300);
        f.speech.ready();
        f.speech.beginning();
        f.finished.accept(true);
        f.advance(3000);
        f.speech.result("apa kabar", 1f);
        assertNull(f.spoken);
        assertEquals(2, s.lines.size());
    }

    @Test public void readsFrozenPreviewWhenProviderNeverFinalizes() {
        s.toggleRead();
        listen();
        f.speech.partial("air");
        f.advance(300);
        f.translations.get(0).accept("water");
        f.speech.error(Issue.UNCLEAR);
        f.advance(799);
        assertNull(f.spoken);
        assertEquals(2, f.opens);
        f.advance(1);
        assertEquals("water", f.spoken);
        assertTrue(s.lines.get(0).unconfirmed);
        assertEquals("", s.copy(Copy.TRANSLATION));
    }

    @Test public void stopDiscardsSettlingSpeech() {
        s.toggleRead();
        listen();
        f.speech.partial("air");
        f.speech.error(Issue.SILENCE);
        f.translations.get(0).accept("water");
        s.stop();
        f.advance(1000);
        assertNull(f.spoken);
    }

    @Test public void marketEchoWithoutArticleLeavesNoCard() {
        s.toggleRead();
        listen();
        f.speech.result("Besok pagi saya mau pergi ke pasar", 1f);
        f.translations.get(0).accept("Tomorrow morning I want to go to the market");
        f.advance(300);
        f.speech.ready();
        f.speech.partial("tomorrow morning");
        f.speech.partial("tomorrow morning i want to go to market");
        assertNull(s.draft());
        f.finished.accept(true);
        f.advance(1500);
        f.speech.error(Issue.UNCLEAR);
        f.advance(1200);
        assertEquals(1, s.lines.size());
        assertEquals(1, f.translations.size());
        assertNull(f.spoken);
    }

    @Test public void additionalUserWordsDuringPlaybackSurvive() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        f.advance(300);
        f.speech.ready();
        f.speech.partial("how are you");
        f.speech.result("how are you artinya apa", 1f);
        assertEquals(2, s.lines.size());
    }

    @Test public void ignoresExactPlaybackEcho() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        f.advance(300);
        f.speech.ready();
        f.speech.result("how are you", 1f);
        assertEquals(1, s.lines.size());
        s.toggleRead();
        assertNull(f.spoken);
        assertTrue(s.active());
    }

    @Test public void stopCancelsReadAndLateCompletion() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        assertNotNull(f.spoken);
        s.stop();
        f.finished.accept(true);
        f.advance(65000);
        assertNull(f.spoken);
        assertEquals(1, f.opens);
    }

    @Test public void unavailableVoiceDoesNotStopListening() {
        s.toggleRead();
        listen();
        f.speech.result("apa kabar", 1f);
        f.finished.accept(false);
        f.advance(400);
        assertTrue(s.voiceError());
        assertFalse(s.aloud());
        assertEquals(2, f.opens);
    }

    @Test public void unavailableOrDeniedNeverOpensMic() {
        for (Issue cause : Arrays.asList(Issue.PERMISSION, Issue.AUDIO, Issue.SERVICE)) {
            f.issue = cause;
            s.start();
            assertEquals(cause, s.issue());
            assertFalse(s.active());
        }
        assertEquals(0, f.opens);
        assertTrue(f.preparations.isEmpty());
    }

    @Test public void modelFailureTimeoutCancelAndLateResponse() {
        f.autoPrepare = false;
        s.start();
        assertEquals(Phase.SETUP, s.phase());
        f.preparations.get(0).accept(false);
        assertEquals(Issue.MODEL, s.issue());
        s.start();
        s.stop();
        s.start();
        f.preparations.get(1).accept(true);
        assertEquals(0, f.opens);
        f.advance(90_000);
        f.preparations.get(2).accept(true);
        assertEquals(Issue.MODEL, s.issue());
        assertEquals(0, f.opens);
    }

    @Test public void revokedDuringSetup() {
        f.autoPrepare = false;
        s.start();
        f.issue = Issue.PERMISSION;
        f.preparations.get(0).accept(true);
        assertEquals(Issue.PERMISSION, s.issue());
        assertEquals(0, f.opens);
    }

    @Test public void revisionsAreCoalescedAndStaleEnglishIsDropped() {
        listen();
        f.speech.partial("saya");
        f.advance(150);
        f.speech.partial("saya   mau");
        f.advance(90);
        assertEquals(Arrays.asList("saya mau"), f.sources);
        f.speech.partial(" saya makan ");
        f.advance(500);
        assertEquals(1, f.sources.size());
        f.translations.get(0).accept("I want");
        assertNull(s.draft().output(Target.ENGLISH).text);
        f.advance(240);
        f.translations.get(1).accept("I eat");
        assertEquals("I eat", s.draft().output(Target.ENGLISH).text);
        f.speech.partial("saya makan");
        f.advance(300);
        assertEquals(2, f.sources.size());
        assertEquals("", s.copy(Copy.BOTH));
        f.speech.partial("saya makan nasi");
        assertNull(s.draft().output(Target.ENGLISH).text);
        f.speech.partial("   ");
        assertEquals("I eat", s.output(s.draft()).held);
        assertTrue(s.lines.isEmpty());
    }

    @Test public void finalIsTranslatedAgainEvenWhenPartialWasIdentical() {
        listen();
        f.speech.partial("Halo");
        f.advance(240);
        f.translations.get(0).accept("Hi");
        s.stop();
        assertEquals(Phase.STOPPING, s.phase());
        assertEquals(1, f.finishes);
        f.speech.result("Halo", -1);
        assertFalse(s.active());
        assertNull(s.draft());
        assertEquals("", s.copy(Copy.TRANSLATION));
        f.translations.get(1).accept("Hello");
        assertEquals("Halo\nHello", s.copy(Copy.BOTH));
        assertFalse(s.lines.get(0).check);
        f.advance(100_000);
        assertEquals(1, f.opens);
    }

    @Test public void slowPreviewCannotOverwriteCorrectedFinalOrNextDraft() {
        listen();
        f.speech.partial("mau");
        f.advance(240);
        f.speech.result("tidak mau", 0.94f);
        f.translations.get(1).accept("I don't want to");
        f.advance(250);
        f.speech.partial("besok");
        f.translations.get(0).accept("want");
        assertEquals("I don't want to", s.copy(Copy.TRANSLATION));
        assertEquals("besok", s.draft().source);
        assertNull(s.draft().output(Target.ENGLISH).text);
    }

    @Test public void droppedPreviewDoesNotBlockLaterRevisions() {
        listen();
        f.speech.partial("pagi");
        f.advance(240);
        f.speech.partial("pagi ini");
        f.advance(3240);
        f.translations.get(1).accept("this morning");
        f.translations.get(0).accept("morning");
        assertEquals("this morning", s.draft().output(Target.ENGLISH).text);
        assertTrue(s.lines.isEmpty());
    }

    @Test public void stopDuringRestartAndWhileStartingNeverReopensTheMic() {
        listen();
        f.speech.result("sudah", -1);
        s.stop();
        f.advance(1000);
        assertEquals(1, f.opens);
        s.start();
        s.stop();
        f.speech.ready();
        f.advance(90_000);
        assertEquals(2, f.opens);
        assertEquals(2, f.releases);
        assertFalse(s.active());
    }

    @Test public void naturalPauseAndReverseTranslationCompletionPreserveOrder() {
        listen();
        Speech old = f.speech;
        old.end();
        assertEquals(Phase.PROCESSING, s.phase());
        old.result("Selamat pagi", 0.95f);
        old.result("duplicate", 0.95f);
        f.advance(249);
        assertEquals(1, f.opens);
        f.advance(1);
        assertEquals(2, f.opens);
        old.error(Issue.NETWORK);
        f.speech.result("Terima kasih", 0.25f);
        f.translations.get(1).accept("Thank you");
        assertNull(s.lines.get(0).output(Target.ENGLISH).text);
        assertEquals("Thank you", s.lines.get(1).output(Target.ENGLISH).text);
        f.translations.get(0).accept("Good morning");
        assertEquals("Good morning\nThank you", s.copy(Copy.TRANSLATION));
        assertEquals("Selamat pagi\nGood morning\n\nTerima kasih\nThank you", s.copy(Copy.BOTH));
        assertTrue(s.lines.get(1).check);
    }

    @Test public void stopTimeoutNeverPromotesDraft() {
        listen();
        f.speech.partial("apa");
        f.advance(240);
        s.stop();
        s.stop();
        f.advance(6000);
        f.speech.result("apa", -1);
        f.translations.get(0).accept("what");
        assertTrue(s.lines.get(0).unconfirmed);
        assertEquals("", s.copy(Copy.TRANSLATION));
        assertNull(s.draft());
        assertEquals(Issue.TIMEOUT, s.issue());
        assertEquals(1, f.finishes);
    }

    @Test public void processingStopDoesNotDoubleStopProvider() {
        listen();
        f.speech.end();
        s.stop();
        assertEquals(0, f.finishes);
        f.speech.result("ya", 0.8f);
        assertEquals("ya", s.copy(Copy.INDONESIAN));
        assertFalse(s.active());
    }

    @Test public void interruptKeepsOnlyFinishedSpeechAndRejectsOldEvents() {
        listen();
        f.speech.result("satu", 0.7f);
        f.advance(250);
        Speech previous = f.speech;
        previous.partial("dua");
        s.interrupt();
        assertNull(s.draft());
        listen();
        previous.result("dua", 1);
        previous.error(Issue.SERVICE);
        f.translations.get(0).accept("one");
        assertEquals("one", s.copy(Copy.TRANSLATION));
        assertEquals(Phase.LISTENING, s.phase());
    }

    @Test public void silenceAndEmptyResultsKeepListening() {
        listen();
        f.speech.error(Issue.SILENCE);
        f.advance(600);
        f.speech.result("", -1);
        f.advance(1200);
        f.speech.partial("noise");
        f.speech.result(null, -1);
        f.advance(1800);
        assertTrue(s.active());
        assertEquals(4, f.opens);
        assertNull(s.draft());
        assertTrue(s.lines.get(0).unconfirmed);
        assertEquals("", s.copy(Copy.INDONESIAN));
    }

    @Test public void busyOnlyRetriesOncePerUtterance() {
        listen();
        f.speech.error(Issue.BUSY);
        f.advance(1000);
        f.speech.error(Issue.BUSY);
        f.advance(10_000);
        assertEquals(2, f.opens);
        assertEquals(Issue.BUSY, s.issue());
        assertFalse(s.active());
    }

    @Test public void fatalErrorsAlwaysReleaseAndNeverAutoRestart() {
        for (Issue reason : Arrays.asList(Issue.AUDIO, Issue.PERMISSION, Issue.SERVICE, Issue.LANGUAGE,
                Issue.NETWORK, Issue.INTERRUPTED, Issue.LIMIT)) {
            listen();
            int count = f.opens;
            f.speech.partial("tes");
            f.speech.error(reason);
            f.advance(120_000);
            assertEquals(reason, s.issue());
            assertEquals(count, f.opens);
            assertEquals(count, f.releases);
            assertNull(s.draft());
        }
    }

    @Test public void longPhraseRequestsFinalAndEmptyProviderTimesOut() {
        s.start();
        f.advance(10_000);
        assertEquals(Issue.TIMEOUT, s.issue());
        listen();
        f.speech.beginning();
        f.advance(45_000);
        assertEquals(1, f.finishes);
        assertEquals(Phase.PROCESSING, s.phase());
        f.advance(6000);
        assertEquals(Phase.GAP, s.phase());
        f.advance(250);
        assertEquals(Phase.STARTING, s.phase());
    }

    @Test public void failedTranslationAndRetryStayInOriginalSlot() {
        listen();
        f.speech.result("satu", -1);
        f.advance(250);
        f.speech.result("dua", -1);
        f.translations.get(1).accept("two");
        s.stop();
        f.advance(15_000);
        Line first = s.lines.get(0);
        assertTrue(first.output(Target.ENGLISH).failed);
        assertEquals("satu\ndua", s.copy(Copy.INDONESIAN));
        assertEquals("dua\ntwo", s.copy(Copy.BOTH));
        s.retry(first);
        f.translations.get(0).accept("old attempt");
        assertNull(first.output(Target.ENGLISH).text);
        f.translations.get(2).accept("one");
        assertEquals("one\ntwo", s.copy(Copy.TRANSLATION));
    }

    @Test public void retryModelFailureRecoverable() {
        listen();
        f.speech.result("satu", -1);
        f.translations.get(0).accept(" ");
        f.autoPrepare = false;
        Line line = s.lines.get(0);
        s.retry(line);
        f.preparations.get(1).accept(false);
        assertEquals(Model.FAILED, s.model());
        s.retryModel();
        f.preparations.get(2).accept(true);
        f.translations.get(1).accept("one");
        assertEquals("one", line.output(Target.ENGLISH).text);
    }

    @Test public void clearingAndClosingInvalidateOutstandingCallbacks() {
        listen();
        f.speech.result("ya", 1);
        s.clear();
        listen();
        f.speech.result("ya", 1);
        f.translations.get(0).accept("obsolete");
        assertEquals("", s.copy(Copy.TRANSLATION));
        s.close();
        f.translations.get(1).accept("yes");
        f.advance(100_000);
        assertTrue(f.closed);
        assertEquals(2, f.opens);
        assertTrue(s.lines.isEmpty());
    }

    @Test public void longPauseThenSpeechAndStopDuringRestart() {
        listen();
        f.speech.result("satu", 1);
        f.translations.get(0).accept("one");
        for (int i = 0; i < 40; i++) {
            f.advance(250);
            f.speech.ready();
            f.advance(15000);
            assertEquals(Phase.GAP, s.phase());
            assertEquals("one", s.copy(Copy.TRANSLATION));
        }
        f.advance(250);
        f.speech.ready();
        f.speech.result("dua", 1);
        f.translations.get(1).accept("two");
        assertEquals("one\ntwo", s.copy(Copy.TRANSLATION));
        f.advance(250);
        f.speech.ready();
        f.speech.error(Issue.SILENCE);
        int opens = f.opens;
        s.stop();
        f.advance(60000);
        assertFalse(s.active());
        assertEquals(opens, f.opens);
        assertEquals(f.opens, f.releases);
    }

    @Test public void longSessionsKeepAllRowsIncludingRepeats() {
        listen();
        for (int i = 0; i < 125; i++) {
            f.speech.result("ya", -1);
            f.advance(250);
        }
        s.start();
        assertTrue(s.active());
        assertEquals(125, s.lines.size());
        assertEquals(126, f.opens);
        s.clear();
        listen();
        assertTrue(s.active());
    }
}
