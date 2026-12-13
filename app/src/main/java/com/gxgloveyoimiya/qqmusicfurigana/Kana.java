package com.gxgloveyoimiya.qqmusicfurigana;

import java.util.HashMap;
import java.util.Map;

/** 假名、罗马音相关的小工具。 */
public final class Kana {
    private Kana() {}

    public static boolean isKanji(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0xF900 && c <= 0xFAFF) || c == '々' || c == '〆' || c == 'ヶ' || c == '〇';
    }

    public static boolean isHiragana(char c) { return c >= 0x3041 && c <= 0x309F; }
    public static boolean isKatakana(char c) { return (c >= 0x30A1 && c <= 0x30FA) || c == 'ー' || c == 'ヽ' || c == 'ヾ'; }
    public static boolean isKana(char c) { return isHiragana(c) || isKatakana(c); }
    public static char toKatakana(char c) { return c >= 0x3041 && c <= 0x3096 ? (char) (c + 0x60) : c; }

    /** 全角数字（０～９）：和汉字一样要标读音。 */
    public static boolean isWideDigit(char c) { return c >= '０' && c <= '９'; }

    /** 有要标注音的字（汉字、全角数字，或按日文读的半角数字，见 widenDigits）。 */
    public static boolean hasRubyTarget(CharSequence s) {
        boolean ascii = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isKanji(c) || isWideDigit(c)) return true;
            if (isAsciiDigit(c)) ascii = true;
        }
        if (!ascii) return false; // 每帧都会调用，没有半角数字就不用再换一遍
        String w = widenDigits(s.toString());
        for (int i = 0; i < w.length(); i++) if (isWideDigit(w.charAt(i))) return true;
        return false;
    }

    private static boolean isAsciiDigit(char c) { return c >= '0' && c <= '9'; }
    private static boolean isAsciiLetter(char c) { return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'); }

    /**
     * 把日文里的半角数字换成全角（逐字替换，长度不变，注音位置照用）：歌词里 1人、3回目 这类写法很常见，
     * 词典会把半角数字单独切开，后面的量词就读错（1人 → 人 にん）。
     * 挨着英文字母的（mp3、B2B、Love2U）和时间（12:30）不是按日文读的，保持原样。
     */
    public static String widenDigits(String s) {
        char[] out = null;
        int n = s.length();
        for (int i = 0; i < n; ) {
            if (!isAsciiDigit(s.charAt(i))) { i++; continue; }
            int a = i;
            while (i < n && (isAsciiDigit(s.charAt(i))
                    || ((s.charAt(i) == ',' || s.charAt(i) == '.') && i + 1 < n && isAsciiDigit(s.charAt(i + 1))))) i++;
            char before = a > 0 ? s.charAt(a - 1) : ' ', after = i < n ? s.charAt(i) : ' ';
            if (isAsciiLetter(before) || isAsciiLetter(after) || before == ':' || after == ':') continue;
            if (out == null) out = s.toCharArray();
            for (int k = a; k < i; k++) if (isAsciiDigit(out[k])) out[k] = (char) (out[k] - '0' + '０');
        }
        return out == null ? s : new String(out);
    }

    public static boolean hasKanji(CharSequence s) {
        for (int i = 0; i < s.length(); i++) if (isKanji(s.charAt(i))) return true;
        return false;
    }

    /** 含日文里没有的汉字（简体字等，不在日文常用编码 Shift_JIS/CP932 里）：说明是中文。 */
    private static final ThreadLocal<java.nio.charset.CharsetEncoder> SJIS = ThreadLocal.withInitial(() -> {
        try {
            return java.nio.charset.Charset.forName("windows-31j").newEncoder();
        } catch (Exception e) {
            return null;
        }
    });

    public static boolean hasChineseOnly(CharSequence s) {
        java.nio.charset.CharsetEncoder enc = SJIS.get();
        if (enc == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isKanji(c) && !enc.canEncode(c)) return true;
        }
        return false;
    }

    /** 句子里有平假名/片假名才当作日文（纯汉字的多半是中文歌词）。 */
    public static boolean looksJapanese(CharSequence s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isHiragana(c) || (c >= 0x30A1 && c <= 0x30FA)) return true;
        }
        return false;
    }

    /** 片假名转平假名（ー 等保持不变）。 */
    public static String toHiragana(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x30A1 && c <= 0x30F6) c = (char) (c - 0x60);
            b.append(c);
        }
        return b.toString();
    }

    // ---------------- 罗马音 ----------------

    private static final String[][] TABLE = {
            {"きゃ", "kya"}, {"きゅ", "kyu"}, {"きょ", "kyo"}, {"しゃ", "sha"}, {"しゅ", "shu"}, {"しぇ", "she"}, {"しょ", "sho"},
            {"ちゃ", "cha"}, {"ちゅ", "chu"}, {"ちぇ", "che"}, {"ちょ", "cho"}, {"にゃ", "nya"}, {"にゅ", "nyu"}, {"にょ", "nyo"},
            {"ひゃ", "hya"}, {"ひゅ", "hyu"}, {"ひょ", "hyo"}, {"みゃ", "mya"}, {"みゅ", "myu"}, {"みょ", "myo"},
            {"りゃ", "rya"}, {"りゅ", "ryu"}, {"りょ", "ryo"}, {"ぎゃ", "gya"}, {"ぎゅ", "gyu"}, {"ぎょ", "gyo"},
            {"じゃ", "ja"}, {"じゅ", "ju"}, {"じぇ", "je"}, {"じょ", "jo"}, {"ぢゃ", "ja"}, {"ぢゅ", "ju"}, {"ぢょ", "jo"},
            {"びゃ", "bya"}, {"びゅ", "byu"}, {"びょ", "byo"}, {"ぴゃ", "pya"}, {"ぴゅ", "pyu"}, {"ぴょ", "pyo"},
            {"ふぁ", "fa"}, {"ふぃ", "fi"}, {"ふぇ", "fe"}, {"ふぉ", "fo"}, {"てぃ", "ti"}, {"でぃ", "di"}, {"とぅ", "tu"}, {"どぅ", "du"},
            {"うぃ", "wi"}, {"うぇ", "we"}, {"うぉ", "wo"}, {"ゔぁ", "va"}, {"ゔぃ", "vi"}, {"ゔぇ", "ve"}, {"ゔぉ", "vo"}, {"つぁ", "tsa"},
            {"あ", "a"}, {"い", "i"}, {"う", "u"}, {"え", "e"}, {"お", "o"},
            {"か", "ka"}, {"き", "ki"}, {"く", "ku"}, {"け", "ke"}, {"こ", "ko"},
            {"さ", "sa"}, {"し", "shi"}, {"す", "su"}, {"せ", "se"}, {"そ", "so"},
            {"た", "ta"}, {"ち", "chi"}, {"つ", "tsu"}, {"て", "te"}, {"と", "to"},
            {"な", "na"}, {"に", "ni"}, {"ぬ", "nu"}, {"ね", "ne"}, {"の", "no"},
            {"は", "ha"}, {"ひ", "hi"}, {"ふ", "fu"}, {"へ", "he"}, {"ほ", "ho"},
            {"ま", "ma"}, {"み", "mi"}, {"む", "mu"}, {"め", "me"}, {"も", "mo"},
            {"や", "ya"}, {"ゆ", "yu"}, {"よ", "yo"},
            {"ら", "ra"}, {"り", "ri"}, {"る", "ru"}, {"れ", "re"}, {"ろ", "ro"},
            {"わ", "wa"}, {"ゐ", "i"}, {"ゑ", "e"}, {"を", "wo"}, {"ん", "n"},
            {"が", "ga"}, {"ぎ", "gi"}, {"ぐ", "gu"}, {"げ", "ge"}, {"ご", "go"},
            {"ざ", "za"}, {"じ", "ji"}, {"ず", "zu"}, {"ぜ", "ze"}, {"ぞ", "zo"},
            {"だ", "da"}, {"ぢ", "ji"}, {"づ", "zu"}, {"で", "de"}, {"ど", "do"},
            {"ば", "ba"}, {"び", "bi"}, {"ぶ", "bu"}, {"べ", "be"}, {"ぼ", "bo"},
            {"ぱ", "pa"}, {"ぴ", "pi"}, {"ぷ", "pu"}, {"ぺ", "pe"}, {"ぽ", "po"}, {"ゔ", "vu"},
            {"ぁ", "a"}, {"ぃ", "i"}, {"ぅ", "u"}, {"ぇ", "e"}, {"ぉ", "o"}, {"ゃ", "ya"}, {"ゅ", "yu"}, {"ょ", "yo"}, {"ゎ", "wa"},
    };
    private static final Map<String, String> K2R = new HashMap<>();
    private static final Map<String, String> R2K = new HashMap<>();

    static {
        for (String[] p : TABLE) {
            K2R.put(p[0], p[1]);
            if (!R2K.containsKey(p[1]) && p[0].charAt(0) != 'ぁ' && "ぁぃぅぇぉゃゅょゎゐゑぢ".indexOf(p[0].charAt(0)) < 0) R2K.put(p[1], p[0]);
        }
        String[][] extra = {{"si", "し"}, {"ti", "ち"}, {"tu", "つ"}, {"hu", "ふ"}, {"zi", "じ"}, {"di", "ぢ"}, {"du", "づ"},
                {"sya", "しゃ"}, {"syu", "しゅ"}, {"syo", "しょ"}, {"tya", "ちゃ"}, {"tyu", "ちゅ"}, {"tyo", "ちょ"},
                {"cya", "ちゃ"}, {"cyu", "ちゅ"}, {"cyo", "ちょ"}, {"zya", "じゃ"}, {"zyu", "じゅ"}, {"zyo", "じょ"},
                {"jya", "じゃ"}, {"jyu", "じゅ"}, {"jyo", "じょ"}, {"wo", "を"}, {"nn", "ん"}, {"la", "ら"}, {"li", "り"},
                {"lu", "る"}, {"le", "れ"}, {"lo", "ろ"}, {"ji", "じ"}, {"fu", "ふ"}, {"wi", "うぃ"}, {"we", "うぇ"}};
        for (String[] p : extra) R2K.put(p[0], p[1]);
    }

    /** 平假名转罗马音（Hepburn）。无法转换的字符原样跳过。 */
    public static String toRomaji(String hira) {
        StringBuilder b = new StringBuilder();
        boolean sokuon = false;
        for (int i = 0; i < hira.length(); ) {
            char c = hira.charAt(i);
            if (c == 'っ') { sokuon = true; i++; continue; }
            if (c == 'ー') { if (b.length() > 0) b.append(b.charAt(b.length() - 1)); i++; continue; }
            String r = null;
            if (i + 1 < hira.length()) r = K2R.get(hira.substring(i, i + 2));
            int len = 2;
            if (r == null) { r = K2R.get(String.valueOf(c)); len = 1; }
            if (r == null) { i++; continue; }
            if (sokuon) { b.append(r.startsWith("ch") ? 't' : r.charAt(0)); sokuon = false; }
            b.append(r);
            i += len;
        }
        return b.toString();
    }

    /** 罗马音转平假名；有转不了的字母时返回 null。 */
    public static String fromRomaji(String r) {
        StringBuilder b = new StringBuilder();
        int i = 0, n = r.length();
        while (i < n) {
            char c = r.charAt(i);
            if (i + 1 < n && c == r.charAt(i + 1) && c != 'n' && "aiueo".indexOf(c) < 0) { b.append('っ'); i++; continue; }
            if (c == 't' && i + 2 < n && r.charAt(i + 1) == 'c' && r.charAt(i + 2) == 'h') { b.append('っ'); i++; continue; }
            if (c == 'n' && (i + 1 == n || "aiueoy".indexOf(r.charAt(i + 1)) < 0)) {
                b.append('ん');
                i += (i + 1 < n && r.charAt(i + 1) == 'n' && (i + 2 == n || "aiueoy".indexOf(r.charAt(i + 2)) < 0)) ? 2 : 1;
                continue;
            }
            String k = null;
            int len = 0;
            for (int l = 3; l >= 1; l--) {
                if (i + l > n) continue;
                k = R2K.get(r.substring(i, i + l));
                if (k != null) { len = l; break; }
            }
            if (k == null) return null;
            b.append(k);
            i += len;
        }
        return b.toString();
    }

    /** 罗马音规范化：统一拼写方式并合并长音，用来判断两个读音是否其实相同。 */
    public static String canon(String r) {
        String s = r.toLowerCase();
        // づ/ぢ 罗马音常写成 zu/ji（つづく → tsuzuku），和 du/di 视为同一个音
        s = s.replace("dzu", "zu").replace("du", "zu").replace("di", "ji");
        s = s.replace("shi", "si").replace("chi", "ti").replace("tsu", "tu").replace("fu", "hu").replace("ji", "zi")
                .replace("sh", "sy").replace("ch", "ty").replace("j", "zy").replace("wo", "o").replace("nn", "n");
        // 拗音有人写成 i+y（kan jiyou = かんじょう、kiyou = きょう），和 jo/kyo 视为同一个音
        s = s.replaceAll("([kgsztnhbpmr])iy([aou])", "$1y$2");
        s = s.replaceAll("([aiueo])\\1+", "$1").replace("ou", "o").replace("ei", "e").replace("uu", "u");
        return s;
    }

    /** 去掉音调符号、转小写、只留字母。 */
    public static String cleanRomaji(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            switch (c) {
                case 'ā': case 'â': b.append("aa"); continue;
                case 'ī': case 'î': b.append("ii"); continue;
                case 'ū': case 'û': b.append("uu"); continue;
                case 'ē': case 'ê': b.append("ee"); continue;
                case 'ō': case 'ô': b.append("ou"); continue;
                default:
            }
            if (c >= 'a' && c <= 'z') b.append(c);
        }
        return b.toString();
    }

    /** 一段平假名对应的罗马音正则（允许长音、は/へ/を 等多种写法）。 */
    public static String romajiPattern(String hira) {
        StringBuilder p = new StringBuilder();
        char prevVowel = 0;
        for (int i = 0; i < hira.length(); ) {
            char c = hira.charAt(i);
            if (c == 'っ') { p.append("[a-z]?"); i++; continue; }
            if (c == 'ー') { p.append("[aiueo-]*"); i++; continue; }
            // ん：罗马音写 n 或 nn。第二个 n 后面若跟元音/y，它其实是下一个音节（ちゃん なに → chan nani）的开头，
            // 不能被 ん 吃掉，否则后面的读音整体错位（何 被标成 あに）
            if (c == 'ん') { p.append("n(?:n(?![aiueoy]))?'?"); prevVowel = 0; i++; continue; }
            // 历史假名（想ひ、思ふ、ゐる、こゑ）：罗马音常按现代读法写（omoi、omou、iru、koe）
            if (c == 'ゐ' || c == 'ゑ') {
                p.append(c == 'ゐ' ? "(?:wi|i)" : "(?:we|e)");
                prevVowel = c == 'ゐ' ? 'i' : 'e';
                i++;
                continue;
            }
            String two = i + 1 < hira.length() ? hira.substring(i, i + 2) : null;
            String r = two != null ? K2R.get(two) : null;
            int len = 2;
            if (r == null) { r = K2R.get(String.valueOf(c)); len = 1; }
            if (r == null) { i++; continue; }
            String alt;
            if (len == 1 && "あいうえお".indexOf(c) >= 0 && prevVowel != 0 && (prevVowel == r.charAt(0)
                    || (prevVowel == 'o' && c == 'う') || (prevVowel == 'e' && c == 'い'))) {
                alt = "(?:" + r + "|" + prevVowel + ")?";  // 长音：可写可不写
            } else {
                alt = "(?:" + r + altOf(r) + ")";
                if (c == 'は') alt = "(?:ha|wa)";
                else if (c == 'へ') alt = "(?:he|e)";
                else if (c == 'を') alt = "(?:wo|o)";
                else if (len == 1 && c == 'ひ') alt = "(?:hi|i)";
                else if (len == 1 && c == 'ふ') alt = "(?:fu|hu|u)";
                else if (len == 1 && c == 'ほ') alt = "(?:ho|o)";
            }
            p.append(alt);
            prevVowel = r.charAt(r.length() - 1);
            i += len;
        }
        return p.toString();
    }

    private static String altOf(String r) {
        switch (r) {
            case "shi": return "|si";
            case "chi": return "|ti";
            case "tsu": return "|tu";
            case "fu": return "|hu";
            case "ji": return "|zi|di";
            case "zu": return "|du";
            case "sha": return "|sya";
            case "shu": return "|syu";
            case "sho": return "|syo";
            case "cha": return "|tya|cya";
            case "chu": return "|tyu|cyu";
            case "cho": return "|tyo|cyo";
            case "ja": return "|zya|jya";
            case "ju": return "|zyu|jyu";
            case "jo": return "|zyo|jyo";
            case "ra": return "|la";
            case "ri": return "|li";
            case "ru": return "|lu";
            case "re": return "|le";
            case "ro": return "|lo";
            default: return "";
        }
    }
}
