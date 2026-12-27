package app.dengar.voice;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class CallActivity extends Activity {
    private static final String ORIGIN = "https://appassets.androidplatform.net";
    private WebView web;
    private LinearLayout bar;
    private CallVoice voice;
    private boolean expanded;

    private void expand(boolean on){
        if (web==null) return;
        expanded=on;
        bar.setVisibility(on?View.GONE:View.VISIBLE);
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController control=getWindow().getInsetsController();
            if(control!=null){
                control.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if(on)control.hide(WindowInsets.Type.systemBars());
                else control.show(WindowInsets.Type.systemBars());
            }
        } else getWindow().getDecorView().setSystemUiVisibility(on?
            View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY:0);
    }

    @Override public void onBackPressed(){
        if(expanded && web!=null){web.evaluateJavascript("dismissWide()",null);}
        else super.onBackPressed();
    }
    private String config;
    private PermissionRequest pending;
    private final Lane incoming=new Lane(false), outgoing=new Lane(true);
    private boolean loaded;
    private int generation;

    static boolean valid(String value) {
        return value.matches("https://[a-z0-9-]+\\.(trycloudflare\\.com|onrender\\.com)#[0-9a-f]{48}");
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(246,249,255));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v,i)->{
                var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return i;
            });
        }
        Button settings = new Button(this, null, android.R.attr.borderlessButtonStyle);
        settings.setText("Server settings");
        settings.setTextColor(Color.WHITE);
        settings.setOnClickListener(v->configure());
        bar=new LinearLayout(this);
        bar.setBackgroundColor(Color.rgb(49,111,219));
        Button back=new Button(this,null,android.R.attr.borderlessButtonStyle);
        back.setText("‹ Dengar");
        back.setTextColor(Color.WHITE);
        back.setOnClickListener(v->finish());
        bar.addView(back,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(settings);
        root.addView(bar);
        voice=new CallVoice(this,(id,ok)->{
            if(web!=null)web.evaluateJavascript("voiceDone("+id+","+ok+")",null);
        });
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(246,249,255));
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        config=getSharedPreferences("connect",0).getString("endpoint","");
        if (valid(config)) open(); else configure();
    }

    private void configure() {
        EditText input=new EditText(this);
        input.setSingleLine();
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Paste private server setup link");
        new AlertDialog.Builder(this).setTitle("Pair with your server")
            .setMessage("Use the setup link from your Dengar Connect server. Keep it private. Changing it ends this call.")
            .setView(input).setPositiveButton("Pair",(d,w)->{
                String value=input.getText().toString().trim();
                if (!valid(value)) { configure(); return; }
                getSharedPreferences("connect",0).edit().putString("endpoint",value).apply();
                recreate();
            }).setNegativeButton("Cancel",(d,w)->{if (!loaded) finish();})
            .setOnCancelListener(d->{if (!loaded) finish();}).show();
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private void open() {
        loaded=true;
        var settings=web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.addJavascriptInterface(new Host(),"DengarCall");
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest req){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView w, WebResourceRequest req){
                if(req.getUrl().toString().equals(config.split("#")[0]+"/signal")) return null;
                return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageFinished(WebView w,String url){
                if (web!=null) w.evaluateJavascript("setup("+JSONObject.quote(config)+")",null);
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onPermissionRequest(PermissionRequest req){
                if (!req.getOrigin().toString().replaceAll("/$","").equals(ORIGIN) || pending!=null) {req.deny();return;}
                for(String r:req.getResources()) if(!r.equals(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
                        && !r.equals(PermissionRequest.RESOURCE_VIDEO_CAPTURE)){req.deny();return;}
                pending=req;
                if(allowed())grant();else requestPermissions(new String[]{Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO},10);
            }
            @Override public void onPermissionRequestCanceled(PermissionRequest req){if(req==pending)pending=null;}
        });
        try (InputStream file=getAssets().open("connect.html")) {
            BufferedReader reader=new BufferedReader(new InputStreamReader(file,StandardCharsets.UTF_8));
            StringBuilder page=new StringBuilder();
            for(String line;(line=reader.readLine())!=null;) page.append(line).append('\n');
            web.loadDataWithBaseURL(ORIGIN+"/",page.toString().replace("/*LOCAL*/''",JSONObject.quote(LocalWords.shared.data)),"text/html","UTF-8",null);
        } catch(IOException missing){finish();}
    }
    private boolean allowed(){
        return checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
    }
    private void grant(){
        if(pending==null)return;
        if(allowed())pending.grant(pending.getResources());else pending.deny();
        pending=null;
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==10)grant();
    }

    private final class Host {
        @JavascriptInterface public String contact(){
            return getSharedPreferences("connect",0).getString("contact:"+config.split("#")[0],"");
        }
        @JavascriptInterface public boolean saveContact(String value){
            if(value==null || (!value.isEmpty()&&!value.matches("[a-f0-9]{48}:.{1,32}")))return false;
            return getSharedPreferences("connect",0).edit().putString("contact:"+config.split("#")[0],value).commit();
        }
        @JavascriptInterface public void home(){runOnUiThread(()->recreate());}
        @JavascriptInterface public void expand(boolean on){runOnUiThread(()->CallActivity.this.expand(on));}
        @JavascriptInterface public void say(int id,String code,String text,float speed,String name){
            runOnUiThread(()->{if(web!=null)voice.say(id,code,text,speed,name);});
        }
        @JavascriptInterface public void voices(String code){
            runOnUiThread(()->{if(web!=null)voice.voices(code,json->{
                if(web!=null)web.evaluateJavascript("receiveVoices("+JSONObject.quote(code)+","+json+")",null);
            });});
        }
        @JavascriptInterface public void hush(){runOnUiThread(()->voice.close());}
        @JavascriptInterface public void share(String url){
            if(!url.startsWith(config.split("#")[0]+"/#")||!url.matches(".+#(pair\\.)?[a-f0-9]{48}\\.[a-f0-9]{48}"))return;
            runOnUiThread(()->startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT,url),"Share private invitation")));
        }
        @JavascriptInterface public void mode(boolean send,String name){
            runOnUiThread(()->(send?outgoing:incoming).start(name));
        }
        @JavascriptInterface public void pcm(boolean send,String encoded){
            PhoneServices p=(send?outgoing:incoming).phone;
            if(p!=null&&Build.VERSION.SDK_INT>=33){
                CallAudio a=p.callAudio;
                if(a!=null)a.frame(encoded);
            }
        }
    }
    private final class Lane {
        final boolean send;
        volatile PhoneServices phone;
        Session session;
        int cursor,epoch,pendingEnglish;
        Lane(boolean send){this.send=send;}
        void start(String name){
            stop();
            if(web==null||name.equals("OFF"))return;
            if(Build.VERSION.SDK_INT<33){display("Android 13+ required","","","");return;}
            Session.Target target=Session.Target.valueOf(name);
            if(send!=(target==Session.Target.INDONESIAN))return;
            phone=new PhoneServices(CallActivity.this);
            phone.callMode=true;
            session=new Session(phone);
            session.singleUtterance=true;
            if(send)session.switchVoice();else session.select(target);
            session.observe(this::render);
            session.start();
        }
        void render(){
            Session s=session;
            if(s==null)return;
            String state=s.active()?(s.phase()==Session.Phase.SETUP?"Preparing…":"Live"):
                    s.issue()==Session.Issue.NONE?"Ready":
                    (s.issue()==Session.Issue.UNCLEAR||s.issue()==Session.Issue.SILENCE)&&!s.lines.isEmpty()
                            ?"Check wording":"Caption error · "+s.issue().name()+" · Retry";
            boolean pending=false;
            for(Session.Line line:s.lines){
                Session.Output output=s.output(line);
                if(output.text==null&&!output.failed){pending=true;break;}
            }
            while(cursor<s.lines.size()){
                Session.Line line=s.lines.get(cursor);
                Session.Output out=s.output(line);
                if(out.text==null&&!out.failed)break;
                cursor++;
                boolean uncertain=line.unconfirmed||line.check||out.failed;
                String words=out.failed?"[Translation unavailable]":out.text;
                String id=(uncertain?"?":"")+epoch+"-"+cursor;
                String roman=send?Hinglish.render(line.source):
                        s.target()==Session.Target.HINDI&&!out.failed?Hinglish.render(words):"";
                display(state,words,roman,id);
                if(send&&!out.failed)english(id,words);
                if(!send){
                    reviewIds.put(line,id);
                    review.add(line);
                    reviewNext();
                }
            }
            Session.Line draft=s.draft();
            String text=draft==null?"":s.output(draft).text;
            if(text==null)text="";
            display(state,text,s.target()==Session.Target.HINDI?Hinglish.render(text):"","");
            if(web!=null)web.evaluateJavascript("speakState("+send+","+
                    JSONObject.quote(s.active()?(s.phase()==Session.Phase.SETUP||s.phase()==Session.Phase.STARTING?"Preparing":
                    s.phase()==Session.Phase.PROCESSING?"Processing":"Listening"):
                    pending||pendingEnglish>0||busy||!review.isEmpty()?"Processing":
                    s.issue()==Session.Issue.NONE?"Ready":"Try again")+")",null);
        }
        boolean englishReady;
        void english(String id,String words){
            int ticket=epoch;
            pendingEnglish++;
            final boolean[] finished={false};
            java.util.function.Consumer<String> done=value->{
                if(epoch!=ticket||finished[0])return;
                finished[0]=true;
                pendingEnglish--;
                if(web!=null)web.evaluateJavascript("secondary("+JSONObject.quote(id)+","+
                        JSONObject.quote(value==null?"":value)+")",null);
                render();
            };
            // Initial model download can take longer than an ordinary translation.
            phone.later(90000,()->done.accept(null));
            if(englishReady)phone.translate(Session.Target.ENGLISH,words,done);
            else phone.prepare(Session.Target.ENGLISH,ok->{
                if(ticket!=epoch||finished[0])return;
                if(!ok){done.accept(null);return;}
                englishReady=true;
                phone.translate(Session.Target.ENGLISH,words,done);
            });
        }
        final java.util.ArrayDeque<Session.Line> review=new java.util.ArrayDeque<>();
        final java.util.IdentityHashMap<Session.Line,String> reviewIds=new java.util.IdentityHashMap<>();
        boolean busy,prepared;
        void reviewNext(){
            if(busy||review.isEmpty())return;
            Session.Line line=review.peek();
            int ticket=epoch;
            busy=true;
            if(session.target()==Session.Target.HINDI){
                reviewed(ticket,line,session.output(line).text);
                return;
            }
            // Other host languages need a separate Hindi translation for the guest.
            phone.later(20000,()->reviewed(ticket,line,null));
            if(prepared)translateReview(ticket,line);
            else phone.prepare(Session.Target.HINDI,ok->{
                if(epoch!=ticket||review.peek()!=line)return;
                prepared=ok;
                if(ok)translateReview(ticket,line);else reviewed(ticket,line,null);
            });
        }
        void translateReview(int ticket,Session.Line line){
            phone.translate(Session.Target.HINDI,line.source,text->reviewed(ticket,line,text));
        }
        void reviewed(int ticket,Session.Line line,String text){
            if(epoch!=ticket||review.peek()!=line)return;
            review.remove();
            busy=false;
            String id=reviewIds.remove(line);
            if(web!=null && session.target()==Session.Target.URDU && id!=null)
                web.evaluateJavascript("reviewHinglish("+JSONObject.quote(id)+","+
                    JSONObject.quote(text==null?"":Hinglish.render(text))+")",null);
            if(web!=null)web.evaluateJavascript("reviewOwn("+JSONObject.quote(line.source)+","+
                    JSONObject.quote(text==null?"":Hinglish.render(text))+","+(line.unconfirmed||line.check)+","+
                    JSONObject.quote(text==null?"":text)+")",null);
            reviewNext();
            render();
        }
        void display(String state,String text,String latin,String id){
            if(web!=null)web.evaluateJavascript("caption("+send+","+JSONObject.quote(state)+","+JSONObject.quote(text)+","+
                    JSONObject.quote(latin)+","+JSONObject.quote(id)+")",null);
        }
        void stop(){
            epoch=++generation;
            cursor=0;
            review.clear();reviewIds.clear();englishReady=false;busy=false;prepared=false;pendingEnglish=0;
            phone=null;
            if(session!=null){session.observe(null);session.close();session=null;}
        }
    }
    @Override protected void onResume(){
        super.onResume();
        if(web!=null){if(expanded)expand(true);web.onResume();web.evaluateJavascript("window.restoreCall && restoreCall()",null);}
    }
    @Override protected void onDestroy(){
        incoming.stop(); outgoing.stop(); voice.close();
        if(web!=null){
            web.removeJavascriptInterface("DengarCall");
            ((ViewGroup)web.getParent()).removeView(web);
            web.destroy();web=null;
        }
        super.onDestroy();
    }
}
