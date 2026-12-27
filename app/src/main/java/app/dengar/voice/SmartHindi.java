package app.dengar.voice;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keep the original transcript intact. Normalize common loans only in mixed Hindi. */
final class SmartHindi {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}]+");
    static String language(String text) {
        boolean urdu = false, latin = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isLetter(c)) continue;
            switch (Character.UnicodeScript.of(c)) {
                case DEVANAGARI -> { return "hi"; }
                case ARABIC -> urdu = true;
                case LATIN -> latin = true;
                default -> {}
            }
        }
        return urdu ? "ur" : latin ? "en" : "hi";
    }

    static String normalize(String text) {
        if (!language(text).equals("hi")) return text;
        // कल can mean yesterday or tomorrow. Only disambiguate a future obligation.
        text = text.replaceAll("कल (?=[^।.!?]{0,45}जाना है)", "आने वाले दिन ")
                .replaceAll("(?:अभी तक |अभी )?(?:फाइनलाइज|फ़ाइनलाइज़|फाइनलाइज़|finalize|confirm|कन्फर्म|कंफर्म) नहीं हुआ(?: है)?", "अभी तय नहीं हुआ है");
        Matcher words = WORD.matcher(text);
        StringBuffer result = new StringBuffer();
        while (words.find()) {
            String value = switch (words.group().toLowerCase(Locale.ROOT)) {
                case "meeting", "मीटिंग", "میٹنگ" -> "बैठक";
                case "office", "ऑफिस", "آفس", "دفتر" -> "दफ्तर";
                case "time", "टाइम", "وقت", "वक़्त", "वक्त" -> "समय";
                case "actually", "दरअसल", "دراصل" -> "असल में";
                case "please", "پلیز", "प्लीज" -> "कृपया";
                case "tomorrow", "کل" -> "कल";
                case "today", "آج" -> "आज";
                case "thanks", "شکریہ", "शुक्रिया" -> "धन्यवाद";
                case "ضروری" -> "ज़रूरी";
                case "बट", "but", "لیکن" -> "लेकिन";
                case "مجھے" -> "मुझे";
                case "ہے" -> "है";
                case "نہیں" -> "नहीं";
                case "اور" -> "और";
                case "confirm", "کنفرم" -> "कन्फर्म";
                default -> words.group();
            };
            words.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        return words.appendTail(result).toString();
    }
}
