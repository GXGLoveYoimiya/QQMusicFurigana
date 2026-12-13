package com.gxgloveyoimiya.qqmusicfurigana;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 全角数字的读音。词典只会一位一位地读（１００ → いち れー れー），量词前的音变也不管（４月 よんがつ、１本 いちぽん），
 * 这里按数值读（ひゃく、にせんにじゅうさん），并处理后面紧跟的量词带来的音变：
 * 促音（１回 いっかい、１００回 ひゃっかい）、量词变浊/半浊（３本 さんぼん、１分 いっぷん）、
 * 个位 4/7/9 的特殊读法（４月 しがつ、４時 よじ、９時 くじ）、日期（２日 ふつか、２０日 はつか）。
 * 有罗马音歌词时还会再按罗马音校正。
 */
final class Numbers {
    private Numbers() {}

    private static final String[] D = {"", "いち", "に", "さん", "よん", "ご", "ろく", "なな", "はち", "きゅう"};

    /** 促音化的量词（k/s/t 开头）：量词 → 基本读音。 */
    private static final Map<Character, String> K = new HashMap<>();
    /** は行量词（１本 いっぽん、３本 さんぼん）：量词 → {基本读音, ん 后面的读音, 促音后面的读音} */
    private static final Map<Character, String[]> H = new HashMap<>();
    /** ん 后面变浊的 k/s 行量词（３階 さんがい、３足 さんぞく）。 */
    private static final Map<Character, String> K_AFTER_N = new HashMap<>();

    static {
        String[][] k = {{"回", "かい"}, {"階", "かい"}, {"個", "こ"}, {"歳", "さい"}, {"才", "さい"}, {"冊", "さつ"}, {"曲", "きょく"},
                {"件", "けん"}, {"軒", "けん"}, {"通", "つう"}, {"頭", "とう"}, {"着", "ちゃく"}, {"足", "そく"}, {"週", "しゅう"},
                {"周", "しゅう"}, {"席", "せき"}, {"点", "てん"}, {"等", "とう"}, {"缶", "かん"}};
        for (String[] e : k) K.put(e[0].charAt(0), e[1]);
        K_AFTER_N.put('階', "がい");
        K_AFTER_N.put('足', "ぞく");
        K_AFTER_N.put('軒', "げん");
        String[][] h = {{"本", "ほん", "ぼん", "ぽん"}, {"匹", "ひき", "びき", "ぴき"}, {"杯", "はい", "ばい", "ぱい"},
                {"分", "ふん", "ぷん", "ぷん"}, {"発", "はつ", "ぱつ", "ぱつ"}, {"泊", "はく", "ぱく", "ぱく"}, {"歩", "ほ", "ぽ", "ぽ"}};
        for (String[] e : h) H.put(e[0].charAt(0), new String[]{e[1], e[2], e[3]});
    }

    /** 给行里的全角数字加注音（已被词典整词标过的，如 １人 ひとり，不动）；量词的注音按需改写。 */
    static void annotate(String line, List<Furigana.Ruby> rubies) {
        int i = 0, n = line.length();
        boolean added = false;
        while (i < n) {
            if (!Kana.isWideDigit(line.charAt(i))) { i++; continue; }
            int a = i;
            StringBuilder v = new StringBuilder();
            while (i < n) {
                char c = line.charAt(i);
                if (Kana.isWideDigit(c)) { v.append((char) (c - '０' + '0')); i++; continue; }
                // 千位分隔符：１，０００
                if ((c == '，' || c == ',') && threeDigits(line, i + 1)) { i++; continue; }
                // 小数点：１．５ いってんご
                if ((c == '．' || c == '.') && v.indexOf(".") < 0 && i + 1 < n && Kana.isWideDigit(line.charAt(i + 1))) { v.append('.'); i++; continue; }
                break;
            }
            int b = i;
            // 时间（１２：３０）不按数值读：时、分要另加量词，硬标 じゅうに／さんじゅう 反而误导
            char prev = a > 0 ? line.charAt(a - 1) : 0, next = b < n ? line.charAt(b) : 0;
            if (prev == ':' || prev == '：' || next == ':' || next == '：') continue;
            boolean covered = false;
            for (Furigana.Ruby r : rubies) if (r.start < b && r.end > a) { covered = true; break; }
            if (covered) continue;
            Furigana.Ruby counter = null;
            int ci = -1;
            for (int k = 0; k < rubies.size(); k++) if (rubies.get(k).start == b) { counter = rubies.get(k); ci = k; break; }
            String[] r = read(v.toString(), next);
            rubies.add(new Furigana.Ruby(a, b, r[0]));
            added = true;
            if (r[1] != null && counter != null) {
                // 量词自己的注音：只有一个字时直接换；是更长的词（分間）时只换开头那个字的读音
                String base = baseOf(next);
                String old = counter.reading;
                String now = counter.end - counter.start == 1 ? r[1]
                        : base != null && old.startsWith(base) ? r[1] + old.substring(base.length()) : old;
                rubies.set(ci, new Furigana.Ruby(counter.start, counter.end, now));
            }
        }
        if (added) rubies.sort((x, y) -> x.start - y.start);
    }

