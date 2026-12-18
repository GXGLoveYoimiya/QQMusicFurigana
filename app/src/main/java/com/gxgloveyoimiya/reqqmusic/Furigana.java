package com.gxgloveyoimiya.reqqmusic;

import com.atilika.kuromoji.unidic.Token;
import com.atilika.kuromoji.unidic.Tokenizer;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 振假名引擎：Kuromoji(IPADIC) 结合上下文分词得到读音，再拆出送り仮名，
 * 只给汉字部分标注。若有该歌曲的罗马音歌词，则用它校正汉字读音（得到歌手实际唱法）。
 */
public final class Furigana {

    /** 一段注音：text[start,end) 上方标注 reading（平假名）。 */
    public static final class Ruby {
        public final int start, end;
        public final String reading;
        /** 合并成一个词的注音原来的各段（折行把词切开时退回用各段）；没合并过为 null。 */
        public final List<Ruby> parts;

        Ruby(int start, int end, String reading) {
            this(start, end, reading, null);
        }

        Ruby(int start, int end, String reading, List<Ruby> parts) {
            this.start = start;
            this.end = end;
            this.reading = reading;
            this.parts = parts;
        }

        @Override
        public String toString() {
            return start + "-" + end + ":" + reading;
        }
    }

    private static volatile Tokenizer tokenizer;
    /** 罗马音整句对不上的次数（只在后台单线程里用，供日志统计）。 */
    static int romaMismatch;

    private Furigana() {}

    /** 模块 APK 路径（由 Hook.initZygote 设置），类加载器读不到资源时直接从 APK 里读。 */
    public static volatile String modulePath;
    private static java.util.zip.ZipFile apk;

    static synchronized InputStream open(String path) throws java.io.IOException {
        InputStream in = Furigana.class.getClassLoader().getResourceAsStream(path);
        if (in != null) return new java.io.BufferedInputStream(in);
        if (apk == null) {
            if (modulePath == null) throw new java.io.IOException("找不到资源且没有模块路径: " + path + " loader=" + Furigana.class.getClassLoader());
            apk = new java.util.zip.ZipFile(modulePath);
        }
        java.util.zip.ZipEntry e = apk.getEntry(path);
        if (e == null) throw new java.io.IOException("APK 里没有 " + path + " (" + modulePath + ")");
        return new java.io.BufferedInputStream(apk.getInputStream(e));
    }

    public static Tokenizer tokenizer() {
        Tokenizer t = tokenizer;
        if (t == null) {
            synchronized (Furigana.class) {
                t = tokenizer;
                if (t == null) {
                    // 不能用子类：loadDictionaries 按 getClass() 所在的包找词典
                    Tokenizer.Builder b = new Tokenizer.Builder();
                    tokenizer = t = b.build();
                }
            }
        }
        return t;
    }

    /** 歌词里偏好的读法（有罗马音时仍会按罗马音校正）。表：resources 里的 override.txt，每行“词=读音”。 */
    static final java.util.Map<String, String> OVERRIDE = new java.util.HashMap<>();

    static {
        try (InputStream in = open("com/gxgloveyoimiya/reqqmusic/override.txt")) {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            for (String l; (l = r.readLine()) != null; ) {
                int eq = l.indexOf('=');
                if (eq > 0 && !l.startsWith("#")) OVERRIDE.put(l.substring(0, eq).trim(), Kana.toHiragana(l.substring(eq + 1).trim()));
            }
        } catch (Exception ignored) {
        }
    }

    // ---------- 词表（JMdict：全是汉字、两个字以上的词及读音），用来判断相邻的名词是不是一个复合词 ----------
    /** 整个词表（每行“词\t读音”，按词排序）和每行的起点；不拆成 Map，省内存 */
    private static volatile String words;
    private static volatile int[] wordAt;

