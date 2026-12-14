package com.gxgloveyoimiya.reqqmusic;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * 模块匹配：停用 QQ音乐 自带的本地歌曲匹配（播放时单首、批量、听歌识曲、后台补充），全部改由模块做。
 *
 * 每首歌：用整理过的歌名（+第一位歌手）在 QQ音乐 里搜索，逐条按规则判断：
 * - 排除：其他版本（伴奏、Live、Remix、TV Size 等）、其他语言版本、翻唱/搬运/DJ/变速/片段等，
 *   除非本地歌名或文件名里也写着同样的字样；歌名用的文字（韩文 / 日文假名）和本地不一致
 * - 歌名：去掉括号里的说明（主题曲、feat. 等）后必须和本地相同
 * - 时长：相差 3 秒以内
 * - 歌手：和本地标签 / 文件名里的歌手至少有一位相同
 * 歌名、时长、歌手都对上 → 直接匹配（取搜索结果里最靠前的，一般是原版）；
 * 本地没有歌手信息时，只有所有合格结果都是同一歌手才直接匹配；
 * 其余有可能的情况（歌手不同可能是翻唱、只有时长不一致、多个歌手的版本）→ 放进“待确认”由用户选；
 * 一个合格的都没有 → 不匹配。
 */
final class AutoMatch {
    private AutoMatch() {}

    static volatile boolean on;
    private static final String TAG = Match.TAG;
    private static final long DUR_OK = 3_000;

    /** 翻唱、搬运、二次加工的标记：在线结果带这些字而本地没有，就不要 */
    private static final String[] COVER_WORDS = {
            "翻唱", "翻自", "cover", "搬运", "原唱", "女版", "男版", "降调", "升调", "加速", "减速", "慢速", "倍速",
            "0.8x", "1.2x", "1.5x", "片段", "铃声", "剪辑", "dj", "抖音", "快手", "氛围版", "弹唱", "改编", "填词", "二创",
            "治愈版", "伤感版", "完整版", "高音质", "无损", "8d", "环绕",
    };

    static final int R_SINGER = 1, R_MULTI = 2, R_DURATION = 3, R_AI = 4;

    // ---------------- 停用 QQ音乐 自带匹配 ----------------

