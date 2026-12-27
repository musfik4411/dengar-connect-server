package app.dengar.voice;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

final class LocalWords {
    static LocalWords shared;
    final Map<String,String> names=new HashMap<>();
    final ArrayList<String> hindi=new ArrayList<>(),indonesian=new ArrayList<>();
    final Set<String> translateNormally=new HashSet<>();
    final Pattern pattern;
    final String data;
    static void load(Context context) {
        try(BufferedReader in=new BufferedReader(new InputStreamReader(context.getAssets().open("local-words.txt"),StandardCharsets.UTF_8))){
            StringBuilder b=new StringBuilder();
            for(String line;(line=in.readLine())!=null;)b.append(line).append('\n');
            shared=new LocalWords(b.toString());
        }catch(IOException e){throw new IllegalStateException(e);}
    }
    LocalWords(String raw){
        data=raw;
        for(String line:raw.split("\\r?\\n")){
            String[] fields=line.split("\\|");
            if(fields.length<2)continue;
            boolean ordinary=fields[0].endsWith("+");
            if(ordinary)translateNormally.add(fields[1]);
            // Keep the speech intent small. The full glossary is used for text.
            if(!ordinary){
                ArrayList<String> hints=fields[0].equals("hi")?hindi:indonesian;
                if(hints.size()<150)hints.add(fields[1]);
            }
            for(int i=1;i<fields.length;i++){
                names.put(fields[i].toLowerCase(Locale.ROOT),fields[1]);
                if(!ordinary&&hindi.size()<150&&fields[i].matches(".*[ऀ-ॿ].*"))hindi.add(fields[i]);
            }
        }
        ArrayList<String> terms=new ArrayList<>(names.keySet());
        terms.sort(Comparator.comparingInt(String::length).reversed());
        terms.replaceAll(Pattern::quote);
        pattern=Pattern.compile("(?iu)(?<![\\p{L}\\p{M}\\p{N}_])(?:"+String.join("|",terms)+")(?![\\p{L}\\p{M}\\p{N}_])");
    }
    static CharSequence mark(String text){
        if(shared==null)return text;
        Matcher m=shared.pattern.matcher(text);
        SpannableString s=new SpannableString(text);
        while(m.find()){
            s.setSpan(new BackgroundColorSpan(0xffffdf91),m.start(),m.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new ForegroundColorSpan(0xff613600),m.start(),m.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }
    final class Phrase {
        final List<String> words=new ArrayList<>();
        final String masked;
        Phrase(String source){
            Matcher m=pattern.matcher(source);
            StringBuffer out=new StringBuffer();
            while(!source.contains("87651")&&m.find()){
                String name=names.get(m.group().toLowerCase(Locale.ROOT));
                if(translateNormally.contains(name))continue;
                words.add(name);
                m.appendReplacement(out,"87651"+words.size()+"09");
            }
            masked=m.appendTail(out).toString();
        }
        String restore(String translated){
            if(translated==null)return null;
            for(int i=1;i<=words.size();i++){
                String key="87651"+i+"09";
                int at=translated.indexOf(key);
                if(at<0||at!=translated.lastIndexOf(key))return null;
                translated=translated.replace(key,words.get(i-1));
            }
            return translated.contains("87651")?null:translated;
        }
        String direct(Session.Target target){
            if(words.size()!=1)return null;
            String w=words.get(0),s=masked.trim().replaceFirst("[।.!?]+$","").trim();
            if(s.equals("87651109"))return w;
            if(target==Session.Target.INDONESIAN){
                if(s.matches("(?:मुझे|मैं) 87651109 खाना (?:है|चाहता हूं|चाहती हूं|चाहता हूँ|चाहती हूँ)"))return "Aku mau makan "+w;
                if(s.matches("मुझे 87651109 पसंद है"))return "Aku suka "+w;
                if(s.matches("मुझे 87651109 जाना है"))return "Aku mau ke "+w;
            }
            if(target==Session.Target.HINDI){
                if(s.matches("(?i)(aku|saya) (mau|ingin) makan 87651109"))return "मुझे "+w+" खाना है";
                if(s.matches("(?i)(aku|saya) suka 87651109"))return "मुझे "+w+" पसंद है";
                if(s.matches("(?i)(aku|saya) (mau|ingin) (pergi )?ke 87651109"))return "मुझे "+w+" जाना है";
            }
            return null;
        }
    }
}
