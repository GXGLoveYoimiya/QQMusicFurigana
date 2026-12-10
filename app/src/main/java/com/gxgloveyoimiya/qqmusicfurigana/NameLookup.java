package com.gxgloveyoimiya.qqmusicfurigana;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 内置名单里没有的艺人名：现场查读音。依次查 萌娘百科 → コトバンク → 日文维基百科 → ニコニコ大百科，
 * 查到的（和查不到的）都存到本地，以后不再联网。
 */
final class NameLookup {
    private static final String TAG = Hook.TAG;
    private static final long RETRY_MS = 30L * 24 * 3600 * 1000; // 查不到的名字 30 天后再试
    /**
     * 这个时间之前记下的“查不到”一律作废、重新查：旧版本在有的来源连不上（或页面没认出来）时也会记成查不到，
     * 比如“初音ミク”，其实ニコニコ大百科和维基百科都有。
     */
    private static final long MISS_VALID_AFTER = 1796870000000L;
    private static final ConcurrentHashMap<String, Long> missed = new ConcurrentHashMap<>();
    private static volatile boolean loaded;
    private static File file;
    private static final long[] down = new long[4];

    private NameLookup() {
    }

    /** 从“歌手”字段、作词作曲行里拆出可能的人名（只要带汉字、不是中文的）。 */
    static List<String> candidates(String s) {
        List<String> out = new ArrayList<>();
        // 括号里的也算一个候选：“镜音铃(鏡音リン)”“幾田りら (ikura)”
        String flat = s.replaceAll("[()（）\\[\\]【】]", "/");
        for (String part : flat.split("\\s*(?:[/／、,，&＆×・;；]|\\bfeat\\.?|\\bft\\.|\\bwith\\b|\\bvs\\.?|\\bCV[:：])\\s*")) {
            String n = part.trim().replaceAll("\\s+", "");
            if (n.length() < 2 || n.length() > 20 || !Kana.hasKanji(n) || Kana.hasChineseOnly(n)) continue;
            if (!out.contains(n)) out.add(n);
        }
        return out;
    }

    /** 在后台线程里调用：把没见过的名字查一遍；有新查到的返回 true。 */
    static boolean resolve(List<String> names) {
        load();
        boolean got = false;
        for (String n : names) {
            if (Furigana.knowsName(n)) continue;
            Long t = missed.get(n);
            if (t != null && System.currentTimeMillis() - t < RETRY_MS) continue;
            String v = null;
            // 顺序：国内能直接访问的萌娘百科、コトバンク 在前；维基百科在大陆连不上，放后面。
            // 某个站连不上（超时/拒绝）时 1 小时内跳过它，免得每个名字都白等。
            boolean allTried = true;
            for (int src = 0; src < 4 && v == null; src++) {
                if (System.currentTimeMillis() < down[src]) { allTried = false; continue; }
                try {
                    v = src == 0 ? moegirl(n) : src == 1 ? kotobank(n) : src == 2 ? wikipedia(n) : nicopedia(n);
                } catch (java.io.IOException e) {
                    allTried = false;
                    down[src] = System.currentTimeMillis() + 3600_000L;
                    Log.w(TAG, "连不上第 " + src + " 个来源，暂时跳过: " + e);
                } catch (Throwable e) {
                    Log.w(TAG, "查读音失败 " + n + ": " + e);
                }
            }
            // 有来源没查成（连不上或暂时跳过）时不记“查不到”，下次再试；四个都确实查过才算查不到
            if (v == null && !allTried) continue;
            if (v != null && plausible(n, v)) {
                Furigana.addName(n, v);
                save(n, v);
                got = true;
                Log.i(TAG, "查到读音 " + n + " → " + v.replace('\t', ' '));
            } else {
                missed.put(n, System.currentTimeMillis());
                save(n, "-\t" + System.currentTimeMillis());
                Log.i(TAG, "没查到读音 " + n);
            }
        }
        return got;
    }