    /** 词表里这个词的读音（平假名）；不是词表里的词返回 null。 */
    static String wordReading(String w) {
        String all = words;
        int[] at = wordAt;
        if (all == null) {
            synchronized (Furigana.class) {
                if (words == null) {
                    StringBuilder b = new StringBuilder();
                    try (InputStream in = open("com/gxgloveyoimiya/reqqmusic/words.txt")) {
                        java.io.Reader r = new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8);
                        char[] buf = new char[8192];
                        for (int n; (n = r.read(buf)) > 0; ) b.append(buf, 0, n);
                    } catch (Exception e) {
                        b.setLength(0);
                    }
                    int lines = 0;
                    for (int i = 0; i < b.length(); i++) if (b.charAt(i) == '\n') lines++;
                    int[] a = new int[lines];
                    for (int i = 0, k = 0, start = 0; i < b.length(); i++)
                        if (b.charAt(i) == '\n') { a[k++] = start; start = i + 1; }
                    wordAt = a;
                    words = b.toString();
                }
                all = words;
                at = wordAt;
            }
        }
        int lo = 0, hi = at.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1, st = at[mid], tab = all.indexOf('\t', st);
            int c = compare(all, st, tab, w);
            if (c == 0) {
                int e = all.indexOf('\n', tab);
                if (e > tab + 1 && all.charAt(e - 1) == '\r') e--; // 词表万一被转成 CRLF
                return all.substring(tab + 1, e);
            }
            if (c < 0) lo = mid + 1; else hi = mid - 1;
        }
        return null;
    }

    /** all[from,to) 与 w 按字符比较（词表按 Unicode 码位排序，全是 BMP 汉字，和 String.compareTo 一致） */
    private static int compare(String all, int from, int to, String w) {
        int n = Math.min(to - from, w.length());
        for (int i = 0; i < n; i++) {
            int d = all.charAt(from + i) - w.charAt(i);
            if (d != 0) return d;
        }
        return (to - from) - w.length();
    }

    /**
     * 整词读音 d 和逐段拼出的读音只在某一段里不同（连浊 こと→ごと、促音 いち→いっ、小 しょう→こ）才采用；
     * 好几段都不一样多半是同形的别的词（二度 にど／ふたたび），不用。
     */
    static boolean onePartDiffers(Ruby r, String d) {
        String a = r.reading;
        if (r.parts == null) return false;
        int pre = 0, max = Math.min(a.length(), d.length());
        while (pre < max && a.charAt(pre) == d.charAt(pre)) pre++;
        int suf = 0;
        while (suf < max - pre && a.charAt(a.length() - 1 - suf) == d.charAt(d.length() - 1 - suf)) suf++;
        int from = pre, to = a.length() - suf; // a 里不同的部分 [from, to)
        int at = 0, first = -1, last = -1;
        for (int k = 0; k < r.parts.size(); k++) {
            int len = r.parts.get(k).reading.length();
            if (first < 0 && from < at + len) first = k;
            if (to - 1 < at + len && last < 0) last = k;
            at += len;
        }
        if (at != a.length()) return false;
        if (to <= from) return true; // 只是多出几个假名（插入在一处）
        return first >= 0 && first == last;
    }

    // ---------- 艺人名单（日文维基百科：歌手/声优/作词作曲/乐队等词条名及其读音） ----------
    private static volatile java.util.Map<String, String> names;
    private static volatile int nameMax;

    static java.util.Map<String, String> names() {
        java.util.Map<String, String> m = names;
        if (m != null) return m;
        synchronized (Furigana.class) {
            if (names != null) return names;
            m = new java.util.concurrent.ConcurrentHashMap<>();
            int max = 0;
            try (InputStream in = open("com/gxgloveyoimiya/reqqmusic/names.txt")) {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
                for (String l; (l = r.readLine()) != null; ) {
                    int t = l.indexOf('\t');
                    if (t <= 0) continue;
                    m.put(l.substring(0, t), l.substring(t + 1)); // 值：“带空格的写法\t带空格的读音”
                    max = Math.max(max, t);
                }
            } catch (Exception ignored) {
            }
            nameMax = max;
            return names = m;
        }
    }

    /** 加入一个现场查到的名字（key 不含空格；value 同名单格式：“带空格的写法\t带空格的读音”）。 */
    public static void addName(String key, String value) {
        names().put(key, value);
        synchronized (Furigana.class) {
            nameMax = Math.max(nameMax, key.length());
        }
    }

    public static boolean knowsName(String key) {
        return names().containsKey(key);
    }

    /** 在 [from,to) 里按名单找人名（最长匹配），返回这些名字里汉字部分的注音；spans 收集每个名字的范围。 */
    public static List<Ruby> nameRubies(String line, int from, int to, List<int[]> spans) {
        java.util.Map<String, String> m = names();
        List<Ruby> out = new ArrayList<>();
        int i = from;
        while (i < to) {
            int hit = 0;
            for (int len = Math.min(nameMax, to - i); len >= 2; len--) {
                String sub = line.substring(i, i + len);
                if (Kana.hasKanji(sub) && m.containsKey(sub)) {
                    // 名字前后紧挨着汉字时可能只是长词的一部分，不算
                    boolean glued = (i > 0 && Kana.isKanji(line.charAt(i - 1))) || (i + len < line.length() && Kana.isKanji(line.charAt(i + len)));
                    if (glued) continue;
                    String[] v = m.get(sub).split("\t");
                    String[] sp = v[0].split(" "), rp = v.length > 1 ? v[1].split(" ") : new String[]{v[0]};
                    if (v.length > 1 && sp.length == rp.length) {
                        // 姓、名分开对齐：米津 玄師 / よねづ けんし
                        int o = i;
                        for (int q = 0; q < sp.length; q++) {
                            split(sp[q], Kana.toHiragana(rp[q]), o, out);
                            o += sp[q].length();
                        }
                    } else split(sub, Kana.toHiragana(String.join("", rp)), i, out);
                    if (spans != null) spans.add(new int[]{i, i + len});
                    hit = len;
                    break;
                }
            }
            i += hit > 0 ? hit : 1;
        }
        return out;
    }

    /**
     * 署名行的注音：人名按艺人名单（含联网查到的）标。名单里没有、但和假名连着写的单个汉字（黒うさP 的 黒）
     * 单独按词典读：这类名字是普通词拼成的，分词器整体切会切错（黒う → くろい）。全是汉字的名字不猜，等联网查。
     */
    static List<Ruby> creditRubies(String line) {
        List<Ruby> out = nameRubies(line, 0, line.length(), null);
        int c = Math.max(line.indexOf(':'), line.indexOf('：'));
        for (int i = c + 1; i < line.length(); i++) {
            if (!Kana.isKanji(line.charAt(i))) continue;
            boolean prevK = i > 0 && Kana.isKanji(line.charAt(i - 1)), nextK = i + 1 < line.length() && Kana.isKanji(line.charAt(i + 1));
            boolean nearKana = (i > 0 && Kana.isKana(line.charAt(i - 1))) || (i + 1 < line.length() && Kana.isKana(line.charAt(i + 1)));
            if (prevK || nextK || !nearKana) continue;
            boolean covered = false;
            for (Ruby r : out) if (r.start <= i && r.end > i) covered = true;
            if (covered) continue;
            List<Token> ts = tokenizer().tokenize(String.valueOf(line.charAt(i)));
            String rd = ts.size() == 1 ? reading(ts.get(0)) : null;
            if (rd != null && !rd.isEmpty() && !rd.equals("*")) out.add(new Ruby(i, i + 1, Kana.toHiragana(rd)));
        }
        out.sort((x, y) -> Integer.compare(x.start, y.start));
        return out;
    }

    /** 用完释放词典（UniDic 约占 150MB），下次用时重新加载。 */
    public static synchronized void release() {
        tokenizer = null;
    }

    /**
     * 词的假名读音。UniDic 的“发音”用长音符（キョー），“词元读音”是原形（ワラウ）：
     * 没活用的词直接用词元读音；活用的词用发音，其中的长音符按词元读音对应位置还原。
     */
    static String reading(Token t) {
        String pron = t.getPronunciation();
        String lemma = t.getLemmaReadingForm();
        if (pron == null || pron.equals("*") || pron.isEmpty()) return null;
        if (lemma == null || lemma.equals("*")) lemma = "";
        // 原形本身（飛べる 的词元是 飛ぶ，不能用）。但词元读音只是发音的开头一截时不用：
        // 三日 的“三”词元读音是 ミ（三つ 的词根），实际读 ミッ
        if (t.getSurface().equals(t.getLemma()) && !lemma.isEmpty()
                && !(pron.length() > lemma.length() && pron.startsWith(lemma))) return lemma;
        // “发音”按实际音写，づ/ぢ 写成 ズ/ジ（気づく → キズク）；词元读音里是 ヅ/ヂ 的位置改回来
        StringBuilder z = new StringBuilder(pron);
        for (int i = 0; i < z.length() && i < lemma.length(); i++) {
            if (z.charAt(i) == 'ズ' && lemma.charAt(i) == 'ヅ') z.setCharAt(i, 'ヅ');
            else if (z.charAt(i) == 'ジ' && lemma.charAt(i) == 'ヂ') z.setCharAt(i, 'ヂ');
        }
        pron = z.toString();
        if (pron.indexOf('ー') < 0) return pron;
        StringBuilder b = new StringBuilder(pron);
        // 先看词面：活用词尾/送假名（響い → ヒビー、言い → イー、遠ざけよう → トーザケヨー）从末尾对齐，
        // 词面上是假名的位置直接用词面的假名。必须在套词元读音之前，否则会被原形的假名顶掉（響い 成了 ヒビク）
        String sf = t.getSurface();
        int tail = b.length();
        for (int i = sf.length() - 1, j = b.length() - 1; i >= 0 && j >= 0 && Kana.isKana(sf.charAt(i)); i--, j--) {
            char k = Kana.toKatakana(sf.charAt(i));
            if (b.charAt(j) == 'ー' && k != 'ー') b.setCharAt(j, k);
            tail = j;
        }
        // 剩下的长音符在汉字读音里（遠 トー → トオ、映 エー → エイ）：按词元读音对应位置还原
        for (int i = 0; i < tail; i++)
            if (b.charAt(i) == 'ー' && i < lemma.length() && lemma.charAt(i) != 'ー') b.setCharAt(i, lemma.charAt(i));
        return b.toString();
    }

    /**
     * 作词/作曲等署名行（“词：xxx”“作曲 : xxx”“制作人 Producer：xxx”“出品 Produced by：xxx”）：
     * 冒号前是一小段没有假名的标签（中文职务后面常跟英文，所以放宽到 24 个字），且不全是数字（12:30 是时间）。
     */
    static boolean isCredit(String line) {
        int i = -1;
        for (int k = 0; k < Math.min(line.length(), 25); k++) {
            char c = line.charAt(k);
            if (c == ':' || c == '：') { i = k; break; }
        }
        if (i <= 0 || Kana.looksJapanese(line.substring(0, i))) return false;
        boolean label = false;
        for (int k = 0; k < i; k++) {
            char c = line.charAt(k);
            if ("、。，！？!?「」『』".indexOf(c) >= 0) return false; // 标签里不会有句读，有的是句子
            if (!Character.isDigit(c) && !Character.isWhitespace(c)) label = true;
        }
        return label;
    }

    /** 给一行歌词标注；romaji 为同一行的罗马音（没有则传 null）。不是日文时返回空列表。 */
    public static List<Ruby> annotate(String line, String romaji) {
        return annotate(line, romaji, false);
    }

    /** japaneseSong：整首已判定为日文歌时，没有假名的纯汉字行也照样标。 */
    public static List<Ruby> annotate(String line, String romaji, boolean japaneseSong) {
        if (line == null || line.isEmpty() || !Kana.hasRubyTarget(line)) return Collections.emptyList();
        line = Kana.widenDigits(line); // 1人 → １人：逐字替换，注音位置不变
        if (isCredit(line)) return creditRubies(line); // 作词作曲行：只标人名
        if (!japaneseSong && !Kana.looksJapanese(line)) return Collections.emptyList();
        List<Ruby> rubies = new ArrayList<>();
        List<Token> tokens = tokenizer().tokenize(line);
        boolean handakuNext = false;
        for (int ti = 0; ti < tokens.size(); ti++) {
            Token t = tokens.get(ti);
            String surface = t.getSurface();
            if (!Kana.hasKanji(surface)) continue;
            String reading = OVERRIDE.containsKey(surface) ? OVERRIDE.get(surface) : contextReading(tokens, ti, reading(t));
            if (reading == null || reading.equals("*") || reading.isEmpty()) {
                // 词典里没有读音的字（随 に → まにまに）：有罗马音时先占个空位，让罗马音对齐时把读音补出来；
                // 对不上就在下面去掉，照旧不标
                if (romaji != null && allKanji(surface)) rubies.add(new Ruby(t.getPosition(), t.getPosition() + surface.length(), ""));
                continue;
            }
            if (handakuNext) { reading = handaku(reading); handakuNext = false; }
            String so = sokuon(tokens, ti, reading);
            if (!so.equals(reading)) {
                // 促音后面的 は行 变半浊音：一歩 いっぽ、六本 ろっぽん、八百 はっぴゃく
                String nr = reading(tokens.get(ti + 1));
                handakuNext = nr != null && !nr.isEmpty() && "ハヒフヘホ".indexOf(nr.charAt(0)) >= 0;
                reading = so;
            }
            split(surface, Kana.toHiragana(reading), t.getPosition(), rubies);
        }
        Numbers.annotate(line, rubies); // 数字（１００回、２０２３年、４月；半角已换成全角）
        // 跨几个词的固定读法（三日月、世界中…）：词典会拆开逐个读错，整体替换
        List<int[]> fixedSpans = applyPhrases(line, rubies);
        if (romaji != null && !rubies.isEmpty()) {
            try {
                List<Ruby> fixed = correct(line, rubies, tokens, romaji);
                if (fixed != null) {
                    fixed.removeIf(r -> r.reading.isEmpty());
                    return byWord(fixed, tokens, line); // 整行和罗马音对上：每段读音都经过罗马音确认
                }
            } catch (Throwable ignored) {
            }
        }
        rubies.removeIf(r -> r.reading.isEmpty()); // 罗马音没补上的空位
        // 没有罗马音可核对时，分词“拼凑”出来的读音不可信（多是词典里没有的人名/生僻词），宁可不标：
        // 但若这段正好是艺人名单里的名字，就按名单里的实际读音标。
        List<int[]> bad = unreliableRuns(line, tokens);
        for (int[] f : fixedSpans) bad.removeIf(b -> f[0] <= b[0] && f[1] >= b[1]); // 固定读法覆盖的段是可信的
        if (bad.isEmpty()) return compounds(line, byWord(rubies, tokens, line));
        List<Ruby> out = new ArrayList<>();
        for (Ruby r : rubies) {
            boolean drop = false;
            for (int[] b : bad) if (r.start < b[1] && r.end > b[0]) { drop = true; break; }
            if (!drop) out.add(r);
        }
        List<int[]> named = new ArrayList<>();
        List<Ruby> nr = nameRubies(line, 0, line.length(), named);
        for (int k = 0; k < named.size(); k++) {
            int[] n = named.get(k);
            boolean covers = false;
            for (int[] b : bad) if (n[0] <= b[0] && n[1] >= b[1]) covers = true;
            if (!covers) continue;
            out.removeIf(r -> r.start < n[1] && r.end > n[0]);
            for (Ruby r : nr) if (r.start >= n[0] && r.end <= n[1]) out.add(r);
        }
        // 名单里也没有的不可信段：记下来，交给后台去词典网站查（查到后整句重算）
        for (int[] b : bad) {
            boolean got = false;
            for (int[] n : named) if (n[0] <= b[0] && n[1] >= b[1]) got = true;
            if (!got && b[1] - b[0] >= 2 && b[1] - b[0] <= 8) pendingWords.get().add(line.substring(b[0], b[1]));
        }
        out.sort((a, b) -> a.start - b.start);
        return compounds(line, byWord(out, tokens, line));
    }

    /**
     * 复合词的读音：词典按小段读，不管复合词里的连浊、促音（心配事 しんぱい+こと、影法師 かげ+ほうし、一世一代 いち+せい…）。
     * 没有罗马音可核对时，查过整词读音的直接用；没查过、又可能读错的（后半段 か/さ/た/は 行开头会连浊，或含单字段），
     * 记下来交给后台去コトバンク查（查到后整句重算，以后也直接用）。
     */
    static List<Ruby> compounds(String line, List<Ruby> rubies) {
        List<Ruby> out = null;
        for (int i = 0; i < rubies.size(); i++) {
            Ruby r = rubies.get(i);
            if (r.parts == null) continue;
            String w = line.substring(r.start, r.end);
            boolean kanjiOnly = true;
            for (char c : w.toCharArray()) if (!Kana.isKanji(c)) kanjiOnly = false;
            if (!kanjiOnly) continue; // 数字＋量词按数字规则读
            String d = wordReading(w);
            if (d != null) { // 词表里的复合词：用整词读音（影法師 かげぼうし、夢見心地 ゆめみごこち）
                if (!d.equals(r.reading) && onePartDiffers(r, d)) {
                    if (out == null) out = new ArrayList<>(rubies);
                    out.set(i, new Ruby(r.start, r.end, d, r.parts));
                }
                continue;
            }
            String v = names().get(w);
            if (v != null) {
                String rd = Kana.toHiragana(v.substring(v.indexOf('	') + 1).replace(" ", ""));
                // 查到的读音和小段拼出来的长度差不多才用（防止查到同形的别的词）
                if (Math.abs(rd.length() - r.reading.length()) <= 2 && !rd.equals(r.reading)) {
                    if (out == null) out = new ArrayList<>(rubies);
                    out.set(i, new Ruby(r.start, r.end, rd, r.parts));
                }
                continue;
            }
            boolean doubtful = false;
            for (int k = 0; k < r.parts.size(); k++) {
                Ruby p = r.parts.get(k);
                if (p.end - p.start == 1 || k > 0 && "かきくけこさしすせそたちつてとはひふへほ".indexOf(p.reading.charAt(0)) >= 0) doubtful = true;
            }
            if (doubtful && w.length() <= 8) pendingWords.get().add(w);
        }
        return out == null ? rubies : out;
    }

    /**
     * 按日文注音的习惯，一个词标一个整体读音：词典按最短单位切词（不+器用、影+法師、一+世+一+代、１+０+回+目），
     * 紧挨着的几段若同属一个复合词（接头辞＋词、词＋接尾辞、数字＋量词，以及合起来是词表里的词的名词＋名词），合成一段；
     * 不同的词（涙｜溢れ、全部｜君、時折｜負け、明日｜世界）仍各标各的。
     */
    static List<Ruby> byWord(List<Ruby> rubies, List<Token> tokens, String line) {
        if (rubies.size() < 2) return rubies;
        // 先把一定是一个词的（接头辞/接尾辞、数字＋量词）合成单元；单元之间记下是不是“名词＋名词”
        List<List<Ruby>> units = new ArrayList<>();
        List<Boolean> nounNoun = new ArrayList<>(); // nounNoun[k]：单元 k 和 k+1 紧挨着、是名词＋名词
        for (Ruby r : rubies) {
            if (!units.isEmpty()) {
                List<Ruby> u = units.get(units.size() - 1);
                Ruby p = u.get(u.size() - 1);
                int link = p.end == r.start ? link(tokenAt(tokens, p.end - 1), tokenAt(tokens, r.start), line) : 0;
                if (link == 2) { u.add(r); continue; }
                nounNoun.add(link == 1);
            }
            List<Ruby> u = new ArrayList<>();
            u.add(r);
            units.add(u);
        }
        // 名词＋名词：合起来是词表里的一个词才算复合词（自己嫌悪、影法師），取最长的；
        // 否则是两个词（明日｜世界、今｜永遠），各标各的
        List<Ruby> out = new ArrayList<>();
        for (int i = 0; i < units.size(); ) {
            int j = i;
            for (int m = i + 1; m < units.size() && nounNoun.get(m - 1); m++) {
                List<Ruby> um = units.get(m);
                if (wordReading(line.substring(units.get(i).get(0).start, um.get(um.size() - 1).end)) != null) j = m;
            }
            List<Ruby> run = new ArrayList<>();
            for (int k = i; k <= j; k++) run.addAll(units.get(k));
            out.add(join(run));
            i = j + 1;
        }
        return out;
    }

    private static Ruby join(List<Ruby> run) {
        if (run.size() == 1) return run.get(0);
        StringBuilder b = new StringBuilder();
        List<Ruby> parts = new ArrayList<>();
        for (Ruby r : run) {
            b.append(r.reading);
            if (r.parts != null) parts.addAll(r.parts);
            else parts.add(r);
        }
        return new Ruby(run.get(0).start, run.get(run.size() - 1).end, b.toString(), parts);
    }

    private static Token tokenAt(List<Token> tokens, int pos) {
        for (Token t : tokens) if (t.getPosition() <= pos && pos < t.getPosition() + t.getSurface().length()) return t;
        return null;
    }

    /** a、b 两个相邻的词的关系：0 是两个词；1 名词＋名词（是不是复合词要查词表）；2 一定是一个词。 */
    private static int link(Token a, Token b, String line) {
        if (a == null || b == null) return 0;
        if (a == b) return 2;
        // 后一个词带送假名（自分｜磨き、この先｜幸せ）：是另一个词，分开标
        for (char c : b.getSurface().toCharArray()) if (!Kana.isKanji(c) && !Kana.isWideDigit(c)) return 0;
        // 名词后面的 君 在歌词里是“你”（全部｜君），不是称呼后缀 くん
        if (b.getSurface().equals("君") && !"人名".equals(a.getPartOfSpeechLevel3())) return 0;
        String a1 = a.getPartOfSpeechLevel1(), b1 = b.getPartOfSpeechLevel1();
        if ("接頭辞".equals(a1) || "接尾辞".equals(b1)) return 2;
        boolean aNum = "数詞".equals(a.getPartOfSpeechLevel2()) || Kana.isWideDigit(a.getSurface().charAt(0));
        boolean bNum = "数詞".equals(b.getPartOfSpeechLevel2()) || Kana.isWideDigit(b.getSurface().charAt(0));
        if (aNum && (bNum || String.valueOf(b.getPartOfSpeechLevel3()).contains("助数詞"))) return 2;
        if (bNum) { // 数词后面紧跟假名是“数数”的另一个词（二人｜一つ）；一世一代 这种仍是一个词
            int e = b.getPosition() + b.getSurface().length();
            if (e < line.length() && Kana.isKana(line.charAt(e))) return 0;
            // 后面还接着汉字：四字熟语的后半（一世｜一代、三日｜三晩）
            if (e < line.length() && Kana.isKanji(line.charAt(e)) && ("名詞".equals(a1) || "接尾辞".equals(a1))) return 2;
        }
        // 名词＋名词（影＋法師、自問＋自答）；代名词（君、僕）是单独的词
        return "名詞".equals(a1) && "名詞".equals(b1) ? 1 : 0;
    }

    /**
     * 按前后文修正词典选错的读音（UniDic 对接尾辞常给一个固定读法）：
     * 名词＋人 → じん（日本人、宇宙人；数词＋人 仍是 にん：三人、何人）；〜曜＋日 → び（金曜日）。
     */
    static String contextReading(List<Token> tokens, int i, String reading) {
        if (reading == null) return null;
        Token t = tokens.get(i);
        Token prev = i > 0 ? tokens.get(i - 1) : null;
        String s = t.getSurface();
        if (prev == null || prev.getPosition() + prev.getSurface().length() != t.getPosition()) return reading;
        if (s.equals("人") && reading.equals("ニン") && "接尾辞".equals(t.getPartOfSpeechLevel1())
                && !"数詞".equals(prev.getPartOfSpeechLevel2()))
            return "ジン";
        if (s.equals("日") && reading.equals("ヒ") && prev.getSurface().endsWith("曜")) return "ビ";
        // 词典把 名词＋君 当成称呼后缀 くん；歌词里几乎都是“你”（全部君を → ぜんぶ きみ），人名后面才是 くん
        if (s.equals("君") && reading.equals("クン") && !"人名".equals(prev.getPartOfSpeechLevel3())) return "キミ";
        // 代词＋等：僕等 ぼくら、君等 きみら（词典读 とう）
        if (s.equals("等") && "代名詞".equals(prev.getPartOfSpeechLevel1())) return "ラ";
        return reading;
    }

    /**
     * 数字的促音化：一 イチ、六 ロク、八 ハチ、百 ヒャク 后面紧跟 カ/サ/タ/は 行开头的量词或名词时，
     * 最后一拍变成 ッ（第六感 ダイロッカン、六回 ロッカイ、八歳 ハッサイ、百回 ヒャッカイ、一歩 イッポ）。
     * 只对这四个数字做：别的字会不会促音化是逐词不同的（億回 オクカイ、角形 カクケイ），这类交给词典整词收录。
     * 是否会促音化以 UniDic 第 16 项（ク促/チ促）为准，所以 一人 ひとり 这类和语读法不受影响。
     */
    static String sokuon(List<Token> tokens, int i, String reading) {
        if (reading == null || reading.length() < 2 || i + 1 >= tokens.size()) return reading;
        Token t = tokens.get(i), n = tokens.get(i + 1);
        if (!"数詞".equals(t.getPartOfSpeechLevel2()) || "一六八百".indexOf(t.getSurface()) < 0 || t.getSurface().length() != 1) return reading;
        String[] f = t.getAllFeaturesArray();
        if (f.length < 16 || f[15] == null || !f[15].endsWith("促")) return reading;
        char last = reading.charAt(reading.length() - 1);
        if (f[15].charAt(0) != last) return reading;
        if (n.getPosition() != t.getPosition() + t.getSurface().length() || !allKanji(n.getSurface())) return reading;
        String p1 = n.getPartOfSpeechLevel1();
        if (!("名詞".equals(p1) || "接尾辞".equals(p1))) return reading;
        // 后面是数字（六百、八千）：六百 ろっぴゃく、八百 はっぴゃく 会促音化，八千 はっせん 也会；万/億 不会
        if ("数詞".equals(n.getPartOfSpeechLevel2()) && "百千".indexOf(n.getSurface().charAt(0)) < 0) return reading;
        String nr = reading(n);
        if (nr == null || nr.isEmpty() || "カキクケコサシスセソタチツテトハヒフヘホパピプペポ".indexOf(nr.charAt(0)) < 0) return reading;
        // 八 只在 カ/サ/タ/は 行前促音化；一 六 百 同
        return reading.substring(0, reading.length() - 1) + "ッ";
    }

    /** は行 → ぱ行（促音后） */
    static String handaku(String reading) {
        if (reading == null || reading.isEmpty()) return reading;
        int k = "ハヒフヘホ".indexOf(reading.charAt(0));
        return k < 0 ? reading : "パピプペポ".charAt(k) + reading.substring(1);
    }

    /** 把 override.txt 里多字的固定读法套到整行上；返回被套用的范围。 */
    static List<int[]> applyPhrases(String line, List<Ruby> rubies) {
        List<int[]> spans = new ArrayList<>();
        for (java.util.Map.Entry<String, String> e : OVERRIDE.entrySet()) {
            String k = e.getKey();
            if (k.length() < 2) continue;
            for (int at = line.indexOf(k); at >= 0; at = line.indexOf(k, at + k.length())) {
                // 前后紧挨着汉字时可能是更长的词的一部分，不套
                if (at > 0 && Kana.isKanji(line.charAt(at - 1)) || at + k.length() < line.length() && Kana.isKanji(line.charAt(at + k.length()))) continue;
                final int a = at, b = at + k.length();
                rubies.removeIf(r -> r.start < b && r.end > a);
                split(k, e.getValue(), a, rubies);
                spans.add(new int[]{a, b});
            }
        }
        if (!spans.isEmpty()) rubies.sort((x, y) -> x.start - y.start);
        return spans;
    }

    /** 词典读不准、等着上网查的词（汉字段）。每个线程各记各的，免得后台重算时把正在处理的下一首歌的记录清掉。 */
    public static final ThreadLocal<java.util.Set<String>> pendingWords = ThreadLocal.withInitial(java.util.LinkedHashSet::new);

    /**
     * 找出读音不可信的连续汉字段：一段连着的汉字被拆成了好几个全是汉字的词，其中有单个汉字的词
     * （例：幾田→幾+田(デン)、結月→結(ケツ)+月(ガツ)、米津玄師→米津+玄+師），
     * 说明词典不认识这个词，只能一个字一个字地硬读。数字＋量词（一度、二人、三回）除外。
     */
    static List<int[]> unreliableRuns(String line, List<Token> tokens) {
        List<int[]> out = new ArrayList<>();
        int i = 0;
        while (i < tokens.size()) {
            if (!allKanji(tokens.get(i).getSurface())) { i++; continue; }
            int j = i;
            while (j + 1 < tokens.size() && allKanji(tokens.get(j + 1).getSurface())) j++;
            if (j > i) {
                boolean single = false, numberCounter = true;
                // 紧跟在全角数字后面（１００回目、１億年）：这段是量词/数词，不是不认识的词
                int p0 = tokens.get(i).getPosition();
                boolean afterDigit = p0 > 0 && Kana.isWideDigit(line.charAt(p0 - 1));
                for (int k = i; k <= j; k++) {
                    Token t = tokens.get(k);
                    // 单字词且是词典里很少用的读法（词条代价高）或人名用字，才算“硬读”；東京+駅 这种常见拆法不算
                    if (t.getSurface().length() == 1 && ((cost(t) > 9000 && !"接尾辞".equals(t.getPartOfSpeechLevel1())) || "人名".equals(t.getPartOfSpeechLevel3()))) single = true;
                    boolean num = "数詞".equals(t.getPartOfSpeechLevel2()) && "一二三四五六七八九十百千万億兆何幾".indexOf(t.getSurface().charAt(0)) >= 0;
                    boolean counter = (k > i || afterDigit) && (String.valueOf(t.getPartOfSpeechLevel3()).contains("助数詞") || "接尾辞".equals(t.getPartOfSpeechLevel1()));
                    if (!(num || counter)) numberCounter = false;
                }
                // 整段都被拆成单个汉字（結+月、鏡+音）：词典显然不认识这个词
                boolean allSingle = true;
                for (int k = i; k <= j; k++) {
                    String p1 = tokens.get(k).getPartOfSpeechLevel1();
                    // 接头辞（第、各、全、再…）、接尾辞是规则的组合部件，有它们说明是 第＋六＋感 这种可推读音的组合
                    if (tokens.get(k).getSurface().length() != 1 || "接尾辞".equals(p1) || "接頭辞".equals(p1)) allSingle = false;
                }
                if ((single || allSingle) && !numberCounter) {
                    Token a = tokens.get(i), b = tokens.get(j);
                    out.add(new int[]{a.getPosition(), b.getPosition() + b.getSurface().length()});
                }
            }
            i = j + 1;
        }
        return out;
    }

    private static java.lang.reflect.Field fWord, fDict;

    /** 词条代价：越高说明这个词/读法越少见。取不到时按常见处理。 */
    static int cost(Token t) {
        try {
            if (fWord == null) {
                java.lang.reflect.Field w = com.atilika.kuromoji.TokenBase.class.getDeclaredField("wordId");
                java.lang.reflect.Field d = com.atilika.kuromoji.TokenBase.class.getDeclaredField("dictionary");
                w.setAccessible(true);
                d.setAccessible(true);
                fDict = d;
                fWord = w;
            }
            if (!t.isKnown()) return 100000;
            return ((com.atilika.kuromoji.dict.Dictionary) fDict.get(t)).getWordCost((Integer) fWord.get(t));
        } catch (Throwable e) {
            return 0;
        }
    }

    private static boolean allKanji(String s) {
        if (s.isEmpty()) return false;
        for (int k = 0; k < s.length(); k++) if (!Kana.isKanji(s.charAt(k))) return false;
        return true;
    }

    /**
     * 送假名的匹配：歌词常用历史假名（想ひ、思ふ、ゐる），词典给的却是现代读音（おもい、おもう、いる），
     * 所以 ひ/ふ/へ/ほ/ゐ/ゑ/を/は 也允许对上对应的现代假名，免得送假名对不齐、读音盖到假名上。
     */
    private static String kanaClass(char c) {
        switch (c) {
            case 'ひ': return "[ひい]";
            case 'ふ': return "[ふう]";
            case 'へ': return "[へえ]";
            case 'ほ': return "[ほお]";
            case 'ゐ': return "[ゐい]";
            case 'ゑ': return "[ゑえ]";
            case 'を': return "[をお]";
            case 'は': return "[はわ]";
            default: return Pattern.quote(String.valueOf(c));
        }
    }

    /** 把一个词的读音按送り仮名拆到各段汉字上。 */
    static void split(String surface, String reading, int offset, List<Ruby> out) {
        // 分段：连续汉字 / 连续非汉字
        List<int[]> segs = new ArrayList<>();
        int i = 0;
        while (i < surface.length()) {
            boolean k = Kana.isKanji(surface.charAt(i));
            int j = i;
            while (j < surface.length() && Kana.isKanji(surface.charAt(j)) == k) j++;
            segs.add(new int[]{i, j, k ? 1 : 0});
            i = j;
        }
        StringBuilder re = new StringBuilder("^");
        for (int[] s : segs) {
            if (s[2] == 1) re.append("(.+?)");
            else for (char c : Kana.toHiragana(surface.substring(s[0], s[1])).toCharArray()) re.append(kanaClass(c));
        }
        re.append("$");
        Matcher m = Pattern.compile(re.toString()).matcher(reading);
        if (m.matches()) {
            int g = 1;
            for (int[] s : segs) {
                if (s[2] == 1) {
                    String r = m.group(g++);
                    out.add(new Ruby(offset + s[0], offset + s[1], r));
                }
            }
        } else {
            // 对不上（例如当字读音特殊），整个词标一个读音，但去掉首尾相同的假名
            int a = 0, b = surface.length(), ra = 0, rb = reading.length();
            while (a < b && ra < rb && !Kana.isKanji(surface.charAt(a)) && Kana.toHiragana(surface.substring(a, a + 1)).charAt(0) == reading.charAt(ra)) { a++; ra++; }
            while (b > a && rb > ra && !Kana.isKanji(surface.charAt(b - 1)) && Kana.toHiragana(surface.substring(b - 1, b)).charAt(0) == reading.charAt(rb - 1)) { b--; rb--; }
            if (a < b && ra < rb) out.add(new Ruby(offset + a, offset + b, reading.substring(ra, rb)));
        }
    }

    /**
     * 用罗马音校正：把整行变成罗马音正则，非汉字部分固定，汉字部分作为捕获组，
     * 和这一行的罗马音整体匹配，捕获到的读音和分词结果“本质不同”时才替换。
     */
    static List<Ruby> correct(String line, List<Ruby> rubies, List<Token> tokens, String romajiLine) {
        String roma = Kana.cleanRomaji(romajiLine);
        if (roma.isEmpty()) return null;
        // 非汉字部分的读音：假名直接用，助词用发音（は→わ），其他字符（英文字母）原样
        String[] kanaAt = new String[line.length()];
        for (Token t : tokens) {
            String s = t.getSurface();
            int p = t.getPosition();
            boolean particle = t.getPartOfSpeechLevel1().equals("助詞") && (s.equals("は") || s.equals("へ") || s.equals("を"));
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                // 助词 は/へ/を 保留原字：romajiPattern 对它们单独处理（ha|wa 等），
                // 若用发音（お）会被当成前一音节的长音、可省略，导致“を”被并进后面汉字的读音
                if (particle) kanaAt[p + i] = s;
                else if (Kana.isKana(c)) kanaAt[p + i] = Kana.toHiragana(String.valueOf(c));
                else if (Character.isLetter(c) && c < 0x80) kanaAt[p + i] = "#" + Character.toLowerCase(c);
                // 半角数字等：罗马音里会写成读法（24 → nijuuyon），用不限内容的占位，免得被并进汉字读音（全角数字有自己的注音，不走这里）
                else if (Character.isLetterOrDigit(c)) kanaAt[p + i] = "*";
            }
        }
        // 相邻（中间没有假名）的注音合并成一组，避免拆分歧义
        List<int[]> groups = new ArrayList<>(); // [rubyFrom, rubyTo)
        for (int i = 0; i < rubies.size(); i++) {
            if (!groups.isEmpty()) {
                int[] last = groups.get(groups.size() - 1);
                if (rubies.get(last[1] - 1).end == rubies.get(i).start) { last[1] = i + 1; continue; }
            }
            groups.add(new int[]{i, i + 1});
        }
        StringBuilder re = new StringBuilder("^");
        int pos = 0;
        StringBuilder kanaRun = new StringBuilder();
        for (int[] g : groups) {
            int gs = rubies.get(g[0]).start, ge = rubies.get(g[1] - 1).end;
            appendLiteral(re, kanaAt, pos, gs, kanaRun);
            // 优先按分词读音匹配，对不上才放开；避免两个汉字词之间只有空格时切错位置
            StringBuilder pred = new StringBuilder();
            for (int i = g[0]; i < g[1]; i++) pred.append(rubies.get(i).reading);
            // 词典没读音的空位（随）：没有预测可依，尽量多吃（最短匹配会只吃 ma，把剩下的推给后面的词，整行对不上）
            if (pred.length() == 0) re.append("([a-z]+)");
            else re.append("(").append(Kana.romajiPattern(pred.toString())).append("|[a-z]+?)");
            pos = ge;
        }
        appendLiteral(re, kanaAt, pos, line.length(), kanaRun);
        re.append("$");
        Matcher m = Pattern.compile(re.toString()).matcher(roma);
        if (!m.matches()) { romaMismatch++; return null; }

        List<Ruby> out = new ArrayList<>();
        for (int gi = 0; gi < groups.size(); gi++) {
            int[] g = groups.get(gi);
            String cap = m.group(gi + 1);
            StringBuilder predicted = new StringBuilder();
            for (int i = g[0]; i < g[1]; i++) predicted.append(rubies.get(i).reading);
            if (Kana.canon(Kana.toRomaji(predicted.toString())).equals(Kana.canon(cap))) {
                for (int i = g[0]; i < g[1]; i++) out.add(rubies.get(i));
                continue;
            }
            String kana = Kana.fromRomaji(cap);
            if (kana == null || kana.isEmpty()) {
                // 捕获到的罗马音拼不成假名：只剩一两个字母（y、s 这种半个音节）说明这一行对齐错位了，整行都不用罗马音校正；
                // 较长的多半是罗马音本身写法不规范（xi xi），这一段保留词典读音即可
                if (cap.length() <= 2) {
                    romaMismatch++;
                    return null;
                }
                for (int i = g[0]; i < g[1]; i++) out.add(rubies.get(i));
                continue;
            }
            // 罗马音对齐偶尔会错位：某个汉字的读音把旁边假名的音也吞进去（昇→おらのぼ、見→あたしみ、個→っこちょうだい）。
            // 读音明显不像这几个汉字能有的（太长、太短、以小字开头），说明这一整行对齐错了，整行都不用罗马音校正
            if (!plausibleReading(kana, rubies.get(g[0]).start, rubies.get(g[1] - 1).end, line)) {
                romaMismatch++;
                return null;
            }
            out.addAll(splitGroup(rubies, g[0], g[1], cap, kana));
        }
        return out;
    }

    /**
     * 相邻几个汉字词一起被罗马音改了读音时（涙溢れ → なみだこぼ），尽量拆回每个词各自上方：
     * 从两头把“读音和词典一致”的词剥出来，只剩一个词时它就是唱法不同的那个；拆不开才整组标一个读音。
     */
    static List<Ruby> splitGroup(List<Ruby> rubies, int from, int to, String cap, String kana) {
        // 先剥头再剥尾、先剥尾再剥头各试一次（何想像：先剥头会把 なに 的 な 错当成 なん），
        // 取剩下那个词的读音长度和词典读音最接近的一种
        List<Ruby> a = peel(rubies, from, to, cap, true), b = peel(rubies, from, to, cap, false);
        List<Ruby> best = a == null ? b : b == null ? a : diff(a, rubies) <= diff(b, rubies) ? a : b;
        if (best != null) return best;
        List<Ruby> whole = new ArrayList<>();
        whole.add(new Ruby(rubies.get(from).start, rubies.get(to - 1).end, kana));
        return whole;
    }

    /** 拆开后被改读音的那个词：新读音和词典读音的长度差。 */
    private static int diff(List<Ruby> split, List<Ruby> rubies) {
        for (Ruby r : split)
            for (Ruby o : rubies)
                if (o.start == r.start && o.end == r.end && !o.reading.equals(r.reading))
                    return Math.abs(o.reading.length() - r.reading.length());
        return 0;
    }

    private static List<Ruby> peel(List<Ruby> rubies, int from, int to, String cap, boolean headFirst) {
        List<Ruby> head = new ArrayList<>(), tail = new ArrayList<>();
        int a = from, b = to;
        String rest = cap;
        for (int pass = 0; pass < 2; pass++) {
            boolean doHead = (pass == 0) == headFirst;
            while (b - a > 1) {
                if (doHead) {
                    Matcher m = Pattern.compile("^(?:" + Kana.romajiPattern(rubies.get(a).reading) + ")").matcher(rest);
                    if (!m.find() || m.end() == 0 || m.end() >= rest.length()) break;
                    head.add(rubies.get(a++));
                    rest = rest.substring(m.end());
                } else {
                    Matcher m = Pattern.compile("(?:" + Kana.romajiPattern(rubies.get(b - 1).reading) + ")$").matcher(rest);
                    if (!m.find() || m.start() == 0) break;
                    tail.add(0, rubies.get(--b));
                    rest = rest.substring(0, m.start());
                }
            }
        }
        if (b - a != 1) return null;
        String k = Kana.fromRomaji(rest);
        // 剩下的以半个促音结尾（１０回 jikkai 剥掉 kai 后剩 jik）：那个辅音就是 っ
        char last = rest.isEmpty() ? 'a' : rest.charAt(rest.length() - 1);
        if (k == null && rest.length() > 1 && "aiueon".indexOf(last) < 0 && b < to) {
            String k0 = Kana.fromRomaji(rest.substring(0, rest.length() - 1));
            if (k0 != null && !k0.isEmpty()) k = k0 + "っ";
        }
        if (k == null || k.isEmpty()) return null;
        List<Ruby> out = new ArrayList<>(head);
        out.add(new Ruby(rubies.get(a).start, rubies.get(a).end, k));
        out.addAll(tail);
        return out;
    }

    /** 罗马音校正得到的读音是否像样：每个汉字 1~2 拍（单个汉字最多 3 拍），不以 っ/ん/小字/长音 开头。 */
    static boolean plausibleReading(String kana, int start, int end, String line) {
        int kanji = 0, digits = 0;
        for (int i = start; i < end; i++) {
            if (Kana.isKanji(line.charAt(i))) kanji++;
            else if (Kana.isWideDigit(line.charAt(i))) digits++;
        }
        if (kanji == 0 && digits == 0) return true;
        if ("っんーゃゅょぁぃぅぇぉゎ".indexOf(kana.charAt(0)) >= 0) return false;
        if (kana.indexOf('を') >= 0) return false; // を 只做助词，不会出现在汉字的读音里（見→うをみ、放→をはな 都是错位）
        int morae = 0;
        for (int i = 0; i < kana.length(); i++) if ("ゃゅょぁぃぅぇぉゎ".indexOf(kana.charAt(i)) < 0) morae++;
        // 数字：一串数字至少 1 拍（１０００ せん），每位最多约 4 拍（７７７ ななひゃくななじゅうなな）
        return morae >= kanji + (digits > 0 ? 1 : 0) && morae <= kanji * 2 + 1 + digits * 4;
    }

    private static void appendLiteral(StringBuilder re, String[] kanaAt, int from, int to, StringBuilder tmp) {
        tmp.setLength(0);
        for (int i = from; i < to; i++) {
            String k = kanaAt[i];
            if (k == null) continue;
            if (k.equals("*")) {
                if (tmp.length() > 0) { re.append(Kana.romajiPattern(tmp.toString())); tmp.setLength(0); }
                if (i == from || !"*".equals(kanaAt[i - 1])) re.append("[a-z]*?");
            } else if (k.startsWith("#")) {
                if (tmp.length() > 0) { re.append(Kana.romajiPattern(tmp.toString())); tmp.setLength(0); }
                re.append(k.substring(1));
            } else tmp.append(k);
        }
        if (tmp.length() > 0) re.append(Kana.romajiPattern(tmp.toString()));
    }
}