    private static boolean threeDigits(String s, int from) {
        if (from + 3 > s.length()) return false;
        for (int k = from; k < from + 3; k++) if (!Kana.isWideDigit(s.charAt(k))) return false;
        return from + 3 == s.length() || !Kana.isWideDigit(s.charAt(from + 3));
    }

    private static String baseOf(char counter) {
        if (K.containsKey(counter)) return K.get(counter);
        if (H.containsKey(counter)) return H.get(counter)[0];
        if (counter == '日') return "にち";
        return null;
    }

    /** 数字串 + 紧跟的字 → {数字读音, 量词读音（不用改时为 null）} */
    static String[] read(String digits, char next) {
        int dot = digits.indexOf('.');
        if (dot >= 0) { // 小数：整数部分 + てん + 小数部分逐位读；后面的量词按词典读
            String ip = digits.substring(0, dot);
            String head = ip.isEmpty() || ip.equals("0") ? "れい" : read(ip, (char) 0)[0];
            if (head.endsWith("いち")) head = head.substring(0, head.length() - 2) + "いっ";
            else if (head.endsWith("はち")) head = head.substring(0, head.length() - 2) + "はっ";
            else if (head.endsWith("じゅう")) head = head.substring(0, head.length() - 3) + "じゅっ";
            StringBuilder b = new StringBuilder(head).append("てん");
            for (char c : digits.substring(dot + 1).toCharArray()) b.append(c == '0' ? "ぜろ" : D[c - '0']);
            return new String[]{b.toString(), null};
        }
        if (digits.length() > 1 && digits.charAt(0) == '0' || digits.length() > 16) {
            StringBuilder b = new StringBuilder(); // ００７：逐位读
            for (char c : digits.toCharArray()) b.append(c == '0' ? "ぜろ" : D[c - '0']);
            return new String[]{b.toString(), null};
        }
        long v = Long.parseLong(digits);
        if (v == 0) return new String[]{"ぜろ", null};
        String num = value(v);
        int last = (int) (v % 10);

        // 和语数法：１つ ひとつ … ９つ ここのつ
        if (next == 'つ' && v >= 1 && v <= 9)
            return new String[]{new String[]{null, "ひと", "ふた", "みっ", "よっ", "いつ", "むっ", "なな", "やっ", "ここの"}[(int) v], null};
        // 日期：２日 ふつか … １０日 とおか、２０日 はつか、１４日 じゅうよっか
        if (next == '日') {
            String[] day = {null, null, "ふつ", "みっ", "よっ", "いつ", "むい", "なの", "よう", "ここの"};
            if (v >= 2 && v <= 9) return new String[]{day[(int) v], "か"};
            if (v == 10) return new String[]{"とお", "か"};
            if (v == 20) return new String[]{"はつ", "か"};
            if (last == 4 && v < 100) return new String[]{num.substring(0, num.length() - 2) + "よっ", "か"};
            return new String[]{num, "にち"};
        }
        // 个位 4/7/9 的特殊读法
        if (last == 4 || last == 7 || last == 9) {
            String tail = D[last];
            String head = num.substring(0, num.length() - tail.length());
            String alt = null;
            switch (next) {
                case '月': alt = last == 4 ? "し" : last == 7 ? "しち" : "く"; break;
                case '時': alt = last == 4 ? "よ" : last == 7 ? "しち" : "く"; break;
                case '人': case '年': case '円': if (last == 4) alt = "よ"; break;
                case '分': if (last == 4) return new String[]{num, "ぷん"}; break;
                default: break;
            }
            if (alt != null) return new String[]{head + alt, null};
        }
        // 促音：いち/はち/じゅう 在 k/s/t/は行 量词前，ろく/ひゃく 只在 k/は行 前
        boolean kCounter = K.containsKey(next), hCounter = H.containsKey(next);
        if (kCounter || hCounter) {
            String base = kCounter ? K.get(next) : H.get(next)[0];
            char b0 = Kana.toRomaji(base).charAt(0);
            boolean kRow = b0 == 'k' || hCounter;
            String sok = null;
            if (num.endsWith("いち")) sok = num.substring(0, num.length() - 2) + "いっ";
            else if (num.endsWith("はち")) sok = num.substring(0, num.length() - 2) + "はっ";
            else if (num.endsWith("じゅう")) sok = num.substring(0, num.length() - 3) + "じゅっ";
            else if (kRow && num.endsWith("ろく")) sok = num.substring(0, num.length() - 2) + "ろっ";
            else if (kRow && num.endsWith("ひゃく")) sok = num.substring(0, num.length() - 3) + "ひゃっ";
            if (sok != null) return new String[]{sok, hCounter ? H.get(next)[2] : base};
            if (num.endsWith("ん") && !num.endsWith("よん")) { // さん、せん、まん（４本 是 よんほん，不变浊）
                if (hCounter) return new String[]{num, H.get(next)[1]};
                if (K_AFTER_N.containsKey(next)) return new String[]{num, K_AFTER_N.get(next)};
            }
            return new String[]{num, base};
        }
        return new String[]{num, null};
    }