    /** 普通词（不是人名）：只查コトバンク（国语辞典，国内也能访问）。有新查到的返回 true。 */
    static boolean resolveWords(List<String> words) {
        load();
        boolean got = false;
        for (String w : words) {
            if (Furigana.knowsName(w)) continue;
            Long t = missed.get(w);
            if (t != null && System.currentTimeMillis() - t < RETRY_MS) continue;
            if (System.currentTimeMillis() < down[1]) return got;
            String v;
            try {
                v = kotobank(w);
            } catch (java.io.IOException e) {
                down[1] = System.currentTimeMillis() + 3600_000L;
                return got;
            } catch (Throwable e) {
                v = null;
            }
            if (v != null && plausible(w, v)) {
                Furigana.addName(w, v);
                save(w, v);
                got = true;
                Log.i(TAG, "查到词的读音 " + w + " → " + v.replace('\t', ' '));
            } else {
                missed.put(w, System.currentTimeMillis());
                save(w, "-\t" + System.currentTimeMillis());
                Log.i(TAG, "没查到词的读音 " + w);
            }
        }
        return got;
    }

    // ---------------- 各个来源 ----------------

    private static final Pattern KANA = Pattern.compile("^[\\u3041-\\u3096\\u30a1-\\u30fa\\u30fc・ 　]+$");

    /** 维基百科：词条开头“米津 玄師（よねづ けんし、…”。同时试几个常见的消歧义标题。 */
    private static String wikipedia(String n) throws Exception {
        String[] titles = {n, n + " (歌手)", n + " (ミュージシャン)", n + " (声優)", n + " (バンド)", n + " (作曲家)"};
        String q = "https://ja.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1"
                + "&prop=extracts|pageprops&ppprop=disambiguation&exintro=1&explaintext=1&exchars=300&exlimit=20&titles="
                + URLEncoder.encode(String.join("|", titles), "UTF-8");
        String body = get(q);
        if (body == null) return null;
        org.json.JSONArray pages = new org.json.JSONObject(body).optJSONObject("query") == null ? null
                : new org.json.JSONObject(body).getJSONObject("query").optJSONArray("pages");
        if (pages == null) return null;
        // 按上面 titles 的顺序优先
        for (String want : titles) {
            for (int i = 0; i < pages.length(); i++) {
                org.json.JSONObject p = pages.getJSONObject(i);
                if (p.has("missing") || p.optJSONObject("pageprops") != null) continue; // 不存在 / 消歧义页
                String t = p.optString("title");
                String base = t.replaceAll("\\s*[（(].*$", "").replace(" ", "");
                if (!base.equals(n) || !(t.equals(want) || base.equals(want))) continue;
                String r = parseLead(n, p.optString("extract"));
                if (r != null) return r;
            }
        }
        return null;
    }

    static String parseLead(String n, String x) {
        Matcher m = Pattern.compile("^(.*?)[（(]([^、，,）)：:；;]+)").matcher(x == null ? "" : x);
        if (!m.find()) return null;
        String rd = m.group(2).trim();
        if (!KANA.matcher(rd).matches()) return null;
        rd = rd.replaceAll("[ 　・]+", " ").trim();
        String sp = m.group(1).replace('　', ' ').trim();
        if (!sp.replace(" ", "").equals(n)) sp = n;
        return sp + "\t" + rd;
    }

    /**
     * 萌娘百科：信息框里“本名”等处用注音模板 <ruby><rb><span lang="ja">幾田</span>…<rt><span lang="ja">いくた</span>。
     * 把页面里所有注音对收集起来，名字里每段汉字都能找到对应注音时才算查到。
     */
    private static String moegirl(String n) throws Exception {
        String body = get("https://zh.moegirl.org.cn/" + URLEncoder.encode(n, "UTF-8").replace("+", "%20"));
        if (body == null) return null;
        java.util.Map<String, String> ruby = new java.util.HashMap<>();
        Matcher m = Pattern.compile("<ruby>\\s*<rb[^>]*>(.*?)</rb>.*?<rt[^>]*>(.*?)</rt>", Pattern.DOTALL).matcher(body);
        while (m.find()) {
            String rb = m.group(1).replaceAll("<[^>]+>", "").replaceAll("[（(）)\\s]", "");
            String rt = m.group(2).replaceAll("<[^>]+>", "").trim();
            if (!rb.isEmpty() && KANA.matcher(rt).matches()) ruby.putIfAbsent(rb, rt.replaceAll("[ 　・]+", ""));
        }
        if (ruby.isEmpty()) return null;
        // 名字按“连续汉字/其他”切段，汉字段查注音
        StringBuilder sp = new StringBuilder(), rd = new StringBuilder();
        int i = 0;
        while (i < n.length()) {
            int j = i;
            boolean k = Kana.isKanji(n.charAt(i));
            while (j < n.length() && Kana.isKanji(n.charAt(j)) == k) j++;
            String seg = n.substring(i, j);
            String r;
            if (k) {
                r = ruby.get(seg);
                if (r == null) return null;
            } else {
                if (!KANA.matcher(seg).matches()) return null;
                r = seg;
            }
            if (sp.length() > 0) { sp.append(' '); rd.append(' '); }
            sp.append(seg);
            rd.append(r);
            i = j;
        }
        return sp + "\t" + rd;
    }

