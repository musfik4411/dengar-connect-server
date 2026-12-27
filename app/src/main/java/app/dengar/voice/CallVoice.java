package app.dengar.voice;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.BiConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** One reusable speech engine per active voice call. The page owns utterance ordering. */
final class CallVoice {
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final BiConsumer<Integer,Boolean> complete;
    private TextToSpeech engine;
    private int generation;
    private boolean ready;
    private int pending;
    private String message;
    private Locale language;
    private float rate=0.97f;
    private String selectedVoice="";
    private boolean initializing;
    private final List<Consumer<Boolean>> waiting = new ArrayList<>();

    CallVoice(Context context, BiConsumer<Integer,Boolean> complete) {
        app = context.getApplicationContext();
        this.complete = complete;
    }

    void say(int id, String code, String text, float speed, String name) {
        if (pending != 0 || id <= 0 || text.isEmpty() || text.length() > TextToSpeech.getMaxSpeechInputLength()
                || !code.matches("hi-IN|en-IN|ur-IN|id-ID") || !Float.isFinite(speed) || speed<0.6f || speed>1.4f
                || name==null || name.length()>300) {
            complete.accept(id,false);
            return;
        }
        pending = id;
        message = text;
        language = Locale.forLanguageTag(code);
        rate=speed;
        selectedVoice=name;
        initialize(ok->{if(pending!=id)return;if(ok)play();else finish(id,false);});
    }

    void voices(String code, Consumer<String> done) {
        if(!code.matches("hi-IN|en-IN|ur-IN")){done.accept("[]");return;}
        initialize(ok->{
            JSONArray result=new JSONArray();
            if(ok)try{
                var voices=engine.getVoices();
                if(voices!=null)for(var voice:voices){
                    if(voice.getLocale()!=null && voice.getLocale().getLanguage().equals(Locale.forLanguageTag(code).getLanguage())){
                        JSONObject item=new JSONObject();
                        item.put("id",voice.getName());
                        item.put("name",voice.getName());
                        item.put("network",voice.isNetworkConnectionRequired());
                        result.put(item);
                    }
                }
            }catch(Exception ignored){}
            done.accept(result.toString());
        });
    }

    private void initialize(Consumer<Boolean> callback) {
        if(ready){callback.accept(true);return;}
        waiting.add(callback);
        if(initializing)return;
        initializing=true;
        int ticket = ++generation;
        try {
            engine = new TextToSpeech(app, status -> main.post(() -> {
                if (ticket != generation) return;
                initializing=false;
                ready=status==TextToSpeech.SUCCESS;
                if(!ready && engine!=null){engine.shutdown();engine=null;}
                var callbacks=new ArrayList<>(waiting);
                waiting.clear();
                for(var call:callbacks)call.accept(ready);
            }));
        } catch (RuntimeException unavailable) {
            initializing=false;
            var callbacks=new ArrayList<>(waiting);
            waiting.clear();
            for(var call:callbacks)call.accept(false);
        }
    }

    private void play() {
        int id = pending;
        try {
            if (engine.setLanguage(language) < 0 || engine.setSpeechRate(rate) == TextToSpeech.ERROR) {
                finish(id,false);
                return;
            }
            if(!selectedVoice.isEmpty()){
                var voices=engine.getVoices();
                boolean found=false;
                if(voices!=null)for(var voice:voices){
                    if(selectedVoice.equals(voice.getName()) && voice.getLocale()!=null &&
                            language.getLanguage().equals(voice.getLocale().getLanguage())){
                        found=engine.setVoice(voice)!=TextToSpeech.ERROR;
                        break;
                    }
                }
                if(!found){finish(id,false);return;}
            }
            engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                private void result(String utterance, boolean ok) {
                    if (String.valueOf(id).equals(utterance)) main.post(() -> finish(id,ok));
                }
                @Override public void onStart(String utterance) {}
                @Override public void onDone(String utterance) { result(utterance,true); }
                @Override public void onError(String utterance) { result(utterance,false); }
                @Override public void onStop(String utterance, boolean interrupted) { result(utterance,false); }
            });
            if (engine.speak(message, TextToSpeech.QUEUE_FLUSH, null, String.valueOf(id)) == TextToSpeech.ERROR)
                finish(id,false);
        } catch (RuntimeException unavailable) { finish(id,false); }
    }
    private void finish(int id,boolean ok) {
        if (id != pending) return;
        pending = 0;
        message = null;
        if (!ok) close();
        complete.accept(id,ok);
    }
    void close() {
        generation++;
        pending = 0;
        message = null;
        ready = false;
        initializing = false;
        waiting.clear();
        if (engine != null) {
            engine.stop();
            engine.shutdown();
            engine = null;
        }
    }
}