    /** 数值的读音（不带量词）。 */
    static String value(long v) {
        String[] units = {"", "まん", "おく", "ちょう"};
        StringBuilder out = new StringBuilder();
        for (int u = 3; u >= 0; u--) {
            long p = 1;
            for (int k = 0; k < u; k++) p *= 10000;
            int g = (int) (v / p % 10000);
            if (g == 0) continue;
            if (u == 0) out.append(group(g));
            else if (g == 1) out.append(u == 3 ? "いっ" : "いち").append(units[u]);
            else {
                String gr = group(g);
                // 兆 前的促音：はっちょう、じゅっちょう
                if (u == 3 && gr.endsWith("はち")) gr = gr.substring(0, gr.length() - 2) + "はっ";
                if (u == 3 && gr.endsWith("じゅう")) gr = gr.substring(0, gr.length() - 3) + "じゅっ";
                out.append(gr).append(units[u]);
            }
        }
        return out.toString();
    }

    /** 1～9999 */
    private static String group(int n) {
        StringBuilder b = new StringBuilder();
        int t = n / 1000, h = n / 100 % 10, te = n / 10 % 10, o = n % 10;
        if (t == 1) b.append("せん");
        else if (t == 3) b.append("さんぜん");
        else if (t == 8) b.append("はっせん");
        else if (t > 0) b.append(D[t]).append("せん");
        if (h == 1) b.append("ひゃく");
        else if (h == 3) b.append("さんびゃく");
        else if (h == 6) b.append("ろっぴゃく");
        else if (h == 8) b.append("はっぴゃく");
        else if (h > 0) b.append(D[h]).append("ひゃく");
        if (te == 1) b.append("じゅう");
        else if (te > 0) b.append(D[te]).append("じゅう");
        b.append(D[o]);
        return b.toString();
    }
}
