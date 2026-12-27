package app.dengar.voice;

import static app.dengar.voice.Session.Issue;

import android.Manifest;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.function.Consumer;

/** Holds only application context. Play Services Tasks deliver their results on main by default. */
final class PhoneServices implements Session.Services {
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private Session.Speech listener;
    private SoftVoice input;
    boolean callMode;
    volatile CallAudio callAudio;
    private boolean fallback;
    private boolean plainHindi;
    private final java.util.Map<String, Translator> alternate = new java.util.HashMap<>();

    @Override public boolean boost() {
        return android.os.Build.VERSION.SDK_INT >= 33 && !fallback &&
                app.getSharedPreferences("audio", Context.MODE_PRIVATE).getBoolean("soft", true);
    }

    @Override public boolean fallback() { return fallback; }

    @Override public void setBoost(boolean on) {
        fallback = false;
        app.getSharedPreferences("audio", Context.MODE_PRIVATE).edit().putBoolean("soft", on).apply();
    }

    private void useStandard(Session.Speech callback) {
        if (listener != callback || input == null) return;
        fallback = true;
        callback.error(Issue.BUSY);
    }

    private void stopInput() {
        if (callAudio != null && android.os.Build.VERSION.SDK_INT >= 33) {
            callAudio.close();
            callAudio = null;
        }
        if (input != null) {
            input.stop();
            input = null;
        }
    }
    private final EnumMap<Session.Target, Translator> translators = new EnumMap<>(Session.Target.class);

    PhoneServices(Context context) { app = context.getApplicationContext(); }

    @Override public Issue availability() {
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return Issue.PERMISSION;
        if (!app.getPackageManager().hasSystemFeature(PackageManager.FEATURE_MICROPHONE))
            return Issue.AUDIO;
        return SpeechRecognizer.isRecognitionAvailable(app) ? Issue.NONE : Issue.SERVICE;
    }

    @Override public long now() { return android.os.SystemClock.elapsedRealtime(); }

    @Override public void prepare(Session.Target target, Consumer<Boolean> callback) {
        try {
            if (!translators.containsKey(target)) {
                TranslatorOptions options = new TranslatorOptions.Builder()
                        .setSourceLanguage(target == Session.Target.INDONESIAN ? TranslateLanguage.HINDI : TranslateLanguage.INDONESIAN)
                        .setTargetLanguage(target.tag)
                        .build();
                translators.put(target, Translation.getClient(options));
            }
            // First-use notice explains that a model download can use mobile data.
            translators.get(target).downloadModelIfNeeded(new DownloadConditions.Builder().build())
                    .addOnCompleteListener(task -> callback.accept(task.isSuccessful()));
        } catch (RuntimeException unavailable) {
            callback.accept(false);
        }
    }

    @Override public void translate(Session.Target target, String source, Consumer<String> callback) {
        LocalWords.Phrase phrase=LocalWords.shared.new Phrase(source);
        String direct=phrase.direct(target);
        if(direct!=null){main.post(()->callback.accept(direct));return;}
        String language=target==Session.Target.INDONESIAN?SmartHindi.language(source):"id";
        if(phrase.words.isEmpty()){runTranslation(target,source,language,callback);return;}
        runTranslation(target,phrase.masked,language,text->{
            String restored=phrase.restore(text);
            if(restored!=null)callback.accept(restored);
            else runTranslation(target,source,language,callback);
        });
    }

    private void runTranslation(Session.Target target,String source,String language,Consumer<String> callback){
        try {
            if (target == Session.Target.INDONESIAN) {
                if (!language.equals("hi")) {
                    Translator client = alternate.computeIfAbsent(language, key ->
                            Translation.getClient(new TranslatorOptions.Builder()
                                    .setSourceLanguage(key).setTargetLanguage("id").build()));
                    client.downloadModelIfNeeded(new DownloadConditions.Builder().build())
                            .onSuccessTask(ignored -> client.translate(source))
                            .addOnCompleteListener(task -> callback.accept(task.isSuccessful() ? task.getResult() : null));
                    return;
                }
                translators.get(target).translate(SmartHindi.normalize(source))
                        .addOnCompleteListener(task -> callback.accept(task.isSuccessful() ? task.getResult() : null));
                return;
            }
            translators.get(target).translate(source).addOnCompleteListener(task ->
                    callback.accept(task.isSuccessful() ? task.getResult() : null));
        } catch (RuntimeException unavailable) {
            callback.accept(null);
        }
    }

    static Intent request(Session.Target target) {
        return request(target, false);
    }

