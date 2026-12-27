package app.dengar.voice;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Informal display spelling only. Never fed to translation or speech synthesis. */
final class Hinglish {
    private static final Pattern WORD = Pattern.compile("[ऀ-ॣक़-य़ॱ-ॿ]+");
    private static final String LETTERS = "कखगघङचछजझञटठडढणतथदधनपफबभमयरलवशषसहक़ख़ग़ज़ड़ढ़फ़य़";
    private static final String[] SOUND = "k kh g gh ng ch chh j jh ny t th d dh n t th d dh n p ph b bh m y r l v sh sh s h q kh gh z d dh f y".split(" ");

    static String render(String text) {
        Matcher m = WORD.matcher(java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC));
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(word(m.group())));
        return m.appendTail(out).toString().replace('।', '.');
    }

    private static String word(String w) {
        if(LocalWords.shared!=null){
            String known=LocalWords.shared.names.get(w);
            if(known!=null)return known;
        }
        return switch (w) {
            case "का" -> "ka";
            case "हुआ" -> "hua";
            case "था" -> "tha";
            case "गया" -> "gaya";
            case "रहा" -> "raha";
            case "करना" -> "karna";
            case "करके" -> "karke";
            case "आपका" -> "aapka";
            case "कैसे" -> "kaise";
            case "बहुत" -> "bahut";
            case "ठीक" -> "theek";
            case "बात" -> "baat";
            case "लेकिन" -> "lekin";
            case "वो" -> "woh";
            case "यह" -> "yeh";
            case "वह" -> "woh";
            case "एक" -> "ek";
            case "मैं" -> "main";
            case "में" -> "mein";
            case "हैं" -> "hain";
            case "हूँ", "हूं" -> "hoon";
            case "नहीं" -> "nahi";
            case "क्या" -> "kya";
            case "क्यों" -> "kyun";
            case "मुझे" -> "mujhe";
            case "चाहिए" -> "chahiye";
            case "चाहता" -> "chahta";
            case "चाहती" -> "chahti";
            case "धन्यवाद" -> "dhanyavaad";
            case "आप" -> "aap";
            case "आज" -> "aaj";
            case "और" -> "aur";
            case "वक्त", "वक़्त" -> "waqt";
            case "पानी" -> "paani";
            case "जाना" -> "jaana";
            case "अच्छा" -> "achha";
            case "अभी" -> "abhi";
            case "हिंदी", "हिन्दी" -> "Hindi";
            case "इंग्लिश" -> "English";
            case "मीटिंग" -> "meeting";
            case "ऑफिस", "ऑफ़िस" -> "office";
            case "फाइनलाइज", "फ़ाइनलाइज़" -> "finalize";
            case "कन्फर्म", "कंफर्म" -> "confirm";
            case "बट" -> "but";
            default -> spell(w);
        };
    }

    private static String spell(String w) {
        StringBuilder out = new StringBuilder();
        boolean implicit = false;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            int index = LETTERS.indexOf(c);
            if (index >= 0) {
                if (implicit) out.append('a');
                String sound = SOUND[index];
                if (i + 1 < w.length() && w.charAt(i + 1) == '़') {
                    i++;
                    sound = switch (c) {
                        case 'फ' -> "f";
                        case 'ज' -> "z";
                        case 'क' -> "q";
                        default -> sound;
                    };
                }
                out.append(sound);
                implicit = true;
                continue;
            }
            boolean nasal = c == 'ं' || c == 'ँ';
            if (implicit && nasal) out.append('a');
            implicit = false;
            out.append(switch (c) {
                case 'अ' -> "a";
                case 'आ','ा' -> "aa";
                case 'इ','ि','ई','ी' -> "i";
                case 'उ','ु' -> "u";
                case 'ऊ','ू' -> "oo";
                case 'ऋ','ृ' -> "ri";
                case 'ए','े' -> "e";
                case 'ऐ','ै' -> "ai";
                case 'ओ','ो','ऑ','ॉ' -> "o";
                case 'औ','ौ' -> "au";
                case 'ं','ँ' -> "n";
                case 'ः' -> "h";
                case '्','़' -> "";
                default -> String.valueOf(c);
            });
        }
        return out.toString();
    }
}
