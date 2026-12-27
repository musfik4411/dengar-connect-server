package app.dengar.voice;

import static android.Manifest.permission.RECORD_AUDIO;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w390dp-h820dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreenTest {
    public static class TestActivity extends MainActivity {
        final FakeServices phone = new FakeServices();
        @Override Session.Services createServices() { return phone; }
        @Override void beginSession() {
            super.beginSession();
            android.content.Intent intent = shadowOf(getApplication()).getNextStartedService();
            assertNotNull(intent);
            Robolectric.buildService(MicService.class, intent).create().startCommand(0, 1);
        }
    }

    private ActivityController<TestActivity> controller;
    private TestActivity activity;
    private FakeServices phone;

    @Before public void setup() {
        controller = Robolectric.buildActivity(TestActivity.class).setup();
        activity = controller.get();
        phone = activity.phone;
        shadowOf(activity.getApplication()).denyPermissions(RECORD_AUDIO);
        shadowOf(activity.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
    }

    @After public void teardown() { controller.pause().stop().destroy(); }

    private View view(int id) { return activity.findViewById(id); }
    private TextView text(int id) { return activity.findViewById(id); }
    private void click(int id) { assertTrue(view(id).performClick()); }
    private AlertDialog dialog() { return ShadowAlertDialog.getLatestAlertDialog(); }
    private void accept() {
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(android.os.Looper.getMainLooper()).idle();
    }
    private void start() {
        shadowOf(activity.getApplication()).grantPermissions(RECORD_AUDIO);
        click(R.id.toggle);
        accept();
        phone.speech.ready();
    }

    private void screenshot(String name) throws IOException {
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300));
        View root = view(R.id.root);
        int w = activity.getResources().getDisplayMetrics().widthPixels;
        int h = activity.getResources().getDisplayMetrics().heightPixels;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
        assertTrue(view(R.id.toggle).getHeight() > 0);
        assertTrue(view(R.id.footer).getBottom() <= h);
        assertTrue(view(R.id.scroll).getHeight() > 0);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(activity.getColor(R.color.paper));
        root.draw(canvas);
        File dir = new File(System.getProperty("dengar.screens"));
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream stream = new FileOutputStream(new File(dir, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        bitmap.recycle();
    }

    private void touch(int action, float x, float y) {
        long t = android.os.SystemClock.uptimeMillis();
        var event = android.view.MotionEvent.obtain(t, t, action, x, y, 0);
        activity.dispatchTouchEvent(event);
        event.recycle();
    }

    @Test public void swipeCommitsOnlyOnReleaseAndCanBeCancelledOrReversed() throws IOException {
        screenshot("ready-swipe");
        touch(0, 570, 500);
        touch(2, 100, 500);
        assertTrue(view(R.id.tab_en).isSelected());
        touch(3, 100, 500);
        assertTrue(view(R.id.tab_en).isSelected());
        touch(0, 570, 500);
        touch(2, 100, 500);
        touch(1, 560, 500);
        assertTrue(view(R.id.tab_en).isSelected());
        touch(0, 570, 500);
        touch(2, 570, 600);
        touch(2, 100, 600);
        touch(1, 100, 600);
        assertTrue(view(R.id.tab_en).isSelected());
        touch(0, 570, 500);
        touch(2, 100, 500);
        touch(1, 100, 500);
        assertTrue(view(R.id.tab_hi).isSelected());
        click(R.id.input_hi);
        touch(0, 570, 500);
        touch(2, 100, 500);
        touch(1, 100, 500);
        assertEquals(VISIBLE, view(R.id.output_id).getVisibility());
        assertEquals(0, phone.opens);
    }

    @Test public void compactHistorySizeAndJumpPreserveListeningAndExpandedText() throws IOException {
        start();
        for (int i=0; i<9; i++) {
            phone.speech.result("ini kalimat nomor " + i, 1);
            phone.translations.get(i).accept("Sentence " + (i+1));
            phone.advance(300);
            phone.speech.ready();
        }
        screenshot("compact-history");
        float density = activity.getResources().getDisplayMetrics().density;
        assertTrue(view(R.id.card).getHeight() < 100 * density);
        var scroll = (android.widget.ScrollView)view(R.id.scroll);
        scroll.scrollTo(0, 10000);
        scroll.scrollTo(0, 0);
        assertEquals(VISIBLE, view(R.id.latest).getVisibility());
        click(R.id.fold);
        float original = text(R.id.translation).getTextSize();
        int opens = phone.opens;
        click(R.id.size);
        shadowOf(dialog()).clickOnItem(2);
        assertTrue(text(R.id.translation).getTextSize() > original);
        assertEquals(2, activity.getPreferences(0).getInt("readingSize",-1));
        assertEquals(VISIBLE, view(R.id.source).getVisibility());
        assertEquals("Sentence 1", text(R.id.translation).getText().toString());
        click(R.id.latest);
        assertEquals(GONE, view(R.id.latest).getVisibility());
        assertEquals(opens, phone.opens);
    }

    @Test public void silenceKeepsLastReadableTranslationWithoutConfirmingIt() {
        start();
        phone.speech.partial("saya ingin air");
        phone.advance(250);
        phone.translations.get(0).accept("I want water");
        phone.speech.error(Session.Issue.SILENCE);
        phone.advance(600);
        phone.speech.error(Session.Issue.SILENCE);
        phone.advance(1200);
        phone.speech.error(Session.Issue.SILENCE);
        assertEquals("I want water", text(R.id.translation).getText().toString());
        assertTrue(text(R.id.label).getText().toString().contains("Unconfirmed"));
        assertEquals(GONE, view(R.id.copy).getVisibility());
        assertEquals(GONE, view(R.id.copy_line).getVisibility());
        assertTrue(view(R.id.root).getKeepScreenOn());
        assertEquals(GONE, view(R.id.clear).getVisibility());
        click(R.id.toggle);
        assertFalse(view(R.id.root).getKeepScreenOn());
        assertEquals(VISIBLE, view(R.id.clear).getVisibility());
    }

    @Test public void firstUseDenialAndGrant() throws IOException {
        screenshot("ready");
        assertEquals(0, phone.opens);
        click(R.id.toggle);
        assertTrue(dialog().isShowing());
        accept();
        var request = shadowOf(activity).getLastRequestedPermission();
        assertArrayEquals(new String[]{RECORD_AUDIO}, request.requestedPermissions);
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, new int[]{-1});
        assertEquals(VISIBLE, view(R.id.settings).getVisibility());
        assertEquals(0, phone.opens);
        screenshot("denied");
        click(R.id.toggle);
        controller.pause();
        shadowOf(activity.getApplication()).grantPermissions(RECORD_AUDIO);
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, new int[]{0});
        assertEquals(0, phone.opens);
        controller.resume();
        assertEquals(1, phone.opens);
        assertEquals(GONE, view(R.id.settings).getVisibility());
    }

    @Test public void tabsAndSwipeWorkWhileListeningAndAfterStop() throws IOException {
        start();
        phone.speech.result("Saya ingin minum air.", 1);
        phone.translations.get(0).accept("I want to drink water.");
        phone.advance(250);
        phone.speech.ready();
        click(R.id.tab_hi);
        assertTrue(view(R.id.tab_hi).isSelected());
        assertEquals("Saya ingin minum air.", text(R.id.source).getText().toString());
        phone.translations.get(1).accept("मैं पानी पीना चाहता हूँ।");
        assertEquals("मैं पानी पीना चाहता हूँ।", text(R.id.translation).getText().toString());
        screenshot("hindi");
        long t = android.os.SystemClock.uptimeMillis();
        for (int action : new int[] {0, 2, 1}) {
            var event = android.view.MotionEvent.obtain(t, t + 50, action, action == 0 ? 570 : 90, 460, 0);
            activity.dispatchTouchEvent(event);
            event.recycle();
        }
        assertTrue(view(R.id.tab_ur).isSelected());
        phone.translations.get(2).accept("میں پانی پینا چاہتا ہوں۔");
        assertEquals(View.TEXT_DIRECTION_RTL, view(R.id.translation).getTextDirection());
        assertEquals(2, phone.opens);
        assertEquals(1, phone.releases);
        screenshot("urdu");
        assertTrue(text(R.id.translation).getLayout().getLineLeft(0) > 0);
        click(R.id.copy_line);
        ClipboardManager cb = activity.getSystemService(ClipboardManager.class);
        assertEquals("میں پانی پینا چاہتا ہوں۔", cb.getPrimaryClip().getItemAt(0).getText().toString());
        click(R.id.card);
        assertEquals(VISIBLE, view(R.id.timings).getVisibility());
        click(R.id.toggle);
        phone.speech.error(Session.Issue.SILENCE);
        click(R.id.tab_en);
        assertEquals("I want to drink water.", text(R.id.translation).getText().toString());
        assertEquals(View.TEXT_DIRECTION_LTR, view(R.id.translation).getTextDirection());
        assertEquals(GONE, view(R.id.timings).getVisibility());
        assertEquals(2, phone.opens);
    }

    @Test @org.robolectric.annotation.Config(sdk = 36)
    public void smartHindiOnly() {
        String key = RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH;
        assertFalse(PhoneServices.request(Session.Target.ENGLISH).hasExtra(key));
        assertTrue(PhoneServices.request(Session.Target.INDONESIAN).hasExtra(key));
        assertEquals("en", SmartHindi.language("Please call me"));
        assertEquals("ur", SmartHindi.language("آپ کیسے ہیں"));
        assertEquals("बैठक का समय", SmartHindi.normalize("meeting का وقت"));
        assertEquals("office time", SmartHindi.normalize("office time"));
    }

    @Test public void hindiTranslationShowsMintHinglishWithSourceFolded() {
        start();
        click(R.id.tab_hi);
        phone.speech.result("apa kabar", 1f);
        assertEquals(GONE, view(R.id.source).getVisibility());
        assertEquals(VISIBLE, view(R.id.translated_hinglish).getVisibility());
        assertEquals("Hinglish · aap kaise hain?", text(R.id.translated_hinglish).getText().toString());
        assertEquals(text(R.id.hinglish).getCurrentTextColor(), text(R.id.translated_hinglish).getCurrentTextColor());
        click(R.id.fold);
        assertEquals(VISIBLE, view(R.id.translated_hinglish).getVisibility());
        click(R.id.tab_en);
        assertEquals(GONE, view(R.id.translated_hinglish).getVisibility());
        click(R.id.tab_hi);
        assertEquals(VISIBLE, view(R.id.translated_hinglish).getVisibility());
    }

    @Test public void hindiInputLocksOutputAndRestoresHistory() {
        start();
        var old = phone.speech;
        click(R.id.input_hi);
        assertEquals(GONE, view(R.id.tab_en).getVisibility());
        assertEquals(VISIBLE, view(R.id.output_id).getVisibility());
        assertEquals("hi-IN", PhoneServices.request(Session.Target.INDONESIAN)
                .getStringExtra(RecognizerIntent.EXTRA_LANGUAGE));
        old.result("lama", 1f);
        phone.speech.ready();
        phone.speech.result("धन्यवाद", 1f);
        assertEquals(GONE, view(R.id.hinglish).getVisibility());
        click(R.id.fold);
        assertEquals(VISIBLE, view(R.id.hinglish).getVisibility());
        assertEquals("Hinglish · dhanyavaad", text(R.id.hinglish).getText().toString());
        assertEquals("धन्यवाद", text(R.id.source).getText().toString());
        click(R.id.fold);
        assertEquals(GONE, view(R.id.hinglish).getVisibility());
        phone.translations.get(0).accept("Terima kasih");
        assertEquals("Terima kasih", text(R.id.translation).getText().toString());
        click(R.id.input_id);
        assertEquals(VISIBLE, view(R.id.tab_en).getVisibility());
        click(R.id.input_hi);
        assertEquals("Terima kasih", text(R.id.translation).getText().toString());
    }

    @Test public void speechBundlesDraftStopCopyClear() throws IOException {
        start();
        var intent = PhoneServices.request(Session.Target.ENGLISH);
        assertEquals("id-ID", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE));
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false));
        screenshot("listening");
        PhoneServices.Bridge bridge = new PhoneServices.Bridge(phone.speech);
        Bundle data = new Bundle();
        data.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,
                new ArrayList<>(List.of("Selamat pagi.", "ignored")));
        bridge.onResults(data);
        phone.translations.get(0).accept("Good morning.");
        phone.advance(250);
        phone.speech.ready();
        phone.speech.partial("Kereta berikutnya berangkat");
        phone.advance(250);
        phone.translations.get(1).accept("The next train leaves");
        assertEquals(3, ((LinearLayout) view(R.id.results)).getChildCount());
        assertEquals(GONE, view(R.id.copy).getVisibility());
        screenshot("draft");
        click(R.id.toggle);
        assertEquals(1, phone.finishes);
        assertFalse(view(R.id.toggle).isEnabled());
        phone.speech.result("Kereta berikutnya berangkat jam berapa?", 0.9f);
        phone.translations.get(2).accept("What time does the next train leave?");
        assertEquals(VISIBLE, view(R.id.copy).getVisibility());
        screenshot("final");
        click(R.id.copy);
        shadowOf(dialog()).clickOnItem(0);
        ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
        assertEquals("Good morning.\nWhat time does the next train leave?",
                clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        click(R.id.clear);
        accept();
        assertEquals(VISIBLE, view(R.id.empty).getVisibility());
        assertEquals(GONE, view(R.id.copy).getVisibility());
    }

    @Test public void translationErrorCanRetry() throws IOException {
        start();
        phone.speech.result("Tolong.", 0.27f);
        phone.translations.get(0).accept(null);
        click(R.id.toggle);
        assertTrue(text(R.id.label).getText().toString().contains("Check"));
        assertEquals(VISIBLE, view(R.id.retry).getVisibility());
        screenshot("retry");
        click(R.id.retry);
        phone.translations.get(1).accept("Help.");
        assertEquals("Help.", text(R.id.translation).getText().toString());
        assertEquals(GONE, view(R.id.retry).getVisibility());
    }

    @Test public void backgroundTranslatesAndNotificationStopCancelsRestart() {
        start();
        DengarApp app = (DengarApp) activity.getApplication();
        MicService service = app.owner;
        assertNotNull(service);
        controller.pause().stop();
        assertEquals(0, phone.releases);
        phone.speech.result("terima kasih", 1);
        phone.translations.get(0).accept("Thank you");
        phone.advance(250);
        phone.speech.ready();
        assertEquals(2, phone.opens);
        phone.speech.error(Session.Issue.SILENCE);
        service.onStartCommand(new android.content.Intent(MicService.STOP), 0, 2);
        assertNull(app.owner);
        phone.advance(60000);
        assertEquals(2, phone.opens);
        controller.restart().start().resume();
        assertEquals("Thank you", text(R.id.translation).getText().toString());
        assertEquals(VISIBLE, view(R.id.copy).getVisibility());
    }

    @Test public void serviceSurvivesActivityDestroyAndReopen() {
        start();
        DengarApp app = (DengarApp) activity.getApplication();
        controller.pause().stop().destroy();
        phone.speech.result("air", 1);
        phone.translations.get(0).accept("water");
        controller = Robolectric.buildActivity(TestActivity.class).setup();
        activity = controller.get();
        assertEquals("water", text(R.id.translation).getText().toString());
        click(R.id.toggle);
        assertNull(app.owner);
    }

    @Test public void previewStaysReadableAndOriginalStaysFolded() throws IOException {
        start();
        phone.speech.partial("saya ingin");
        phone.advance(250);
        phone.translations.get(0).accept("I want");
        assertEquals(GONE, view(R.id.source).getVisibility());
        View card = view(R.id.card);
        phone.speech.partial("saya ingin makan");
        assertEquals("I want", text(R.id.translation).getText().toString());
        click(R.id.fold);
        assertEquals(VISIBLE, view(R.id.source).getVisibility());
        assertEquals("saya ingin makan", text(R.id.source).getText().toString());
        phone.speech.result("Saya ingin makan.", 1);
        assertSame(card, view(R.id.card));
        assertEquals("I want", text(R.id.translation).getText().toString());
        assertTrue(text(R.id.label).getText().toString().contains("Draft"));
        assertEquals(GONE, view(R.id.copy_line).getVisibility());
        phone.translations.get(1).accept("I want to eat.");
        assertEquals(VISIBLE, view(R.id.source).getVisibility());
        screenshot("expanded");
        click(R.id.fold);
        assertEquals(GONE, view(R.id.source).getVisibility());
        assertEquals("I want to eat.", text(R.id.translation).getText().toString());
        screenshot("folded");
    }

    @Test public void gainRaisesQuietSamplesAndLimitsFullScale() {
        assertEquals(0, SoftVoice.amplify((short) 0));
        assertTrue(SoftVoice.amplify((short) 100) > 290);
        int previous = -32768;
        for (int i = -32768; i <= 32767; i++) {
            int amplified = SoftVoice.amplify((short) i);
            assertTrue(amplified >= previous);
            assertTrue(Math.abs(amplified) >= Math.abs(i));
            previous = amplified;
        }
    }

    @Test public void recreationRetainsConfirmedLinesAndRecorder() {
        start();
        phone.speech.result("Terima kasih.", -1);
        phone.advance(250);
        phone.speech.partial("Sampai");
        controller.recreate();
        activity = controller.get();
        phone.translations.get(0).accept("Thank you.");
        assertEquals("Thank you.", text(R.id.translation).getText().toString());
        assertEquals(3, ((LinearLayout) view(R.id.results)).getChildCount());
        assertEquals(1, phone.releases);
        assertEquals(GONE, view(R.id.copy).getVisibility());
        assertEquals(activity.getString(R.string.listening), text(R.id.status).getText());
    }

    @Test public void failedModelSetupNeverListensAndCanBeRetried() {
        phone.autoPrepare = false;
        shadowOf(activity.getApplication()).grantPermissions(RECORD_AUDIO);
        click(R.id.toggle);
        accept();
        assertEquals(activity.getString(R.string.setup), text(R.id.title).getText());
        phone.preparations.get(0).accept(false);
        assertEquals(activity.getString(R.string.problem_model), text(R.id.hint).getText());
        assertEquals(0, phone.opens);
        click(R.id.toggle);
        phone.preparations.get(1).accept(true);
        assertEquals(1, phone.opens);
    }

    @Test @Config(qualifiers = "w320dp-h568dp-mdpi")
    public void networkErrorSmallScreen() throws IOException {
        start();
        new PhoneServices.Bridge(phone.speech).onError(SpeechRecognizer.ERROR_NETWORK_TIMEOUT);
        assertEquals(activity.getString(R.string.problem_network), text(R.id.hint).getText());
        screenshot("network");
    }

    @Test @Config(qualifiers = "w740dp-h320dp-land-mdpi")
    public void shortWindow() throws IOException {
        start();
        phone.speech.result("Saya sudah makan.", -1);
        phone.translations.get(0).accept("I have eaten.");
        click(R.id.toggle);
        screenshot("landscape");
    }
}