    static void init(ClassLoader cl) {
        on = true;
        Class<?> song = XposedHelpers.findClass(Songs.SONG, cl);
        String mm = Songs.MATCH_MANAGER;
        // 单首（播放本地歌时）：告诉调用方“没匹配上”，改由模块排队匹配
        XposedHelpers.findAndHookMethod(mm, cl, "p", song, boolean.class, XposedHelpers.findClass(mm + "$l", cl), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.setResult(null);
                Object s = p.args[0];
                notifyNoMatch(p.thisObject, p.args[2], s);
                if (s != null) enqueue(s);
            }
        });
        // 听歌识曲
        XposedHelpers.findAndHookMethod(mm, cl, "m", song, XposedHelpers.findClass(mm + "$l", cl), boolean.class, boolean.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.setResult(null);
                notifyNoMatch(p.thisObject, p.args[1], p.args[0]);
                if (p.args[0] != null) enqueue(p.args[0]);
            }
        });
        // 批量（扫描后、匹配全部）
        XposedHelpers.findAndHookMethod(mm, cl, "q", List.class, boolean.class, XposedHelpers.findClass(mm + "$k", cl), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.setResult(null);
                List<?> l = (List<?>) p.args[0];
                if (l != null) for (Object s : new ArrayList<>(l)) enqueue(s);
                try {
                    Object k = p.args[2] != null ? p.args[2] : XposedHelpers.getObjectField(p.thisObject, "g");
                    if (k != null) XposedHelpers.callMethod(k, "a");
                    if ((Boolean) p.args[1]) XposedHelpers.callMethod(p.thisObject, "u");
                } catch (Throwable t) { Match.log("module q", t); }
            }
        });
        // 后台补充匹配
        for (String m : new String[]{"j", "k", "l"}) {
            XposedHelpers.findAndHookMethod(mm, cl, m, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) { p.setResult(null); }
            });
        }
        // 兜底：QQ音乐 其他路径把在线结果写进本地歌，一律不要（模块自己写用的是 Q0，不经过这里）
        XposedHelpers.findAndHookMethod("com.tencent.qqmusicplayerprocess.songinfo.e", cl, "b0", song, song, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { p.setResult(false); }
        });
        Log.i(TAG, "module matching on, QQ matching disabled");
    }

    private static void notifyNoMatch(Object mgr, Object listener, Object song) {
        try {
            Object l = listener != null ? listener : XposedHelpers.getObjectField(mgr, "g");
            if (l != null) XposedHelpers.callMethod(l, "b", false, song);
        } catch (Throwable t) { Match.log("module notify", t); }
    }

    // ---------------- 排队 ----------------

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> new Thread(r, "ReQQMusicMatch"));
    private static final Set<String> queued = Collections.synchronizedSet(new HashSet<>());
    private static int nAuto, nAsk, nNone, inFlight;
    private static boolean announce;

    /** 把本地库里还没匹配的歌全部排进去；announce = 完成后提示结果 */
    static void runAll(boolean announceResult) {
        try {
            Object lib = Match.cl.loadClass("com.tencent.qqmusic.business.userdata.localsong.g").getMethod("s").invoke(null);
            List<?> all = (List<?>) XposedHelpers.callMethod(lib, "N");
            synchronized (AutoMatch.class) { if (announceResult) announce = true; }
            int n = 0;
            if (all != null) for (Object s : new ArrayList<>(all)) if (enqueue(s)) n++;
            Log.i(TAG, "module match all: queued " + n);
            if (n == 0 && announceResult) finishBatch();
        } catch (Throwable t) { Match.log("module run all", t); }
    }

    /** 用户点“重新自动匹配”：不管现在是否已匹配、是否手动选过，重新判断一次；判断不了时旧匹配保留，列入待确认 */
    static boolean rematch(Object s) {
        String path = Songs.path(s);
        if (path == null) return false;
        Pins.remove(path);
        Pending.remove(path);
        synchronized (AutoMatch.class) { announce = true; }
        return enqueue(s, true);
    }

    private static boolean enqueue(Object s) { return enqueue(s, false); }

    private static boolean enqueue(Object s, boolean force) {
        try {
            if (s == null || !Songs.isLocal(s) || (!force && Songs.isMatched(s))) return false;
            String path = Songs.path(s);
            if (path == null || (!force && (Pins.get(path) != null || Pending.has(path)))) return false;
            if (!queued.add(path)) return false;
            synchronized (AutoMatch.class) { inFlight++; }
            EXEC.execute(() -> {
                try { process(s, path, force); }
                catch (Throwable t) {
                    Match.log("module match " + path, t);
                    count(0);
                    record(path, "出错：" + t);
                }
                finally {
                    queued.remove(path);
                    boolean done;
                    synchronized (AutoMatch.class) { done = --inFlight == 0; }
                    if (done) finishBatch();
                }
                try { Thread.sleep(400); } catch (InterruptedException ignored) {}
            });
            return true;
        } catch (Throwable t) { Match.log("module enqueue", t); return false; }
    }

    private static void finishBatch() {
        int a, k, n; boolean show;
        synchronized (AutoMatch.class) { a = nAuto; k = nAsk; n = nNone; show = announce; nAuto = nAsk = nNone = 0; announce = false; }
        Log.i(TAG, "module match batch done: auto " + a + ", ask " + k + ", none " + n);
        if (!show && k == 0) return;
        Activity act = UpdateCheck.current();
        if (act == null) return;
        act.runOnUiThread(() -> {
            try {
                MatchUi.ensureRes(act);
                Toast.makeText(act.getApplicationContext(), MatchUi.t(R.string.match_module_done, a, Pending.count(), n), Toast.LENGTH_LONG).show();
            } catch (Throwable t) { Match.log("module toast", t); }
        });
    }

    // ---------------- 单首 ----------------

    private static void process(Object song, String path, boolean force) throws Exception {
        if (!force && (Songs.isMatched(song) || Pins.get(path) != null)) return;
        String[] tags = Songs.fileTags(path);
        String title = Songs.cleanTitle(tags[0]);
        String singer = Songs.cleanSinger(tags[1]);
        if (singer == null || singer.contains("未知")) singer = "";
        List<String> singers = splitSingers(singer);
        long dur = Songs.fileDuration(song);
        String fname = path.substring(path.lastIndexOf('/') + 1);
        // 本地的歌名 + 歌手 + 文件名：在线结果带的版本 / 翻唱字样，本地这边也有才算正常（歌手名本身带 DJ 之类的不误伤）
        String mine = (tags[0] + " " + (tags[1] == null ? "" : tags[1]) + " " + fname).toLowerCase(Locale.ROOT);
        if (title == null || title.isEmpty()) { count(0); return; }

        Verdict v = null;
        List<MatchUi.Hit> seen = new ArrayList<>();
        if (!singers.isEmpty()) {
            List<MatchUi.Hit> h1 = MatchUi.parseHits(Songs.searchInApp(title + " " + singers.get(0)));
            addAll(seen, h1);
            v = judge(h1, title, singers, dur, mine);
        }
        if (v == null || v.kind == 0) {
            List<MatchUi.Hit> h2 = MatchUi.parseHits(Songs.searchInApp(title));
            addAll(seen, h2);
            Verdict v2 = judge(h2, title, singers, dur, mine);
            if (v == null || v2.kind != 0) v = v2;
        }
        String note = "";
        if (v.kind != 1 && AiJudge.ready() && !seen.isEmpty()) {
            List<MatchUi.Hit> cands = seen.size() > 12 ? seen.subList(0, 12) : seen;
            try {
                String album = Songs.album(song);
                AiJudge.Answer ans = AiJudge.judge(fname, tags[0], tags[1], album, dur, cands);
                Log.i(TAG, "AI " + fname + " → choice " + ans.choice + " sure " + ans.sure + " : " + ans.reason);
                MatchUi.Hit pick = ans.choice > 0 ? cands.get(ans.choice - 1) : null;
                // AI 选的也要过硬规则：伴奏 / 翻唱 / 其他语言等版本、时长差超过 6 秒，都不自动采用
                String veto = pick == null ? null : bad(pick, title, mine);
                if (veto == null && pick != null && dur > 0 && pick.seconds > 0 && Math.abs(pick.seconds * 1000L - dur) > 6_000)
                    veto = "duration " + (pick.seconds * 1000L - dur) / 1000 + "s";
                if (pick != null && ans.sure && veto == null) {
                    v = new Verdict(); v.kind = 1; v.hit = pick; v.byAi = true; note = ans.reason;
                } else {
                    if (veto != null) Log.i(TAG, "  AI pick vetoed: " + veto);
                    // AI 也没把握：有它倾向的结果或理由就记下来，交给用户
                    v.kind = 2;
                    if (v.reason == 0) v.reason = R_AI;
                    note = ans.reason;
                }
            } catch (Throwable t) {
                Match.log("AI judge", t);
            }
        }
        String result = v.kind == 1 ? (v.byAi ? "AI" : "规则") + " → " + v.hit.name + " / " + v.hit.singers + " / " + v.hit.album + " (" + v.hit.id + ")"
                : v.kind == 2 ? "待确认（" + v.reason + "）" : "未找到";
        Log.i(TAG, "module match " + fname + " [" + title + " / " + singer + " / " + dur + "] → " + result);
        record(path, result + (note.isEmpty() ? "" : " · " + note));
        if (v.kind == 1) {
            if (v.byAi) Log.i(TAG, "  matched by AI: " + v.hit.name + " / " + v.hit.singers);
            Object online = queryBlocking(v.hit.id);
            if (online == null) { count(0); return; }
            if (!force && (Songs.isMatched(song) || Pins.get(path) != null)) return;
            if (force && Songs.isMatched(song) && (Long) XposedHelpers.callMethod(song, "j2") == v.hit.id) {
                Log.i(TAG, "  rematch: same song, unchanged");
                count(1);
                return;
            }
            Songs.apply(song, online);
            count(1);
        } else if (v.kind == 2) {
            Pending.put(path, v.reason, note);
            count(2);
        } else count(0);
    }

    private static void addAll(List<MatchUi.Hit> to, List<MatchUi.Hit> from) {
        outer:
        for (MatchUi.Hit h : from) {
            for (MatchUi.Hit x : to) if (x.id == h.id) continue outer;
            to.add(h);
        }
    }

    /** 每首歌的匹配决定，追加到 QQ音乐 files/reqqmusic_match_log.txt（超过 512KB 时只保留后一半） */
    private static synchronized void record(String path, String result) {
        try {
            Application app = (Application) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            File f = new File(app.getFilesDir(), "reqqmusic_match_log.txt");
            if (f.length() > 512 * 1024) {
                byte[] all = java.nio.file.Files.readAllBytes(f.toPath());
                int from = all.length / 2;
                while (from < all.length && all[from] != '\n') from++;
                java.nio.file.Files.write(f.toPath(), java.util.Arrays.copyOfRange(all, Math.min(from + 1, all.length), all.length));
            }
            String time = new java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(new java.util.Date());
            try (Writer w = new OutputStreamWriter(new FileOutputStream(f, true), StandardCharsets.UTF_8)) {
                w.write(time + "\t" + path + "\t" + result.replaceAll("[\t\n\r]", " ") + "\n");
            }
        } catch (Throwable t) { Match.log("match record", t); }
    }

    private static void count(int kind) {
        synchronized (AutoMatch.class) { if (kind == 1) nAuto++; else if (kind == 2) nAsk++; else nNone++; }
    }

    private static Object queryBlocking(long id) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Object> ref = new AtomicReference<>();
        Songs.queryOnline(id, o -> { ref.set(o); latch.countDown(); });
        latch.await(20, TimeUnit.SECONDS);
        return ref.get();
    }

    // ---------------- 规则 ----------------

    static final class Verdict { int kind; MatchUi.Hit hit; int reason; boolean byAi; }

    static Verdict judge(List<MatchUi.Hit> hits, String title, List<String> singers, long dur, String mine) {
        Verdict v = new Verdict();
        String t = norm(base(title));
        List<MatchUi.Hit> good = new ArrayList<>(), strong = new ArrayList<>(), titleOnly = new ArrayList<>();
        for (MatchUi.Hit h : hits) {
            if (bad(h, title, mine) != null) continue;
            if (!norm(base(h.name)).equals(t)) continue;
            boolean dOk = dur > 0 && h.seconds > 0 && Math.abs(h.seconds * 1000L - dur) <= DUR_OK;
            if (!dOk) { titleOnly.add(h); continue; }
            good.add(h);
            if (singerOverlap(singers, h.singers)) strong.add(h);
        }
        if (!strong.isEmpty()) { v.kind = 1; v.hit = strong.get(0); return v; }
        if (singers.isEmpty() && !good.isEmpty()) {
            Set<String> who = new HashSet<>();
            for (MatchUi.Hit h : good) who.add(norm(h.singers));
            if (who.size() == 1) { v.kind = 1; v.hit = good.get(0); return v; }
            v.kind = 2; v.reason = R_MULTI; return v;
        }
        if (!good.isEmpty()) { v.kind = 2; v.reason = R_SINGER; return v; }
        if (!titleOnly.isEmpty()) { v.kind = 2; v.reason = R_DURATION; return v; }
        return v;
    }

    /** 不要这条结果的原因；可以要返回 null */
    static String bad(MatchUi.Hit h, String title, String mine) {
        String on = (h.name + " " + h.album + " " + h.singers).toLowerCase(Locale.ROOT);
        for (String w : Match.VERSION_WORDS) {
            if (Match.contains(on, w) && !Match.contains(mine, w)) return "version " + w;
            if (Match.isLanguageWord(w) && Match.contains(mine, w) && !Match.contains(on, w)) return "not " + w;
        }
        for (String w : COVER_WORDS) if (Match.contains(on, w) && !Match.contains(mine, w)) return "cover " + w;
        return Match.languageMismatch(title, h.name);
    }

    /** 去掉括号里的说明和 feat. 部分，比较歌名主体 */
    static String base(String s) {
        if (s == null) return "";
        String r = s, prev;
        do { prev = r; r = r.replaceAll("[(（\\[【《][^(（\\[【《)）\\]】》]*[)）\\]】》]", " "); } while (!r.equals(prev));
        r = r.replaceAll("(?i)\\s+(feat|ft)\\.?\\s.*$", "");
        r = r.replaceAll("\\s+-\\s+.*$", "");
        return r.trim().isEmpty() ? s : r;
    }

    static String norm(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC);
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    static List<String> splitSingers(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String p : s.split("\\s*(?:/|、|,|，|&|;|；|\\sfeat\\.?\\s|\\sft\\.?\\s|\\sx\\s|\\s×\\s)\\s*")) {
            String n = norm(p);
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }

    private static boolean singerOverlap(List<String> mine, String online) {
        if (mine.isEmpty()) return false;
        for (String o : splitSingers(online.replace(" / ", "/")))
            for (String m : mine) if (o.equals(m)) return true;
        return false;
    }

    // ---------------- 待确认 ----------------

    static final class Pending {
        /** 路径 → 理由码；notes：AI 给的说明 */
        private static Map<String, Integer> map;
        private static final Map<String, String> notes = new java.util.HashMap<>();

        private static File file() throws Exception {
            Application app = (Application) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            return new File(app.getFilesDir(), "reqqmusic_match_pending.tsv");
        }

        private static synchronized Map<String, Integer> load() {
            if (map != null) return map;
            map = new LinkedHashMap<>();
            try {
                File f = file();
                if (f.exists()) try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        String[] col = line.split("\t", 3);
                        if (col.length < 2) continue;
                        map.put(col[0], Integer.parseInt(col[1]));
                        if (col.length > 2 && !col[2].isEmpty()) notes.put(col[0], col[2]);
                    }
                }
            } catch (Throwable t) { Match.log("pending load", t); }
            return map;
        }

        private static synchronized void save() {
            try {
                File f = file(), tmp = new File(f.getPath() + ".tmp");
                try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                    for (Map.Entry<String, Integer> e : load().entrySet()) {
                        String n = notes.get(e.getKey());
                        w.write(e.getKey() + "\t" + e.getValue() + "\t" + (n == null ? "" : n.replaceAll("[\t\n\r]", " ")) + "\n");
                    }
                }
                if (!tmp.renameTo(f)) throw new IllegalStateException("rename failed");
            } catch (Throwable t) { Match.log("pending save", t); }
        }

        static synchronized boolean has(String path) { return load().containsKey(path); }
        static synchronized int count() { return load().size(); }
        static synchronized void put(String path, int reason, String note) {
            load().put(path, reason);
            if (note != null && !note.isEmpty()) notes.put(path, note); else notes.remove(path);
            save();
        }
        static synchronized void remove(String path) { notes.remove(path); if (load().remove(path) != null) save(); }
        static synchronized String note(String path) { load(); return notes.get(path); }
        static synchronized List<Map.Entry<String, Integer>> list() { return new ArrayList<>(load().entrySet()); }
    }

    /** 待确认列表：点一首 → 选“选择匹配结果”（打开匹配面板）或“不匹配此歌曲” */
    static void showPending(Activity a) {
        try { MatchUi.ensureRes(a); } catch (Throwable t) { Match.log("res", t); return; }
        List<Map.Entry<String, Integer>> list = Pending.list();
        if (list.isEmpty()) return;
        String[] items = new String[list.size()];
        for (int i = 0; i < items.length; i++) {
            String p = list.get(i).getKey();
            int r = list.get(i).getValue();
            int rs = r == R_SINGER ? R.string.match_reason_singer : r == R_MULTI ? R.string.match_reason_multi
                    : r == R_DURATION ? R.string.match_reason_duration : R.string.match_reason_ai;
            String n = Pending.note(p);
            items[i] = p.substring(p.lastIndexOf('/') + 1) + "\n" + MatchUi.t(rs) + (n == null ? "" : "\nAI：" + n);
        }
        new AlertDialog.Builder(a)
                .setTitle(MatchUi.t(R.string.match_pending_title))
                .setItems(items, (d, which) -> {
                    String path = list.get(which).getKey();
                    new AlertDialog.Builder(a)
                            .setTitle(path.substring(path.lastIndexOf('/') + 1))
                            .setItems(new String[]{MatchUi.t(R.string.match_pending_choose), MatchUi.t(R.string.match_pending_skip)}, (d2, w2) -> {
                                if (w2 == 0) {
                                    Object s = findSong(path);
                                    if (s != null) MatchUi.show(a, s, () -> {});
                                } else {
                                    Pins.put(path, 0L);
                                }
                            })
                            .show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static Object findSong(String path) {
        try {
            Object lib = Match.cl.loadClass("com.tencent.qqmusic.business.userdata.localsong.g").getMethod("s").invoke(null);
            List<?> all = (List<?>) XposedHelpers.callMethod(lib, "N");
            if (all != null) for (Object s : all) if (s != null && path.equals(Songs.path(s))) return s;
        } catch (Throwable t) { Match.log("find song", t); }
        return null;
    }
}
