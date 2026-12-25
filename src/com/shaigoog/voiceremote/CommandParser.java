package com.shaigoog.voiceremote;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CommandParser {
    private static final String[] WAKE_WORDS = {
        "يا ريموت",
        "ياريموت",
        "مساعد الريموت",
        "الريموت",
        "ريموت"
    };

    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\b(1[6-9]|2[0-9]|30)\\b");
    private static final Map<String, Integer> WORD_TEMPS = new LinkedHashMap<>();

    static {
        WORD_TEMPS.put("ستاشر", 16);
        WORD_TEMPS.put("ستعش", 16);
        WORD_TEMPS.put("سبعتاشر", 17);
        WORD_TEMPS.put("سبعطعش", 17);
        WORD_TEMPS.put("تمنتاشر", 18);
        WORD_TEMPS.put("ثمنتاشر", 18);
        WORD_TEMPS.put("تسعتاشر", 19);
        WORD_TEMPS.put("تسعطعش", 19);
        WORD_TEMPS.put("واحد وعشرين", 21);
        WORD_TEMPS.put("اثنين وعشرين", 22);
        WORD_TEMPS.put("تلاته وعشرين", 23);
        WORD_TEMPS.put("ثلاثه وعشرين", 23);
        WORD_TEMPS.put("اربعه وعشرين", 24);
        WORD_TEMPS.put("خمسه وعشرين", 25);
        WORD_TEMPS.put("سته وعشرين", 26);
        WORD_TEMPS.put("سبعه وعشرين", 27);
        WORD_TEMPS.put("تمانيه وعشرين", 28);
        WORD_TEMPS.put("ثمانيه وعشرين", 28);
        WORD_TEMPS.put("تسعه وعشرين", 29);
        WORD_TEMPS.put("عشرين", 20);
        WORD_TEMPS.put("تلاتين", 30);
        WORD_TEMPS.put("ثلاثين", 30);
    }

    private CommandParser() {
    }

    public static String normalizeArabic(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '\u064B' && c <= '\u065F') {
                continue;
            }
            if (c == '\u0640') {
                continue;
            }
            switch (c) {
                case 'أ':
                case 'إ':
                case 'آ':
                    c = 'ا';
                    break;
                case 'ى':
                    c = 'ي';
                    break;
                case 'ة':
                    c = 'ه';
                    break;
                case '٠': c = '0'; break;
                case '١': c = '1'; break;
                case '٢': c = '2'; break;
                case '٣': c = '3'; break;
                case '٤': c = '4'; break;
                case '٥': c = '5'; break;
                case '٦': c = '6'; break;
                case '٧': c = '7'; break;
                case '٨': c = '8'; break;
                case '٩': c = '9'; break;
                default:
                    break;
            }
            sb.append(c);
        }
        return sb.toString().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    public static boolean hasWakeWord(String raw) {
        String norm = normalizeArabic(raw);
        for (String w : WAKE_WORDS) {
            if (norm.contains(w)) {
                return true;
            }
        }
        return false;
    }

    public static String stripWakeWords(String raw) {
        String norm = normalizeArabic(raw);
        for (String w : WAKE_WORDS) {
            norm = norm.replace(w, " ");
        }
        return norm.replaceAll("\\s+", " ").trim();
    }

    public static int extractTemperature(String normalized) {
        Matcher m = NUMBER_PATTERN.matcher(normalized);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        for (Map.Entry<String, Integer> entry : WORD_TEMPS.entrySet()) {
            if (normalized.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return -1;
    }

    public static RemoteCommand parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String rawStripped = raw.trim();
        for (String w : WAKE_WORDS) {
            rawStripped = rawStripped.replace(w, "").trim();
        }
        String norm = stripWakeWords(raw);
        if (norm.isEmpty()) {
            return null;
        }

        // Voice typing or search on TV keyboard
        if (norm.startsWith("ابحث عن ")) {
            String query = extractTailPreservingCase(rawStripped, "عن");
            return new RemoteCommand(RemoteCommand.TV, "search_text", query);
        }
        if (norm.startsWith("اكتب ")) {
            String txt = extractTailPreservingCase(rawStripped, "اكتب");
            if (!txt.isEmpty()) {
                return new RemoteCommand(RemoteCommand.TV, "type_text", txt);
            }
        }

        // YouTube
        if (containsAny(norm, "يوتيوب", "youtube", "يو تيوب")) {
            return new RemoteCommand(RemoteCommand.TV, "youtube");
        }

        // Mouse & navigation
        if (containsAny(norm, "ماوس", "فاره", "المؤشر", "mouse")) {
            return new RemoteCommand(RemoteCommand.TV, "mouse_toggle");
        }
        if (containsAny(norm, "يمين", "لليمين", "right")) {
            return new RemoteCommand(RemoteCommand.TV, "navigate_right");
        }
        if (containsAny(norm, "يسار", "شمال", "لليسار", "left")) {
            return new RemoteCommand(RemoteCommand.TV, "navigate_left");
        }
        if (containsAny(norm, "فوق", "اعلي", "للاعلي", "up")) {
            return new RemoteCommand(RemoteCommand.TV, "navigate_up");
        }
        if (containsAny(norm, "تحت", "اسفل", "للاسفل", "down")) {
            return new RemoteCommand(RemoteCommand.TV, "navigate_down");
        }
        if (containsAny(norm, "اوكي", "موافق", "تاكيد", "اختار", "اختر", "ادخل", "ok", "enter")) {
            return new RemoteCommand(RemoteCommand.TV, "ok");
        }
        if (containsAny(norm, "رجوع", "ارجع", "خلف", "back")) {
            return new RemoteCommand(RemoteCommand.TV, "back");
        }

        // Media & Channels
        if (containsAny(norm, "قناه فوق", "القناه التاليه", "القناه اللي بعد", "اللي بعده", "channel up")) {
            return new RemoteCommand(RemoteCommand.TV, "channel_up");
        }
        if (containsAny(norm, "قناه تحت", "القناه السابقه", "channel down")) {
            return new RemoteCommand(RemoteCommand.TV, "channel_down");
        }
        if (containsAny(norm, "ايقاف مؤقت", "وقف الفيديو", "كمل الفيديو", "بلاي", "pause", "play")) {
            return new RemoteCommand(RemoteCommand.TV, "media_play_pause");
        }
        if (containsAny(norm, "مدخل", "hdmi", "المصدر", "input")) {
            return new RemoteCommand(RemoteCommand.TV, "input");
        }

        // Digits (e.g. "رقم 5" / "قناة 3")
        Integer digit = extractSingleDigit(norm);
        if (digit != null) {
            return new RemoteCommand(RemoteCommand.TV, "digit_" + digit, digit);
        }

        // Explicit AC detection vs TV detection
        boolean mentionsAc = containsAny(norm, "مكيف", "تكييف", "تبريد", "درجه", "حراره", "بروده", "مروحه", "فان", "سوينج", "swing", "تأرجح", "تارجح");
        boolean mentionsTv = containsAny(norm, "تلفزيون", "شاشه", "تيفي", "tv", "رئيسيه", "قائمه", "صوت", "كتم", "اسكت", "اخفض", "ارفع", "وطي", "علي", "قفل", "افتح", "ميوت", "mute", "home", "menu");

        int temp = extractTemperature(norm);
        if (mentionsAc || temp >= 16) {
            if (containsAny(norm, "اطف", "اقفل", "سكر", "طفي", "ايقاف", "off")) {
                return new RemoteCommand(RemoteCommand.AC, "power_off");
            }
            if (temp >= 16) {
                if (containsAny(norm, "شغل", "افتح", "on")) {
                    return new RemoteCommand(RemoteCommand.AC, "power_temp", temp);
                }
                return new RemoteCommand(RemoteCommand.AC, "temperature", temp);
            }
            if (containsAny(norm, "برد", "خفض", "نزل", "قلل", "بارد", "تحت")) {
                return new RemoteCommand(RemoteCommand.AC, "temp_down");
            }
            if (containsAny(norm, "ارفع", "زود", "علي", "سخن", "فوق", "دفي")) {
                return new RemoteCommand(RemoteCommand.AC, "temp_up");
            }
            if (containsAny(norm, "مروحه", "فان", "هواء", "سرعه")) {
                return new RemoteCommand(RemoteCommand.AC, "fan");
            }
            if (containsAny(norm, "تارجح", "تأرجح", "سوينج", "ريش", "swing")) {
                return new RemoteCommand(RemoteCommand.AC, "swing");
            }
            if (containsAny(norm, "شغل", "افتح", "on")) {
                return new RemoteCommand(RemoteCommand.AC, "power_on");
            }
        }

        // TV commands
        if (containsAny(norm, "كتم", "اكتم", "اسكت", "ميوت", "mute")) {
            return new RemoteCommand(RemoteCommand.TV, "mute");
        }
        if (containsAny(norm, "ارفع الصوت", "علي الصوت", "زود الصوت", "رفع الصوت", "ارفع", "علي", "عالي")) {
            return new RemoteCommand(RemoteCommand.TV, "volume_up");
        }
        if (containsAny(norm, "وطي الصوت", "اخفض الصوت", "نزل الصوت", "قلل الصوت", "وطي", "اخفض", "نزل", "منخفض")) {
            return new RemoteCommand(RemoteCommand.TV, "volume_down");
        }
        if (containsAny(norm, "رئيسيه", "الرئيسيه", "هوم", "home")) {
            return new RemoteCommand(RemoteCommand.TV, "home");
        }
        if (containsAny(norm, "اعدادات", "الاعدادات", "settings")) {
            return new RemoteCommand(RemoteCommand.TV, "settings");
        }
        if (containsAny(norm, "قائمه", "القائمه", "منيو", "menu")) {
            return new RemoteCommand(RemoteCommand.TV, "menu");
        }
        if (containsAny(norm, "شغل التلفزيون", "افتح التلفزيون", "طفي التلفزيون", "اطفي التلفزيون", "قفل التلفزيون", "قفل الشاشه", "اطفي الشاشه", "شغل الشاشه", "باور", "power")
            || (mentionsTv && containsAny(norm, "شغل", "افتح", "طفي", "اطف", "قفل", "سكر"))) {
            return new RemoteCommand(RemoteCommand.TV, "power");
        }

        return null;
    }

    private static Integer extractSingleDigit(String norm) {
        if (containsAny(norm, "رقم ", "قناه ")) {
            Matcher m = Pattern.compile("\\b([0-9])\\b").matcher(norm);
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
            if (norm.contains("صفر")) return 0;
            if (norm.contains("واحد")) return 1;
            if (containsAny(norm, "اتنين", "اثنين")) return 2;
            if (containsAny(norm, "تلاته", "ثلاثه")) return 3;
            if (norm.contains("اربعه")) return 4;
            if (norm.contains("خمسه")) return 5;
            if (norm.contains("سته")) return 6;
            if (norm.contains("سبعه")) return 7;
            if (containsAny(norm, "تمانيه", "ثمانيه")) return 8;
            if (norm.contains("تسعه")) return 9;
        }
        return null;
    }

    private static String extractTailPreservingCase(String raw, String anchorWord) {
        if (raw == null) {
            return "";
        }
        String normRaw = normalizeArabic(raw);
        int idx = normRaw.indexOf(anchorWord);
        if (idx < 0) {
            return "";
        }
        int start = idx + anchorWord.length();
        // Best-effort slice on raw length if matching; otherwise use normRaw
        if (raw.length() == normRaw.length() && start <= raw.length()) {
            return raw.substring(start).trim();
        }
        return normRaw.substring(Math.min(start, normRaw.length())).trim();
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) {
                return true;
            }
        }
        return false;
    }
}