    /** コトバンク：<h1>椎名林檎<span>（読み）しいな りんご</span></h1> */
    private static String kotobank(String n) throws Exception {
        String body = get("https://kotobank.jp/word/" + URLEncoder.encode(n, "UTF-8").replace("+", "%20"));
        if (body == null) return null;
        Matcher m = Pattern.compile("<h1[^>]*>\\s*([^<]+?)\\s*<span>（読み）([^<]+)</span>").matcher(body);
        if (!m.find() || !m.group(1).replace(" ", "").equals(n)) return null;
        String rd = m.group(2).trim();
        if (!KANA.matcher(rd).matches()) return null;
        return n + "\t" + rd.replaceAll("[ 　・]+", " ");
    }

    /** ニコニコ大百科：<div class="a-title-yomi">カガミネリン</div>；被重定向到别的词条的不算 */
    private static String nicopedia(String n) throws Exception {
        String body = get("https://dic.nicovideo.jp/a/" + URLEncoder.encode(n, "UTF-8").replace("+", "%20"));
        if (body == null || body.contains("http-equiv=\"refresh\"")) return null;
        // PC 版和手机版页面结构不同，两种都认
        Matcher t = Pattern.compile("(?:article_title_inline|Article_Title-label)[^>]*>\\s*([^<]+?)\\s*<").matcher(body);
        Matcher y = Pattern.compile("(?:a-title-yomi|Article_Title-yomi)\">\\s*([^<]+?)\\s*<").matcher(body);
        if (!t.find() || !y.find() || !t.group(1).replace(" ", "").equals(n)) return null;
        String rd = y.group(1).trim();
        if (!KANA.matcher(rd).matches()) return null;
        return n + "\t" + rd;
    }

    /** 读音要像样：汉字之外的假名要能在读音里按顺序对上，读音长度也得合理。 */
    private static boolean plausible(String n, String v) {
        String rd = Kana.toHiragana(v.split("\t")[1].replace(" ", ""));
        int kanji = 0;
        for (int i = 0; i < n.length(); i++) if (Kana.isKanji(n.charAt(i))) kanji++;
        if (rd.length() < kanji || rd.length() > kanji * 5 + n.length()) return false;
        int p = 0;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (!Kana.isKana(c)) continue;
            char h = Kana.toHiragana(String.valueOf(c)).charAt(0);
            int f = rd.indexOf(h, p);
            if (f < 0) return false;
            p = f + 1;
        }
        return true;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) furigana-lookup/1.0");
        c.setInstanceFollowRedirects(true);
        try {
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int k; (k = in.read(buf)) > 0 && b.size() < 600_000; ) b.write(buf, 0, k);
                return b.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    // ---------------- 本地缓存：QQ音乐数据目录下的 qqmusicfurigana_names.tsv ----------------

    static synchronized void load() {
        if (loaded) return;
        loaded = true;
        try {
            android.app.Application app = (android.app.Application) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            if (app == null) return;
            file = new File(app.getFilesDir(), "qqmusicfurigana_names.tsv");
            if (!file.exists()) return;
            for (String l : new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\n")) {
                String[] f = l.split("\t");
                if (f.length < 3) continue;
                if (f[1].equals("-")) {
                    try {
                        long t = Long.parseLong(f[2]);
                        if (t > MISS_VALID_AFTER) missed.put(f[0], t);
                    } catch (NumberFormatException ignored) {
                    }
                } else Furigana.addName(f[0], f[1] + "\t" + f[2]);
            }
        } catch (Throwable e) {
            Log.w(TAG, "读取读音缓存失败: " + e);
        }
    }

    private static synchronized void save(String n, String v) {
        if (file == null) return;
        try (FileOutputStream o = new FileOutputStream(file, true)) {
            o.write((n + "\t" + v + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (Throwable e) {
            Log.w(TAG, "保存读音缓存失败: " + e);
        }
    }
}