    private static Intent request(Session.Target target, boolean plain) {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, target.voice())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        if (android.os.Build.VERSION.SDK_INT >= 34 && !plain && target == Session.Target.INDONESIAN) {
            ArrayList<String> languages = new ArrayList<>(java.util.Arrays.asList("hi-IN", "en-IN", "ur-IN"));
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                    .putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,
                            RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                    .putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, languages)
                    .putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, languages);
        }
        if (!plain && android.os.Build.VERSION.SDK_INT >= 33 && LocalWords.shared!=null)
            intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,
                    target==Session.Target.INDONESIAN?LocalWords.shared.hindi:LocalWords.shared.indonesian);
        return intent;
    }

    @Override public void listen(Session.Target target, Session.Speech callback) {
        try {
            listener = callback;
            recognizer = SpeechRecognizer.createSpeechRecognizer(app);
            Intent intent = request(target, plainHindi);
            if (callMode && android.os.Build.VERSION.SDK_INT >= 33) {
                try { callAudio = new CallAudio(intent); }
                catch (java.io.IOException error) { callback.error(Issue.AUDIO); return; }
            } else if (android.os.Build.VERSION.SDK_INT >= 33 && boost()) {
                try {
                    input = new SoftVoice(intent, readEnabled, () -> main.post(() -> useStandard(callback)));
                    input.playing = engine != null;
                } catch (SecurityException denied) {
                    throw denied;
                } catch (java.io.IOException | RuntimeException unsupported) {
                    fallback = true;
                    intent = request(target, plainHindi);
                }
            }
            recognizer.setRecognitionListener(new Bridge(callback) {
                @Override public void onEndOfSpeech() {
                    if (listener == callback) stopInput();
                    super.onEndOfSpeech();
                }
                @Override public void onError(int code) {
                    if (listener == callback && !plainHindi && target == Session.Target.INDONESIAN &&
                            android.os.Build.VERSION.SDK_INT >= 34 && (code == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                            code == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || code == SpeechRecognizer.ERROR_CLIENT)) {
                        plainHindi = true;
                        callback.error(Issue.BUSY);
                    } else if (listener == callback && input != null && (code == SpeechRecognizer.ERROR_AUDIO ||
                            code == SpeechRecognizer.ERROR_CLIENT || code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)) {
                        useStandard(callback);
                    } else super.onError(code);
                }
            });
            recognizer.startListening(intent);
        } catch (SecurityException denied) {
            callback.error(Issue.PERMISSION);
        } catch (RuntimeException unavailable) {
            callback.error(Issue.SERVICE);
        }
    }

    private boolean readEnabled;
    @Override public void readMode(boolean on) {
        readEnabled = on;
        if (input != null) input.echoControl(on);
    }
    private TextToSpeech engine;
    private int playback;

    @Override public void silence() {
        playback++;
        if (input != null) input.playing = false;
        if (engine != null) {
            engine.stop();
            engine.shutdown();
            engine = null;
        }
    }

    @Override public void read(Session.Target language, String text, Consumer<Boolean> done) {
        int token = ++playback;
        try {
            engine = new TextToSpeech(app, status -> main.post(() -> {
                if (token != playback) return;
                try {
                    if (status != TextToSpeech.SUCCESS ||
                            engine.setLanguage(java.util.Locale.forLanguageTag(language.tag)) < 0 ||
                            engine.setSpeechRate(0.87f) == TextToSpeech.ERROR) {
                        done.accept(false);
                        return;
                    }
                    engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        public void onStart(String id) {}
                        public void onDone(String id) { main.post(() -> done.accept(true)); }
                        public void onError(String id) { main.post(() -> done.accept(false)); }
                        public void onStop(String id, boolean interrupted) { main.post(() -> done.accept(false)); }
                    });
                    if (input != null) input.playing = true;
                    Bundle params = new Bundle();
                    params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0.45f);
                    if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "translation") == TextToSpeech.ERROR)
                        done.accept(false);
                } catch (RuntimeException error) { done.accept(false); }
            }));
        } catch (RuntimeException error) { done.accept(false); }
    }

    @Override public void finishListening() {
        try {
            stopInput();
            recognizer.stopListening();
        } catch (SecurityException denied) {
            listener.error(Issue.PERMISSION);
        } catch (RuntimeException unavailable) {
            listener.error(Issue.SERVICE);
        }
    }

    @Override public void releaseRecognizer() {
        stopInput();
        SpeechRecognizer old = recognizer;
        recognizer = null;
        listener = null;
        if (old == null) return;
        try {
            old.cancel();
        } catch (RuntimeException ignored) {
            // A disconnected service can no longer process cancel; still unbind.
        }
        try {
            old.destroy();
        } catch (RuntimeException ignored) {
            // Already disconnected. The session has invalidated this listener.
        }
    }

    @Override public void later(int delayMs, Runnable task) { main.postDelayed(task, delayMs); }

    @Override public void close() {
        silence();
        main.removeCallbacksAndMessages(null);
        for (Translator translator : translators.values()) translator.close();
        translators.clear();
        for (Translator client : alternate.values()) client.close();
        alternate.clear();
    }

    static class Bridge implements RecognitionListener {
        private final Session.Speech events;
        Bridge(Session.Speech events) { this.events = events; }

        @Override public void onReadyForSpeech(Bundle params) { events.ready(); }
        @Override public void onBeginningOfSpeech() { events.beginning(); }
        @Override public void onEndOfSpeech() { events.end(); }
        @Override public void onPartialResults(Bundle partial) { events.partial(best(partial)); }

        @Override public void onResults(Bundle result) {
            float[] scores = result == null ? null :
                    result.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);
            events.result(best(result), scores == null || scores.length == 0 ? -1 : scores[0]);
        }

        private static String best(Bundle data) {
            ArrayList<String> texts = data == null ? null :
                    data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            return texts == null || texts.isEmpty() ? null : texts.get(0);
        }

        @Override public void onError(int code) {
            events.error(switch (code) {
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Issue.SILENCE;
                case SpeechRecognizer.ERROR_NO_MATCH -> Issue.UNCLEAR;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Issue.PERMISSION;
                case SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> Issue.NETWORK;
                case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Issue.LANGUAGE;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> Issue.BUSY;
                case SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> Issue.LIMIT;
                case SpeechRecognizer.ERROR_AUDIO -> Issue.AUDIO;
                case SpeechRecognizer.ERROR_CLIENT -> Issue.INTERRUPTED;
                case SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
                        SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT,
                        SpeechRecognizer.ERROR_CANNOT_LISTEN_TO_DOWNLOAD_EVENTS -> Issue.SERVICE;
                default -> Issue.SERVICE;
            });
        }

        @Override public void onRmsChanged(float rms) {}
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEvent(int eventType, Bundle params) {}
    }
}
