package com.gxgloveyoimiya.reqqmusic;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.TextView;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 播放控件歌词的注音：系统播放控件只认纯文字，注音画不进去，所以分三段：
 * 1. 主进程 / 播放进程：整首注音完成后，把每句的注音合并写进 QQ音乐 数据目录的文件（{@link #save}）；
 *    App 在后台切歌时主进程不会加载歌词，播放进程自己接手整首注音并写文件，点进 App 也能直接复用缓存；
 * 2. QQ音乐 播放进程：把当前句写进媒体信息（标题）时，按标题查到注音，放进一个自定义字段 {@link #KEY}；
 * 3. 系统界面：播放卡片设置完歌名后，读这个字段，在卡片浮层上、歌名上方画假名（歌名文字本身不改）。
 * 自定义字段别的 App 和车机不认，不影响它们。
 */
final class ControlRuby {
    private ControlRuby() {}

    /** 媒体信息里的自定义字段：“起,止,读音;起,止,读音…”，位置按标题原文 */
    static final String KEY = "com.gxgloveyoimiya.reqqmusic.RUBY";
    /** 播放进程给 QQ音乐 的媒体信息打的标记：系统界面只缩小带这个标记的歌名，不动其他播放器 */
    static final String KEY_FIT = "com.gxgloveyoimiya.reqqmusic.FIT";
    private static final String FILE = "reqqmusic_control_ruby.tsv";
    private static final String MAIN_SIG_FILE = "reqqmusic_main_sig";
    private static final int MAX_CACHED_LINES = 1500;

    // ---------------- 1. 共享注音缓存：读写文件 ----------------

    /** 把最近几首歌（第一首是当前这首）每句的注音合并写进文件；在注音线程里调用。 */
    private static final Object SAVE_LOCK = new Object();
    private static final Object TABLE_LOCK = new Object();

    static void save(List<List<String>> songs, Map<String, List<Furigana.Ruby>> cache) {
        synchronized (SAVE_LOCK) {
            // 主进程和播放进程都会写这个文件：读旧内容、合并、写回整个过程要加跨进程的文件锁，否则后写的会冲掉先写的
            try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(new File(file().getPath() + ".lock").toPath(),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
                 java.nio.channels.FileLock ignored = ch.lock()) {
                saveLocked(songs, cache);
            } catch (Throwable t) {
                Log.w(Hook.TAG, "控件注音：写文件失败 " + t);
            }
        }
    }

    private static void saveLocked(List<List<String>> songs, Map<String, List<Furigana.Ruby>> cache) {
        try {
            LinkedHashMap<String, String> merged = new LinkedHashMap<>();
            for (List<String> song : songs) for (int li = 0; li < song.size(); li++) {
                String line = song.get(li);
                if (line.indexOf('\t') >= 0 || line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0 || merged.containsKey(line)) continue;
                List<Furigana.Ruby> rs = cache.get(line);
                if (rs == null || rs.isEmpty()) continue;
                String enc = encode(rs);
                if (enc.isEmpty()) continue;
                String parts = encodeParts(rs);
                merged.put(line, parts.isEmpty() ? enc : enc + "\t" + parts); // 第三列：合并词的原分段
                // 开头“歌名 - 歌手”行：暂停时媒体标题只显示歌名，顺手把纯歌名也存一份
                int dash = line.indexOf(" - ");
                if (li < 3 && dash > 0) {
                    String pure = line.substring(0, dash).trim();
                    int lead = pure.isEmpty() ? 0 : line.indexOf(pure);
                    if (!pure.isEmpty() && !merged.containsKey(pure)) {
                        List<Furigana.Ruby> sub = new ArrayList<>();
                        for (Furigana.Ruby r : rs) {
                            if (r.start >= lead && r.end <= lead + pure.length())
                                sub.add(new Furigana.Ruby(r.start - lead, r.end - lead, r.reading));
                        }
                        if (!sub.isEmpty()) merged.put(pure, encode(sub));
                    }
                }
            }
            // 保留文件里之前算过的歌（最多留 MAX_CACHED_LINES 行），切回旧歌或点进 App 时不用重算
            File f = file();
            if (f.exists()) {
                for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                    if (merged.size() >= MAX_CACHED_LINES) break;
                    int tab = l.indexOf('\t');
                    if (tab <= 0) continue;
                    String k = l.substring(0, tab);
                    if (!merged.containsKey(k)) merged.put(k, l.substring(tab + 1));
                }
            }
            StringBuilder b = new StringBuilder();
            int count = 0;
            for (Map.Entry<String, String> e : merged.entrySet()) {
                if (++count > MAX_CACHED_LINES) break;
                b.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
            }
            File tmp = new File(f.getPath() + ".tmp." + android.os.Process.myPid());
            Files.write(tmp.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(f)) {
                tmp.delete();
                Log.w(Hook.TAG, "控件注音：写文件失败");
            }
        } catch (Throwable t) {
            Log.w(Hook.TAG, "控件注音：写文件失败 " + t);
        }
    }

    /** 主进程收到新歌歌词时立刻打个标记，避免播放进程重复加载词典。 */
    static void markMainSong(String sig) {
        try {
            File f = sigFile();
            File tmp = new File(f.getPath() + ".tmp." + android.os.Process.myPid());
            Files.write(tmp.toPath(), sig.getBytes(StandardCharsets.UTF_8));
            tmp.renameTo(f);
        } catch (Throwable ignored) {
        }
    }

    /** 最近 5 秒内主进程是否已经接手了这首歌。 */
    private static boolean mainHandled(String sig) {
        try {
            File f = sigFile();
            if (!f.exists()) return false;
            if (System.currentTimeMillis() - f.lastModified() > 5000) return false;
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            return sig.equals(s);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 尝试直接从共享缓存文件把整首歌的注音装进 sentenceCache（比如后台切歌时播放进程已经算好了）。
     * 命中返回 true，调用方可跳过 1.5 秒延迟和词典加载，立刻显示注音。
     */
    static boolean loadSongInto(List<Object[]> lines, Map<String, List<Furigana.Ruby>> sentenceCache, List<String> outTexts) {
        try {
            int cjk = 0, kana = 0;
            for (Object[] l : lines) {
                String t = (String) l[0];
                boolean k = Kana.looksJapanese(t);
                if (k || Kana.hasKanji(t)) cjk++;
                if (k) kana++;
            }
            boolean jp = cjk > 0 && kana * 10 >= cjk * 3;
            if (!jp) return false;

            if (!songAlreadyCached(lines)) return false;
            Map<String, String> m = currentTable();

            outTexts.clear();
            for (Object[] l : lines) {
                String t = (String) l[0];
                outTexts.add(t);
                String enc = m.get(t);
                if (enc != null) sentenceCache.put(t, decode(enc, partsTable.get(t)));
                // 缓存里没有、但可能需要注音的行不写空结果，显示时由 App 按需补算
                else if (!Kana.hasRubyTarget(t)) sentenceCache.put(t, Collections.emptyList());
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String encode(List<Furigana.Ruby> rs) {
        StringBuilder b = new StringBuilder();
        for (Furigana.Ruby r : rs) {
            if (r.reading.isEmpty()) continue;
            if (b.length() > 0) b.append(';');
            b.append(r.start).append(',').append(r.end).append(',').append(r.reading);
        }
        return b.toString();
    }

    /**
     * 合并词的原分段（App 里折行把合并词切开时退回用）：“序号=起,止,读音/起,止,读音;…”，
     * 序号是该词在 encode 结果里的位置。
     */
    private static String encodeParts(List<Furigana.Ruby> rs) {
        StringBuilder b = new StringBuilder();
        int i = 0;
        for (Furigana.Ruby r : rs) {
            if (r.reading.isEmpty()) continue; // 和 encode 一样跳过，序号才对得上
            if (r.parts != null && !r.parts.isEmpty()) {
                if (b.length() > 0) b.append(';');
                b.append(i).append('=');
                for (int j = 0; j < r.parts.size(); j++) {
                    Furigana.Ruby x = r.parts.get(j);
                    if (j > 0) b.append('/');
                    b.append(x.start).append(',').append(x.end).append(',').append(x.reading);
                }
            }
            i++;
        }
        return b.toString();
    }

    private static List<Furigana.Ruby> decode(String enc, String parts) {
        List<Furigana.Ruby> out = decode(enc);
        if (parts == null || parts.isEmpty()) return out;
        for (String item : parts.split(";")) {
            int eq = item.indexOf('=');
            if (eq <= 0) continue;
            try {
                int i = Integer.parseInt(item.substring(0, eq));
                if (i < 0 || i >= out.size()) continue;
                List<Furigana.Ruby> ps = decode(item.substring(eq + 1).replace('/', ';'));
                Furigana.Ruby r = out.get(i);
                if (!ps.isEmpty()) out.set(i, new Furigana.Ruby(r.start, r.end, r.reading, ps));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private static List<Furigana.Ruby> decode(String enc) {
        List<Furigana.Ruby> out = new ArrayList<>();
        if (enc == null || enc.isEmpty()) return out;
        for (String part : enc.split(";")) {
            String[] x = part.split(",", 3);
            if (x.length < 3) continue;
            try {
                out.add(new Furigana.Ruby(Integer.parseInt(x[0]), Integer.parseInt(x[1]), x[2]));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private static File file() throws Exception {
        android.app.Application app = (android.app.Application) Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication").invoke(null);
        return new File(app.getFilesDir(), FILE);
    }

    private static File sigFile() throws Exception {
        android.app.Application app = (android.app.Application) Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication").invoke(null);
        return new File(app.getFilesDir(), MAIN_SIG_FILE);
    }

    // ---------------- 2. 播放进程：给媒体信息加字段 + 后台切歌兜底注音 ----------------

    private static volatile Map<String, String> table = new HashMap<>();
    /** 行 → 合并词的原分段（只主进程命中缓存时用） */
    private static volatile Map<String, String> partsTable = new HashMap<>();
    private static volatile String tableStamp = "";
    private static volatile boolean reloading;
    private static Handler mainHandler;
    private static volatile String lastPlayerSong;
    private static volatile MediaSession lastSession;
    private static volatile MediaMetadata lastRawMeta;
    private static final ThreadLocal<Boolean> reemitting = new ThreadLocal<>();

    static void initPlayer(ClassLoader cl) {
        XposedHelpers.findAndHookMethod("android.media.session.MediaSession", null, "setMetadata", MediaMetadata.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                MediaMetadata md = (MediaMetadata) p.args[0];
                if (md == null) return;
                String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                if (title == null || title.isEmpty()) return;
                if (!Boolean.TRUE.equals(reemitting.get())) {
                    lastSession = (MediaSession) p.thisObject;
                    lastRawMeta = md;
                }
                String enc = lookup(title);
                if (enc == null) return;
                p.args[0] = withRuby(md, enc);
            }
        });
        hookPlayerLyrics(cl);
        Log.i(Hook.TAG, "控件注音：播放进程已挂钩");
    }

    /**
     * 给 MediaMetadata 附加注音字段。
     * 不能直接用 new MediaMetadata.Builder(md)：Android 14+ 中从 MediaMetadataCompat
     * 反序列化出的 MediaMetadata 其 mBitmapDimensionLimit 可能为 0，
     * Builder(md) 构造器会把封面按该上限缩成 1x1 纯色方块。
     * 改用无参 Builder + 复制原始 Bundle，完整保留原封面位图。
     */
    /** 播放进程：给媒体信息打上“可缩小字号”的标记（“拆分播放控件中的长句”开启时） */
    static void markFit() {
        XposedHelpers.findAndHookMethod("android.media.session.MediaSession", null, "setMetadata", MediaMetadata.class, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                MediaMetadata md = (MediaMetadata) p.args[0];
                if (md == null || md.containsKey(KEY_FIT) || !isLyricLine(md)) return; // 只给正经歌词行打标记
                p.args[0] = withExtra(md, KEY_FIT, "1");
            }
        });
    }

    /** 当前这首歌的歌词行（拆分后），播放进程里用来认出“歌名一栏现在是歌词” */
    private static volatile java.util.Set<String> lyricLines = java.util.Collections.emptySet();

    private static void rememberLines(Object k) {
        try {
            java.util.Set<String> set = new java.util.HashSet<>();
            for (Object u : (List<?>) XposedHelpers.getObjectField(k, "e")) {
                Object t = XposedHelpers.getObjectField(u, "a");
                if (t instanceof String) set.add(((String) t).trim());
            }
            lyricLines = set;
        } catch (Throwable ignored) {
        }
    }

    /**
     * 歌名一栏这时显示的是不是一行正经歌词：必须是当前歌词里的某一行。
     * 暂停、刚切歌时显示的是歌名本身，不在歌词里；署名、版权声明、“歌名 - 歌手”等信息行也不算。
     */
    private static boolean isLyricLine(MediaMetadata md) {
        String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (title == null || title.trim().isEmpty() || !lyricLines.contains(title.trim())) return false;
        return isPlainLine(title);
    }

    /** 不是信息行（系统界面里只有这句文字可看） */
    private static boolean isPlainLine(String t) {
        return !isInfoLine(t) && !t.contains(" - ");
    }

    private static MediaMetadata withRuby(MediaMetadata md, String enc) {
        return withExtra(md, KEY, enc);
    }

    private static MediaMetadata withExtra(MediaMetadata md, String key, String val) {
        try {
            android.os.Bundle orig = (android.os.Bundle) XposedHelpers.getObjectField(md, "mBundle");
            if (orig != null) {
                MediaMetadata.Builder b = new MediaMetadata.Builder();
                XposedHelpers.setObjectField(b, "mBundle", new android.os.Bundle(orig));
                return b.putString(key, val).build();
            }
        } catch (Throwable t) {
            Log.w(Hook.TAG, "控件注音：复制媒体信息失败 " + t);
        }
        return new MediaMetadata.Builder(md).putString(key, val).build();
    }

    /**
     * 挂钩播放进程的歌词加载：App 在后台切歌时主进程不加载歌词，
     * 播放进程等 300ms 确认主进程没接手且缓存未命中后，直接整首注音并写共享缓存。
     */
    private static void hookPlayerLyrics(ClassLoader cl) {
        Class<?> bean = XposedHelpers.findClassIfExists("com.tencent.qqmusic.business.lyricnew.load.model.b", cl);
        Class<?> lyric = XposedHelpers.findClassIfExists("com.lyricengine.base.k", cl);
        if (bean == null || lyric == null) {
            Log.w(Hook.TAG, "控件注音：播放进程找不到歌词加载类");
            return;
        }
        final Handler h = new Handler(Looper.getMainLooper());
        XposedBridge.hookAllConstructors(bean, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                Object[] a = p.args;
                if (a == null || a.length < 4) return;
                Object lrc = a[1], roma = a[3];
                if (!lyric.isInstance(lrc)) return;
                final List<Object[]> lines = Hook.sentences(lrc);
                final List<Object[]> romaLines = lyric.isInstance(roma) ? Hook.sentences(roma) : Collections.emptyList();
                if (lines.isEmpty()) return;
                final String sig = lines.size() + "|" + romaLines.size() + "|" + lines.get(0)[0] + "|" + lines.get(lines.size() - 1)[0];
                if (sig.equals(lastPlayerSong)) return;
                lastPlayerSong = sig;

                h.postDelayed(() -> Hook.runInWorker(() -> {
                    if (!sig.equals(lastPlayerSong)) return; // 已经又切歌了
                    if (mainHandled(sig)) return; // 前台由主进程负责，不重复加载词典
                    if (songAlreadyCached(lines)) {
                        reemitCurrentIfMatched();
                        return;
                    }
                    long t = System.currentTimeMillis();
                    Hook.annotateSong(lines, romaLines);
                    Log.i(Hook.TAG, "控件注音：后台整首注音完成，耗时 " + (System.currentTimeMillis() - t) + "ms");
                    reemitCurrentIfMatched();
                    Hook.scheduleRelease();
                }), 1200);
            }
        });
    }

    /** 刚注完音后，如果当前正在显示的那一句刚好有了注音，补发一次元数据让通知栏立刻刷出假名；只在注音线程调用 */
    private static void reemitCurrentIfMatched() {
        MediaSession s = lastSession;
        MediaMetadata md = lastRawMeta;
        if (s == null || md == null) return;
        String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (title == null || title.isEmpty()) return;
        if (currentTable().get(title) == null) return; // 在注音线程里调用，可以读文件
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        mainHandler.post(() -> {
            if (lastRawMeta != md || lastSession != s) return; // 这期间已经换了一句
            reemitting.set(Boolean.TRUE);
            try {
                s.setMetadata(md);
            } catch (Throwable ignored) {
            } finally {
                reemitting.set(Boolean.FALSE);
            }
        });
    }

    private static boolean songAlreadyCached(List<Object[]> lines) {
        Map<String, String> m = currentTable();
        if (m.isEmpty()) return false;
        int need = 0, hit = 0;
        for (int i = 0; i < lines.size(); i++) {
            String t = (String) lines.get(i)[0];
            if (!Kana.hasRubyTarget(t)) continue;
            if (i < 3 && t.indexOf(" - ") > 0) continue; // 标题行可能含未查到的人名，不计入门槛
            if (Furigana.isCredit(t)) continue;
            if (!Kana.looksJapanese(t) && Kana.hasChineseOnly(t)) continue;
            need++;
            if (m.containsKey(t)) hit++;
        }
        return need > 0 && hit * 100 >= need * 85; // 至少 85% 的含汉字歌词行都在缓存里，才算整首命中
    }

    /** 文件的 inode + 修改时间（毫秒）+ 大小；同秒内连续写文件时只看 lastModified 会漏掉变化 */
    private static String fileStamp() throws Exception {
        File f = file();
        if (!f.exists()) return "";
        BasicFileAttributes attr = Files.readAttributes(f.toPath(), BasicFileAttributes.class);
        return attr.fileKey() + "|" + attr.lastModifiedTime().toMillis() + "|" + attr.size();
    }

    /** 读出最新的表（文件变了就重读）；会读文件、可能还要拆长句，不要在主线程调用 */
    private static Map<String, String> currentTable() {
        synchronized (TABLE_LOCK) {
            try {
                return reloadTable();
            } catch (Throwable e) {
                return table;
            }
        }
    }

    private static Map<String, String> reloadTable() throws Exception {
        {
            String stamp = fileStamp();
            if (stamp.isEmpty()) {
                table = new HashMap<>();
                partsTable = new HashMap<>();
                tableStamp = "";
                return table;
            }
            File f = file();
            if (!stamp.equals(tableStamp)) {
                Map<String, String> m = new HashMap<>(), pm = new HashMap<>();
                for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                    int tab = l.indexOf('\t');
                    if (tab <= 0) continue;
                    String k = l.substring(0, tab), enc = l.substring(tab + 1);
                    int tab2 = enc.indexOf('\t');
                    if (tab2 >= 0) {
                        pm.put(k, enc.substring(tab2 + 1));
                        enc = enc.substring(0, tab2);
                    }
                    m.put(k, enc);
                    // 开了长句拆分时，为通知栏拆出的各段生成对应注音（每行的拆法记下来，文件更新时不用重算）
                    if (!splitOn) continue;
                    List<Segment> segs = splitMemo.get(k);
                    if (segs == null && !splitMemo.containsKey(k)) {
                        if (splitMemo.size() > 4000) splitMemo.clear();
                        segs = splitJapaneseLine(k);
                        splitMemo.put(k, segs);
                    }
                    if (segs != null) {
                        for (Segment seg : segs) {
                            String encSeg = sliceEncoded(enc, seg.start, seg.end);
                            if (!encSeg.isEmpty() && !m.containsKey(seg.text)) m.put(seg.text, encSeg);
                        }
                    }
                }
                table = m;
                partsTable = pm;
                tableStamp = stamp;
            }
        }
        return table;
    }

    /** 长句拆分已挂钩（只在播放进程、开关开启时为 true） */
    private static volatile boolean splitOn;
    /** 歌词行 → 拆分结果（null 表示不拆）；只在 currentTable 里（已加锁）读写 */
    private static final Map<String, List<Segment>> splitMemo = new HashMap<>();

    /**
     * 查一行的注音。在 setMetadata 里调用（可能是播放进程主线程），所以只读内存里的表；
     * 文件变了就交给注音线程重读，读完补发一次当前这句。
     */
    private static String lookup(String title) {
        try {
            if (!reloading && !fileStamp().equals(tableStamp)) {
                reloading = true;
                Hook.runInWorker(() -> {
                    try {
                        currentTable();
                    } finally {
                        reloading = false;
                    }
                    reemitCurrentIfMatched();
                });
            }
        } catch (Throwable ignored) {
        }
        return table.get(title);
    }

    // ---------------- 2.5 通知栏日文/英文长句均匀拆分为多段 ----------------

    /** 通知栏单行可完整显示的视觉宽度上限（以当前系统字体 1 个全角汉字宽为 1.0 计） */
    private static final float REMOTE_MAX_WIDTH_JP = 10.8f;
    private static final float REMOTE_MAX_WIDTH_EN = 9.5f;
    private static final int REMOTE_MAX_PARTS = 5;

    private static Paint measurePaint;
    private static float measureEm = 0f;

    /** 用当前系统默认粗体（与通知栏标题一致）实测字符宽度，自动适配宽体/自定义字体 */
    private static synchronized float measureWithSystemFont(String s, int from, int to) {
        if (measurePaint == null) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextSize(100f);
            p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            float em = p.measureText("漢");
            measurePaint = p;
            measureEm = em > 10f ? em : 100f;
        }
        return measurePaint.measureText(s, from, to) / measureEm;
    }

    static final class Segment {
        final String text;
        final int start, end;
        final float width;

        Segment(String text, int start, int end, float width) {
            this.text = text;
            this.start = start;
            this.end = end;
            this.width = width;
        }
    }

    private static final class CutCand {
        final int rs, re;
        final float cost;
        final float minSide;

        CutCand(int rs, int re, float cost, float minSide) {
            this.rs = rs;
            this.re = re;
            this.cost = cost;
            this.minSide = minSide;
        }
    }

    /** 计算子串的视觉宽度（优先用系统字体实测，异常时回退字符经验表） */
    private static float visualWidth(String s, int from, int to) {
        if (to <= from) return 0f;
        try {
            return measureWithSystemFont(s, from, to);
        } catch (Throwable ignored) {
        }
        float w = 0f;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\t') w += 0.35f;
            else if ("ilIjtf1'!|.,:;".indexOf(c) >= 0) w += 0.40f;
            else if (c == 'm' || c == 'w' || c == 'M' || c == 'W') w += 0.92f;
            else if (c >= 'A' && c <= 'Z') w += 0.78f;
            else if (c <= 0x007F || (c >= 0xFF61 && c <= 0xFF9F)) w += 0.66f;
            else if ((c >= 0x3000 && c <= 0x9FFF) || (c >= 0xF900 && c <= 0xFAFF) || (c >= 0xFF00 && c <= 0xFFEF)) w += 1.0f;
            else w += 0.75f;
        }
        return w;
    }

    /**
     * 通用 N 段动态规划均匀切分器：
     * 按总宽度自动确定段数 k（2..REMOTE_MAX_PARTS），在保证每段不超出 maxW 的前提下，
     * 尽量让各段长度均匀并落在标点/助词/从句等自然边界上；若 k 段仍有溢出则自动尝试 k+1 段。
     */
    private static List<Segment> solveNWaySplit(String line, int ts, int te, List<CutCand> cands, float defaultMinSide, float maxW) {
        if (cands == null || cands.isEmpty()) return null;
        float totalW = visualWidth(line, ts, te);
        int kInit = Math.max(2, Math.min(REMOTE_MAX_PARTS, (int) Math.ceil(totalW / maxW)));

        List<Segment> best = runDpSplit(line, ts, te, cands, totalW, kInit, defaultMinSide, maxW);
        float bestMax = maxSegmentWidth(best);
        while ((best == null || bestMax > maxW) && kInit < REMOTE_MAX_PARTS) {
            kInit++;
            List<Segment> alt = runDpSplit(line, ts, te, cands, totalW, kInit, defaultMinSide, maxW);
            float altMax = maxSegmentWidth(alt);
            if (alt != null && (best == null || altMax < bestMax)) {
                best = alt;
                bestMax = altMax;
            } else {
                break;
            }
        }
        // 若因候选点不足导致无解，降级尝试更少段数
        for (int k = Math.min(kInit - 1, REMOTE_MAX_PARTS - 1); best == null && k >= 2; k--) {
            best = runDpSplit(line, ts, te, cands, totalW, k, defaultMinSide, maxW);
        }
        return best;
    }

    private static float maxSegmentWidth(List<Segment> segs) {
        if (segs == null || segs.isEmpty()) return Float.MAX_VALUE;
        float mx = 0f;
        for (Segment s : segs) if (s.width > mx) mx = s.width;
        return mx;
    }

    private static List<Segment> runDpSplit(String line, int ts, int te, List<CutCand> cands, float totalW, int k, float defaultMinSide, float maxW) {
        int m = cands.size() + 2; // 0 = start, 1..cands.size() = cuts, m-1 = end
        if (m - 1 < k) return null;

        float ideal = totalW / k;
        final float INF = 1e18f;
        float[][] dp = new float[k + 1][m];
        int[][] parent = new int[k + 1][m];
        for (int p = 0; p <= k; p++) {
            java.util.Arrays.fill(dp[p], INF);
            java.util.Arrays.fill(parent[p], -1);
        }
        dp[0][0] = 0f;

        for (int p = 1; p <= k; p++) {
            int jStart = (p == k) ? (m - 1) : p;
            int jEnd = (p == k) ? (m - 1) : (m - 1 - (k - p));
            for (int j = jStart; j <= jEnd; j++) {
                int segEnd = (j == m - 1) ? te : cands.get(j - 1).rs;
                float cutPen = (p == k) ? 0f : cands.get(j - 1).cost;
                float jMin = (p == k) ? defaultMinSide : cands.get(j - 1).minSide;
                for (int prev = p - 1; prev < j; prev++) {
                    if (dp[p - 1][prev] >= INF) continue;
                    int segStart = (prev == 0) ? ts : cands.get(prev - 1).re;
                    if (segEnd <= segStart) continue;
                    float prevMin = (prev == 0) ? defaultMinSide : cands.get(prev - 1).minSide;
                    float minSide = Math.max(jMin, prevMin);
                    float w = visualWidth(line, segStart, segEnd);
                    if (w < minSide) continue;
                    float ov = Math.max(0f, w - maxW);
                    float diff = w - ideal;
                    float sc = dp[p - 1][prev]
                            + ov * ov * 10.0f + ov * 8.0f
                            + diff * diff * 0.35f + Math.abs(diff) * 0.4f
                            + cutPen;
                    if (sc < dp[p][j]) {
                        dp[p][j] = sc;
                        parent[p][j] = prev;
                    }
                }
            }
        }

        if (dp[k][m - 1] >= INF) return null;
        int[] idxs = new int[k + 1];
        int cur = m - 1;
        for (int p = k; p >= 0; p--) {
            idxs[p] = cur;
            cur = (p > 0) ? parent[p][cur] : -1;
        }
        List<Segment> res = new ArrayList<>(k);
        for (int t = 0; t < k; t++) {
            int a = (idxs[t] == 0) ? ts : cands.get(idxs[t] - 1).re;
            int b = (idxs[t + 1] == m - 1) ? te : cands.get(idxs[t + 1] - 1).rs;
            res.add(new Segment(line.substring(a, b), a, b, visualWidth(line, a, b)));
        }
        return res;
    }

    private static boolean isSplitSpace(char c) {
        return c == ' ' || c == '\u3000' || c == '\t';
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static boolean isKanjiChar(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF) || c == '々';
    }

    private static boolean isHiraChar(char c) {
        return c >= 0x3041 && c <= 0x3096;
    }

    private static boolean isKataChar(char c) {
        return (c >= 0x30A1 && c <= 0x30FA) || c == 'ー';
    }

    private static final String PUNCT_AFTER = "、。！？!?,.…・―—」』）)";
    private static final String[] MULTI_PARTICLES = {
            "けれど", "ながら", "ばかり", "くらい", "ぐらい", "だって",
            "から", "まで", "より", "けど", "のに", "ので", "ても", "でも",
            "って", "だけ", "しか", "たら", "なら", "つつ"
    };
    private static final String SINGLE_PARTICLES = "はがをにでともへやの";
    private static final String NO_START_CHARS = "、。！？!?,.…・―—」』）)ーっゃゅょぁぃぅぇぉッャュョァィゥェォ";
    private static final String MULTI_BAD_NEXT = "はがをにでともへのだなじしよねさかけ";
    private static final String TTE_EXTRA_BAD_NEXT = "たているくきみあお";

    /**
     * 判断一条日文歌词是否过长且有合理切分点；若满足则均匀拆成 2..4 段。
     * 优先在空格处切分；若无合适空格，再兜底尝试在标点、助词或て/で形边界切分（宁缺毋滥）。
     * 只针对日文歌词（含假名，或不含简体专用字的汉字行，跳过署名行）。
     */
    static List<Segment> splitJapaneseLine(String line) {
        if (line == null || line.isEmpty()) return null;
        if (Furigana.isCredit(line)) return null;
        if (!Kana.looksJapanese(line) && (!Kana.hasKanji(line) || Kana.hasChineseOnly(line))) return null;

        int n = line.length();
        int ts = 0, te = n;
        while (ts < te && isSplitSpace(line.charAt(ts))) ts++;
        while (te > ts && isSplitSpace(line.charAt(te - 1))) te--;
        if (te - ts < 6) return null;
        if (visualWidth(line, ts, te) <= REMOTE_MAX_WIDTH_JP) return null;

        // 1. 优先在空格处切
        List<Segment> res = splitAtSpaces(line, ts, te);
        if (res != null) return res;

        // 2. 无空格兜底：仅在标点、助词或て/で形边界切分，绝不硬拆词中
        return splitByPunctOrParticle(line, ts, te);
    }

    /**
     * 中文长句：只在空格处切（中文歌词习惯用空格分句；没有空格就不拆，不在字中间硬切）。
     * 跳过署名行；宽度上限和日文一样按全角字算。
     */
    static List<Segment> splitChineseLine(String line) {
        if (line == null || line.isEmpty()) return null;
        if (Furigana.isCredit(line) || isZhCredit(line) || !Kana.hasKanji(line)) return null;
        int ts = 0, te = line.length();
        while (ts < te && isSplitSpace(line.charAt(ts))) ts++;
        while (te > ts && isSplitSpace(line.charAt(te - 1))) te--;
        if (te - ts < 6) return null;
        if (visualWidth(line, ts, te) <= REMOTE_MAX_WIDTH_JP) return null;
        return splitAtSpaces(line, ts, te);
    }

    /**
     * 中文长句没有空格时：先看标点，再看演唱停顿（逐字歌词里两个字之间明显更长的空档，
     * 通常是换气、断句的地方）。都没有就不拆，不在字中间硬切。u 是这句歌词对象（取逐字时间 u.g）。
     */
    static List<Segment> splitChineseNoSpace(String line, Object u) {
        if (line == null || line.isEmpty() || !Kana.hasKanji(line)) return null;
        int ts = 0, te = line.length();
        while (ts < te && isSplitSpace(line.charAt(ts))) ts++;
        while (te > ts && isSplitSpace(line.charAt(te - 1))) te--;
        if (te - ts < 6) return null;
        if (visualWidth(line, ts, te) <= REMOTE_MAX_WIDTH_JP) return null;

        java.util.TreeMap<Integer, Float> cost = new java.util.TreeMap<>(); // 切点位置 → 代价（越小越好）
        // 1. 标点后
        for (int i = ts + 1; i < te; i++) {
            if ("，、。！？；,!?;…".indexOf(line.charAt(i - 1)) >= 0 && NO_START_CHARS.indexOf(line.charAt(i)) < 0)
                cost.put(i, -2.5f);
        }
        // 2. 演唱停顿：字与字之间的空档明显长于这句的一般水平（中位数的 2.5 倍，且至少 150ms）
        try {
            Object g = u == null ? null : XposedHelpers.getObjectField(u, "g");
            if (g instanceof List && ((List<?>) g).size() >= 4) {
                List<?> chars = (List<?>) g;
                int n = chars.size();
                long[] gap = new long[n - 1];
                int[] at = new int[n - 1];
                for (int i = 0; i + 1 < n; i++) {
                    Object a = chars.get(i), b = chars.get(i + 1);
                    long endA = ((Number) XposedHelpers.getObjectField(a, "a")).longValue()
                            + ((Number) XposedHelpers.getObjectField(a, "b")).longValue();
                    gap[i] = ((Number) XposedHelpers.getObjectField(b, "a")).longValue() - endA;
                    at[i] = ((Number) XposedHelpers.getObjectField(b, "c")).intValue();
                }
                long[] sorted = gap.clone();
                java.util.Arrays.sort(sorted);
                long median = Math.max(0, sorted[sorted.length / 2]);
                long threshold = Math.max(150, median * 5 / 2);
                for (int i = 0; i < gap.length; i++) {
                    int pos = at[i];
                    if (gap[i] < threshold || pos <= ts || pos >= te) continue;
                    char nx = line.charAt(pos);
                    if (isSplitSpace(nx) || NO_START_CHARS.indexOf(nx) >= 0 || ZH_NO_START.indexOf(nx) >= 0) continue;
                    float c = -Math.min(3f, gap[i] / 200f);
                    Float old = cost.get(pos);
                    cost.put(pos, old == null ? c : Math.min(old, c) - 0.5f); // 标点和停顿重合，更可靠
                }
            }
        } catch (Throwable ignored) {
        }
        if (cost.isEmpty()) return null;
        List<CutCand> cands = new ArrayList<>();
        for (Map.Entry<Integer, Float> e : cost.entrySet()) cands.add(new CutCand(e.getKey(), e.getKey(), e.getValue(), 3.0f));
        return solveNWaySplit(line, ts, te, cands, 3.0f, REMOTE_MAX_WIDTH_JP);
    }

    /** 歌曲信息行里才会出现的词：版权声明、出品发行、公司名等 */
    private static final String[] INFO_WORDS = {"著作权", "版权", "未经", "授权", "翻唱", "翻录", "商用", "商业化",
            "纯音乐", "出品", "发行", "监制", "企划", "统筹", "有限公司", "工作室", "℗", "©", "Records", "Entertainment"};

    /**
     * 歌曲信息行（作词作曲等署名、出品公司、版权声明、开头的“歌名 - 歌手”）：
     * 播放控件里不拆、也不缩小字号。引言、旁白这类有内容的句子不算，照常处理。
     */
    static boolean isInfoLine(String line) {
        if (line == null || line.isEmpty()) return false;
        if (Furigana.isCredit(line) || isZhCredit(line)) return true;
        for (String w : INFO_WORDS) if (line.contains(w)) return true;
        return false;
    }

    /** 中文署名行：开头 30 个字以内有冒号（职务：名单）。正常歌词行几乎不带冒号 */
    private static boolean isZhCredit(String line) {
        int c = line.indexOf('：');
        if (c < 0) c = line.indexOf(':');
        return c > 0 && c <= 30;
    }

    /** 中文里不该出现在一段开头的字：语气词、结构助词等（切在它们前面会把“的眼眸”这类甩到下一段） */
    private static final String ZH_NO_START = "的了着过吗呢吧啊呀哦么嘛地得";

    /** 收集空格切分点（括号、引号里的尽量不切），均匀拆成几段；找不到合适的拆法返回 null */
    private static List<Segment> splitAtSpaces(String line, int ts, int te) {
        List<CutCand> spaceCands = new ArrayList<>();
        int quoteDepth = 0;
        int i = ts;
        while (i < te) {
            char ch = line.charAt(i);
            if (!isSplitSpace(ch)) {
                if ("「『（(".indexOf(ch) >= 0) quoteDepth++;
                else if ("」』）)".indexOf(ch) >= 0 && quoteDepth > 0) quoteDepth--;
                i++;
                continue;
            }
            int rs = i;
            while (i < te && isSplitSpace(line.charAt(i))) i++;
            int re = i;
            if (rs <= ts || re >= te) continue;

            float cost = 0f;
            boolean wideSpace = (re - rs >= 2) || line.charAt(rs) == '\u3000';
            char prev = line.charAt(rs - 1);
            char next = line.charAt(re);
            if (wideSpace || PUNCT_AFTER.indexOf(prev) >= 0) cost -= 1.8f;
            if ("」』）)".indexOf(next) >= 0) cost += 6.0f;
            else if (quoteDepth > 0) cost += 4.0f;
            if (isAsciiLetter(prev) && isAsciiLetter(next)) cost += 2.5f;
            spaceCands.add(new CutCand(rs, re, cost, 2.0f));
        }
        return solveNWaySplit(line, ts, te, spaceCands, 2.0f, REMOTE_MAX_WIDTH_JP);
    }

    private static List<Segment> splitByPunctOrParticle(String line, int ts, int te) {
        List<CutCand> cands = new ArrayList<>();
        int quoteDepth = "「『（(".indexOf(line.charAt(ts)) >= 0 ? 1 : 0; // 循环从第 2 个字起看前一个字，第 1 个字在这里计入

        for (int cut = ts + 2; cut <= te - 2; cut++) {
            char prev = line.charAt(cut - 1);
            if (cut - 1 == ts) { /* 已在循环前计入 */ } else if ("「『（(".indexOf(prev) >= 0) quoteDepth++;
            else if ("」』）)".indexOf(prev) >= 0 && quoteDepth > 0) quoteDepth--;

            char nxt = line.charAt(cut);
            if (NO_START_CHARS.indexOf(nxt) >= 0 || isSplitSpace(nxt)) continue;

            boolean matched = false;
            boolean isNoParticle = false;
            float bonus = 0f;

            if (PUNCT_AFTER.indexOf(prev) >= 0) {
                matched = true;
                bonus = -2.5f;
            } else {
                // 多字助词/接续词（けれど/ながら/から/まで/けど/のに/ので/ても/でも/って/だけ 等）
                String mpFound = null;
                for (String mp : MULTI_PARTICLES) {
                    int mlen = mp.length();
                    if (cut - ts >= mlen + 1 && line.regionMatches(cut - mlen, mp, 0, mlen)) {
                        char beforeMp = line.charAt(cut - mlen - 1);
                        if (isKanjiChar(beforeMp) || isHiraChar(beforeMp) || isKataChar(beforeMp)) {
                            mpFound = mp;
                            break;
                        }
                    }
                }
                if (mpFound != null) {
                    boolean skipMp = false;
                    if ("なら".equals(mpFound) && cut - ts >= 4 && line.regionMatches(cut - 4, "さよなら", 0, 4)) {
                        skipMp = true;
                    } else if (MULTI_BAD_NEXT.indexOf(nxt) >= 0) {
                        skipMp = true;
                    } else if ("って".equals(mpFound) && TTE_EXTRA_BAD_NEXT.indexOf(nxt) >= 0) {
                        skipMp = true;
                    }
                    if (!skipMp) {
                        matched = true;
                        bonus = (isKanjiChar(nxt) || isKataChar(nxt) || "「『（(".indexOf(nxt) >= 0) ? -1.5f : -0.5f;
                    }
                }

                // 单字助词（は/が/を/に/で/と/も/へ/や/の）
                if (!matched && SINGLE_PARTICLES.indexOf(prev) >= 0) {
                    char beforePrev = (cut - 2 >= ts) ? line.charAt(cut - 2) : 0;
                    boolean skipSingle = false;
                    if (prev == 'の' && ("こそあど".indexOf(beforePrev) >= 0
                            || (cut + 3 <= te && line.regionMatches(cut, "間にか", 0, 3)))) {
                        skipSingle = true;
                    } else if (prev == 'で' && nxt == '来') {
                        skipSingle = true;
                    }
                    if (!skipSingle) {
                        if (isKanjiChar(nxt) || isKataChar(nxt) || "「『（(".indexOf(nxt) >= 0 || isAsciiLetter(nxt)) {
                            matched = true;
                            isNoParticle = (prev == 'の');
                            bonus = isNoParticle ? 2.0f : -1.0f;
                        } else if (prev == 'を' && isHiraChar(nxt) && nxt != 'っ' && nxt != 'ん') {
                            matched = true;
                            bonus = -0.5f;
                        }
                    }
                }

                // て/で形接续：仅在后接汉字/片假名/引号且非补助动词“来”时切分
                if (!matched && (prev == 'て' || prev == 'で')) {
                    if (nxt != '来' && (isKanjiChar(nxt) || isKataChar(nxt) || "「『（(".indexOf(nxt) >= 0)) {
                        matched = true;
                        bonus = -0.3f;
                    }
                }
            }

            if (!matched) continue;
            float cost = bonus + (quoteDepth > 0 ? 4.0f : 0f);
            cands.add(new CutCand(cut, cut, cost, isNoParticle ? 4.0f : 3.0f));
        }
        return solveNWaySplit(line, ts, te, cands, 3.0f, REMOTE_MAX_WIDTH_JP);
    }

    private static final java.util.HashSet<String> EN_CLAUSE_START = new java.util.HashSet<>(java.util.Arrays.asList(
            "and", "but", "or", "so", "yet", "because", "cause", "when", "while", "where",
            "if", "though", "although", "until", "til", "unless", "before", "after", "since",
            "that", "which", "who", "whom", "whose", "what", "how", "why", "then", "than", "as"
    ));
    private static final java.util.HashSet<String> EN_PREP_START = new java.util.HashSet<>(java.util.Arrays.asList(
            "in", "on", "at", "to", "for", "with", "from", "into", "onto", "over", "under",
            "through", "across", "about", "around", "without", "within", "between", "behind",
            "beyond", "beneath", "beside", "above", "below", "against", "toward", "towards", "like"
    ));
    private static final java.util.HashSet<String> EN_BIND_PREV = new java.util.HashSet<>(java.util.Arrays.asList(
            "a", "an", "the", "my", "your", "his", "her", "its", "our", "their",
            "this", "that", "these", "those", "to", "of", "in", "on", "at", "for",
            "with", "by", "from", "into", "no", "not", "very", "so", "too", "as",
            "dont", "cant", "wont", "im", "youre", "were", "theyre", "its", "hes", "shes",
            "ill", "youll", "ive", "youve", "id", "youd", "isnt", "arent", "wasnt", "werent"
    ));

    private static boolean looksEnglishLine(String s) {
        if (s == null || s.isEmpty()) return false;
        if (Kana.looksJapanese(s) || Kana.hasKanji(s)) return false;
        int letters = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0xAC00 && c <= 0xD7AF) return false; // 排除韩文
            if (isAsciiLetter(c)) letters++;
        }
        return letters >= 2;
    }

    private static boolean isEnglishCredit(String s) {
        if (s == null) return false;
        String t = s.trim().toLowerCase(java.util.Locale.ROOT);
        int colon = t.indexOf(':');
        if (colon < 0) colon = t.indexOf('：');
        if (colon > 0 && colon <= 24) {
            String head = t.substring(0, colon).trim();
            if (head.contains("lyric") || head.contains("compos") || head.contains("arrang")
                    || head.contains("produc") || head.contains("vocal") || head.contains("mix")
                    || head.contains("master") || head.contains("guitar") || head.contains("piano")
                    || head.contains("drum") || head.contains("bass") || head.contains("string")
                    || head.contains("record") || head.contains("music") || head.contains("words")
                    || head.contains("singer") || head.contains("artist")) {
                return true;
            }
        }
        return t.startsWith("written by ") || t.startsWith("composed by ")
                || t.startsWith("produced by ") || t.startsWith("arranged by ")
                || t.startsWith("lyrics by ") || t.startsWith("music by ")
                || t.startsWith("performed by ");
    }

    private static String extractWordClean(String s, int from, int to) {
        StringBuilder sb = new StringBuilder(to - from);
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') sb.append((char) (c + 32));
            else if (c >= 'a' && c <= 'z') sb.append(c);
        }
        return sb.toString();
    }

    /**
     * 判断一条英文歌词是否过长且有合理空格切分点；按词边界均匀拆成 2..4 段。
     * 优先在标点后、从句连词/介词前切分，避免把冠词/介词/代词缩写与其修饰词劈开。
     */
    static List<Segment> splitEnglishLine(String line) {
        if (line == null || line.isEmpty()) return null;
        if (Furigana.isCredit(line) || isEnglishCredit(line)) return null;
        if (!looksEnglishLine(line)) return null;

        int n = line.length();
        int ts = 0, te = n;
        while (ts < te && isSplitSpace(line.charAt(ts))) ts++;
        while (te > ts && isSplitSpace(line.charAt(te - 1))) te--;
        if (te - ts < 10) return null;
        if (visualWidth(line, ts, te) <= REMOTE_MAX_WIDTH_EN) return null;

        List<CutCand> cands = new ArrayList<>();
        int quoteDepth = 0;
        int i = ts;
        while (i < te) {
            char ch = line.charAt(i);
            if (!isSplitSpace(ch)) {
                if ("([（「『".indexOf(ch) >= 0) quoteDepth++;
                else if (")]）」』".indexOf(ch) >= 0 && quoteDepth > 0) quoteDepth--;
                i++;
                continue;
            }
            int rs = i;
            while (i < te && isSplitSpace(line.charAt(i))) i++;
            int re = i;
            if (rs <= ts || re >= te) continue;

            float cost = 0f;
            char prev = line.charAt(rs - 1);
            char next = line.charAt(re);
            boolean hasPunct = ",.!?;:…—–-)]”\"".indexOf(prev) >= 0;
            if (hasPunct) {
                cost -= 4.5f;
            } else {
                int pwStart = rs - 1;
                while (pwStart > ts && !isSplitSpace(line.charAt(pwStart - 1))) pwStart--;
                int nwEnd = re;
                while (nwEnd < te && !isSplitSpace(line.charAt(nwEnd))) nwEnd++;

                String prevWord = extractWordClean(line, pwStart, rs);
                String nextWord = extractWordClean(line, re, nwEnd);

                if (EN_CLAUSE_START.contains(nextWord)) cost -= 2.2f;
                else if (EN_PREP_START.contains(nextWord)) cost -= 1.0f;

                if (EN_BIND_PREV.contains(prevWord)) cost += 3.5f;
            }

            if (")]）」』".indexOf(next) >= 0) cost += 6.0f;
            else if (quoteDepth > 0) cost += 4.0f;

            cands.add(new CutCand(rs, re, cost, 2.2f));
        }
        return solveNWaySplit(line, ts, te, cands, 2.2f, REMOTE_MAX_WIDTH_EN);
    }

    /** 从整句编码好的注音串里切出 [start, end) 子串对应的注音，并平移下标 */
    private static String sliceEncoded(String enc, int start, int end) {
        if (enc == null || enc.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (String part : enc.split(";")) {
            String[] x = part.split(",", 3);
            if (x.length < 3) continue;
            try {
                int s = Integer.parseInt(x[0]), e = Integer.parseInt(x[1]);
                if (s >= start && e <= end) {
                    if (b.length() > 0) b.append(';');
                    b.append(s - start).append(',').append(e - start).append(',').append(x[2]);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return b.toString();
    }

    /**
     * 挂钩播放进程的 RemoteLyricController.onLoadSuc：
     * 仅对日文歌中过长且含空格的歌词，按最合理的空格拆成前后两句（优先用逐字时间戳，无逐字则按宽度比例），
     * 替换 RemoteLyricController 持有的歌词副本（不影响 App 内歌词页）。
     */
    static void hookRemoteSplit(ClassLoader cl) {
        try {
            Class<?> rlc = XposedHelpers.findClassIfExists("com.tencent.qqmusicplayerprocess.servicenew.mediasession.RemoteLyricController", cl);
            final Class<?> lyricCls = XposedHelpers.findClassIfExists("com.lyricengine.base.k", cl);
            if (rlc == null || lyricCls == null) {
                Log.w(Hook.TAG, "控件歌词：找不到 RemoteLyricController，跳过日文长句拆分");
                return;
            }
            java.lang.reflect.Field kf = null;
            for (java.lang.reflect.Field f : rlc.getDeclaredFields()) {
                if (f.getType() == lyricCls) { kf = f; break; }
            }
            if (kf == null) {
                Log.w(Hook.TAG, "控件歌词：找不到 RemoteLyricController 歌词字段");
                return;
            }
            kf.setAccessible(true);
            final java.lang.reflect.Field lyricField = kf;
            // 下面用到的混淆名（u.a/b/c/g、u.i() 复制一句、RemoteLyricController.B() 刷新）先核对，QQ音乐 更新后对不上就不拆
            Class<?> sentCls = XposedHelpers.findClassIfExists("com.lyricengine.base.u", cl);
            Method copy = null;
            if (sentCls != null) for (Method m : sentCls.getDeclaredMethods())
                if (m.getName().equals("i") && m.getParameterTypes().length == 0 && m.getReturnType() == sentCls) copy = m;
            boolean fieldsOk = false;
            try {
                fieldsOk = sentCls != null && sentCls.getDeclaredField("a").getType() == String.class
                        && sentCls.getDeclaredField("b").getType() == long.class
                        && sentCls.getDeclaredField("c").getType() == long.class;
            } catch (NoSuchFieldException ignored) {
            }
            if (copy == null || !fieldsOk) {
                Log.w(Hook.TAG, "控件歌词：歌词句子类对不上，跳过长句拆分");
                return;
            }
            Method refresh = null;
            for (Method m : rlc.getDeclaredMethods())
                if (m.getName().equals("B") && m.getParameterTypes().length == 0 && m.getReturnType() == void.class) refresh = m;
            if (refresh != null) refresh.setAccessible(true);
            final Method refreshM = refresh;

            int hooked = 0;
            for (Method m : rlc.getDeclaredMethods()) {
                if (!m.getName().equals("onLoadSuc") || m.getParameterTypes().length != 1) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            Object origK = lyricField.get(p.thisObject);
                            if (origK == null) return;
                            Object splitK = buildSplitLyric(origK, lyricCls);
                            rememberLines(splitK != null ? splitK : origK);
                            if (splitK == null) return;
                            lyricField.set(p.thisObject, splitK);
                            if (refreshM != null) refreshM.invoke(p.thisObject);
                        } catch (Throwable t) {
                            Log.w(Hook.TAG, "控件歌词：日文长句拆分失败 " + t);
                        }
                    }
                });
                hooked++;
            }
            if (hooked > 0) {
                splitOn = true;
                Log.i(Hook.TAG, "控件歌词：已挂钩日文长句拆分");
            }
        } catch (Throwable t) {
            Log.w(Hook.TAG, "控件歌词：挂钩日文长句拆分失败 " + t);
        }
    }

    private static Object buildSplitLyric(Object origK, Class<?> lyricCls) throws Exception {
        Object rawList = XposedHelpers.getObjectField(origK, "e");
        if (!(rawList instanceof List)) return null;
        List<?> origList = (List<?>) rawList;
        if (origList.isEmpty()) return null;

        // 按整首判断是否日文歌或英文歌（跳过前 3 行歌名 - 歌手和署名行，中文/韩文歌不拆）
        int cjk = 0, kana = 0, en = 0, total = 0;
        for (int i = 0; i < origList.size(); i++) {
            Object u = origList.get(i);
            Object tObj = XposedHelpers.getObjectField(u, "a");
            if (!(tObj instanceof String)) continue;
            String t = (String) tObj;
            if (i < 3 && t.indexOf(" - ") > 0) continue;
            if (Furigana.isCredit(t) || isEnglishCredit(t)) continue;
            if (t.trim().isEmpty()) continue;
            total++;
            boolean k = Kana.looksJapanese(t);
            if (k || Kana.hasKanji(t)) cjk++;
            if (k) kana++;
            if (looksEnglishLine(t)) en++;
        }
        boolean isJp = (cjk > 0 && kana * 10 >= cjk * 3);
        boolean isEn = !isJp && (en >= 3 && total > 0 && en * 10 >= total * 5);
        // 中文歌：含汉字的行占三成以上、假名很少（韩文歌没有汉字，不会算进来）
        boolean isZh = !isJp && !isEn && cjk > 0 && cjk * 10 >= total * 3;
        if (!isJp && !isEn && !isZh) return null;

        List<Object> out = new ArrayList<>();
        int splitCount = 0;
        for (int i = 0; i < origList.size(); i++) {
            Object u = origList.get(i);
            Object tObj = XposedHelpers.getObjectField(u, "a");
            if (!(tObj instanceof String)) { out.add(u); continue; }
            String text = (String) tObj;
            if ((i < 3 && text.indexOf(" - ") > 0) || isInfoLine(text)) { out.add(u); continue; }
            List<Segment> segs = isJp ? splitJapaneseLine(text) : isZh ? splitChineseLine(text) : null;
            if (segs == null && isZh) segs = splitChineseNoSpace(text, u);
            if (segs == null) segs = splitEnglishLine(text);
            if (segs == null || segs.size() < 2) { out.add(u); continue; }

            long start = XposedHelpers.getLongField(u, "b");
            long dur = XposedHelpers.getLongField(u, "c");
            long nextStart = (i + 1 < origList.size()) ? XposedHelpers.getLongField(origList.get(i + 1), "b") : -1L;
            long end = dur > 0 ? start + dur : (nextStart > start ? nextStart : -1L);
            if (nextStart > start && (end <= start || end > nextStart)) end = nextStart;
            if (end <= start + 500) { out.add(u); continue; }

            long[] times = findSplitTimes(u, segs, start, end);
            for (int j = 0; j < segs.size(); j++) {
                Segment seg = segs.get(j);
                Object uj = XposedHelpers.callMethod(u, "i");
                XposedHelpers.setObjectField(uj, "a", seg.text);
                XposedHelpers.setObjectField(uj, "b", times[j]);
                XposedHelpers.setObjectField(uj, "c", Math.max(100L, times[j + 1] - times[j]));
                out.add(uj);
            }
            splitCount++;
        }
        if (splitCount == 0) return null;

        Object copyK = lyricCls.getConstructor(lyricCls).newInstance(origK);
        XposedHelpers.setObjectField(copyK, "e", new java.util.concurrent.CopyOnWriteArrayList<>(out));
        Log.i(Hook.TAG, "控件歌词：" + (isJp ? "日文" : isZh ? "中文" : "英文") + "长句拆分 " + splitCount + " 句（" + origList.size() + " → " + out.size() + " 句）");
        return copyK;
    }

    /** 优先从逐字时间戳（u.g）取各分段首字的精确开始时间，缺失的边界按视觉宽度比例插值 */
    private static long[] findSplitTimes(Object u, List<Segment> segs, long start, long end) {
        int k = segs.size();
        long[] times = new long[k + 1];
        times[0] = start;
        times[k] = end;

        // 1. 尝试从逐字时间戳取各分段起点的精确时间
        try {
            Object charsObj = XposedHelpers.getObjectField(u, "g");
            if (charsObj instanceof List) {
                List<?> chars = (List<?>) charsObj;
                long prevT = start;
                for (int j = 1; j < k; j++) {
                    int targetIdx = segs.get(j).start;
                    long minAllowed = prevT + 200;
                    long maxAllowed = end - 200L * (k - j);
                    if (minAllowed > maxAllowed) break;
                    for (Object ch : chars) {
                        if (ch == null) continue;
                        int idx = ((Number) XposedHelpers.getObjectField(ch, "c")).intValue();
                        if (idx < targetIdx) continue;
                        long t = XposedHelpers.getLongField(ch, "a");
                        long cand = -1L;
                        if (t >= minAllowed && t <= maxAllowed) cand = t;
                        else if (t >= 200 && start + t >= minAllowed && start + t <= maxAllowed) cand = start + t;
                        if (cand > 0) {
                            times[j] = cand;
                            prevT = cand;
                        }
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        // 2. 对未拿到精确时间的边界，在相邻已知时间点之间按累计视觉宽度插值
        float[] cumW = new float[k + 1];
        for (int j = 0; j < k; j++) cumW[j + 1] = cumW[j] + segs.get(j).width;
        int prevKnown = 0;
        for (int j = 1; j <= k; j++) {
            if (times[j] > 0) {
                if (j > prevKnown + 1) {
                    float spanW = Math.max(0.1f, cumW[j] - cumW[prevKnown]);
                    long spanT = times[j] - times[prevKnown];
                    for (int m = prevKnown + 1; m < j; m++) {
                        float ratio = (cumW[m] - cumW[prevKnown]) / spanW;
                        times[m] = times[prevKnown] + Math.round(spanT * ratio);
                    }
                }
                prevKnown = j;
            }
        }
        return times;
    }

    // ---------------- 3. 系统界面：画注音 ----------------
    // 歌名文字一个字都不改（改成带格式的文字会被别处显示成 OBJ 占位符，也会撑高这一行）；
    // 假名画在播放卡片的浮层（ViewOverlay）上、歌名的上方。不改任何容器的裁剪设置：
    // 卡片里的封面、模糊、阴影依赖这些设置，改了会让封面显示异常。

    /** 播放卡片（歌名的父容器）→ 画在它浮层上的注音；只在主线程读写 */
    private static final Map<android.view.ViewGroup, RubyLayer> layers = new java.util.WeakHashMap<>();

    /** 系统界面里：画注音（“为播放控件中的歌词注音”）；放不下的歌词缩小字号（“拆分播放控件中的长句”） */
    private static volatile boolean rubyUi, fitUi;

    static void initSystemUi(ClassLoader cl, boolean ruby, boolean fit) {
        rubyUi = ruby;
        fitUi = fit;
        int n = 0;
        // 通知栏、锁屏的播放卡片；焦点通知（灵动岛）的播放卡片。都在 setInfoText 里按媒体信息设置歌名
        n += hookInfoText(cl, "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaViewControllerImpl", "holder");
        n += hookInfoText(cl, "com.android.systemui.statusbar.notification.mediaisland.MiuiIslandMediaViewBinderImpl", null);
        if (n == 0) return; // 不是系统界面主程序的类加载器（系统界面里还会再加载一次自己），不挂绘制
        if (fit) {
            // 卡片换文字不一定走 setInfoText（切歌、暂停时的过渡）：文字一换掉就先恢复原字号，不让歌名带着上一句的小字号出现
            XposedHelpers.findAndHookMethod(TextView.class, "setText", CharSequence.class, TextView.BufferType.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (baseSize.isEmpty()) return;
                    TextView tv = (TextView) p.thisObject;
                    Float b = baseSize.get(tv);
                    if (b == null || tv.getTextSize() == b) return;
                    CharSequence t = tv.getText();
                    if (t == null || !t.toString().equals(fitText.get(tv)))
                        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, b);
                }
            });
        }
        if (!ruby) {
            Log.i(Hook.TAG, "控件歌词：系统界面挂钩 " + n + " 处（缩小放不下的歌词）");
            return;
        }
        // 歌名重画（文字、位置、透明度变化）时，浮层跟着重画
        XposedHelpers.findAndHookMethod(TextView.class, "onDraw", Canvas.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (layers.isEmpty()) return;
                Object parent = ((TextView) p.thisObject).getParent();
                RubyLayer l = parent instanceof android.view.ViewGroup ? layers.get(parent) : null;
                if (l != null && l.title() == p.thisObject) l.invalidateSelf();
            }
        });
        Log.i(Hook.TAG, "控件注音：系统界面挂钩 " + n + " 处");
    }

    /** holderField 为 null 时，view holder 是 setInfoText 的参数 */
    private static int hookInfoText(ClassLoader cl, String cls, String holderField) {
        Class<?> c = XposedHelpers.findClassIfExists(cls, cl);
        if (c == null) return 0;
        int n = 0;
        for (Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals("setInfoText")) continue;
            if (holderField != null ? m.getParameterTypes().length != 0 : m.getParameterTypes().length != 1) continue;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object holder = holderField != null ? XposedHelpers.getObjectField(p.thisObject, holderField) : p.args[0];
                        Object md = XposedHelpers.getObjectField(p.thisObject, "mediaMataData");
                        if (holder == null) return;
                        TextView tv = (TextView) XposedHelpers.getObjectField(holder, "titleText");
                        if (fitUi) fit(tv, md instanceof MediaMetadata && ((MediaMetadata) md).containsKey(KEY_FIT)
                                && sameText(tv, ((MediaMetadata) md).getString(MediaMetadata.METADATA_KEY_TITLE)));
                        if (rubyUi) update(tv, md instanceof MediaMetadata ? (MediaMetadata) md : null);
                    } catch (Throwable t) {
                        Log.w(Hook.TAG, "控件注音: " + t);
                    }
                }
            });
            n++;
        }
        return n;
    }

    /** 卡片显示的文字就是这份媒体信息里的歌名（卡片会去掉首尾空白） */
    private static boolean sameText(TextView tv, String title) {
        CharSequence t = tv.getText();
        return title != null && t != null && title.trim().equals(t.toString().trim());
    }

    /** 歌名控件 → 系统原本的字号（像素） */
    private static final Map<TextView, Float> baseSize = new java.util.WeakHashMap<>();
    /** 缩小时最小到原字号的这个比例；再放不下就照旧用省略号 */
    private static final float MIN_FIT = 0.7f;
    private static String lastFitLog;
    /** 歌名控件 → 当前缩小字号所对应的那句文字 */
    private static final Map<TextView, String> fitText = new java.util.WeakHashMap<>();

    /**
     * 歌词太长、没能拆开（或拆完仍放不下）时，把这一句的字号缩小到刚好放下。
     * 按原字号量出整句宽度，和控件可用宽度比，直接算出该用的字号；同一句反复刷新时字号不变，不会闪。
     * 控件高度锁定为原字号时的高度、文字竖直居中，所以下面的歌名、歌手等位置不动。
     */
    private static void fit(TextView tv, boolean ours) {
        if (tv == null) return;
        Float base = baseSize.get(tv);
        if (base == null) {
            if (!ours) return; // 没缩过、也不是 QQ音乐 的歌名：完全不碰
            base = tv.getTextSize();
            baseSize.put(tv, base);
        }
        final float b = base;
        CharSequence shown = tv.getText();
        String st = shown == null ? "" : shown.toString();
        if (!isPlainLine(st)) ours = false; // 歌曲信息行（切歌时的“歌名 - 歌手”、署名等）保持原字号
        if (!ours) { // 别的播放器复用了这个控件，或是歌曲信息行：恢复原字号
            if (tv.getTextSize() != b) tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, b);
            return;
        }
        if (applyFit(tv, b)) return;
        tv.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                android.view.ViewTreeObserver o = tv.getViewTreeObserver();
                if (o.isAlive()) o.removeOnPreDrawListener(this);
                return !applyFit(tv, b) || tv.getTextSize() == b;
            }
        });
    }

    /** 控件还没排版（量不到宽度）返回 false */
    private static boolean applyFit(TextView tv, float b) {
        float avail = tv.getWidth() - tv.getCompoundPaddingLeft() - tv.getCompoundPaddingRight();
        if (avail <= 0) return false;
        // 第一次在原字号下排好版时，记下高度并锁住
        if (tv.getTextSize() == b && tv.getHeight() > 0 && tv.getMinHeight() < tv.getHeight()) {
            tv.setMinHeight(tv.getHeight());
            tv.setGravity((tv.getGravity() & ~android.view.Gravity.VERTICAL_GRAVITY_MASK) | android.view.Gravity.CENTER_VERTICAL);
        }
        CharSequence t = tv.getText();
        android.text.TextPaint paint = new android.text.TextPaint(tv.getPaint());
        paint.setTextSize(b);
        float need = t == null ? 0 : paint.measureText(t, 0, t.length());
        float scale = need <= avail ? 1f : Math.max(MIN_FIT, avail / need * 0.98f);
        float target = b * scale;
        if (scale < 1f && t != null) fitText.put(tv, t.toString()); else fitText.remove(tv);
        if (Math.abs(tv.getTextSize() - target) < 0.5f) return true;
        if (scale < 1f && t != null && !t.toString().equals(lastFitLog)) {
            lastFitLog = t.toString();
            Log.i(Hook.TAG, "控件歌词：缩小字号 " + Math.round(scale * 100) + "%（" + t + "）");
        }
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, target);
        return true;
    }

    /** 按媒体信息更新这个歌名上方要画的注音；没有注音就清掉 */
    private static void update(TextView tv, MediaMetadata md) {
        if (tv == null || !(tv.getParent() instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup card = (android.view.ViewGroup) tv.getParent();
        String enc = md == null ? null : md.getString(KEY);
        String title = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
        CharSequence shown = tv.getText();
        String s = shown == null ? "" : shown.toString();
        int off = title == null ? -1 : title.indexOf(s); // 卡片显示的是去掉首尾空白的标题
        List<int[]> pos = new ArrayList<>();
        List<String> rd = new ArrayList<>();
        if (enc != null && !s.isEmpty() && off >= 0) for (String part : enc.split(";")) {
            String[] x = part.split(",", 3);
            if (x.length < 3) continue;
            int a, b;
            try {
                a = Integer.parseInt(x[0]) - off;
                b = Integer.parseInt(x[1]) - off;
            } catch (NumberFormatException e) {
                continue;
            }
            if (a < 0 || b > s.length() || a >= b) continue;
            pos.add(new int[]{a, b});
            rd.add(x[2]);
        }
        RubyLayer l = layers.get(card);
        if (pos.isEmpty()) {
            if (l != null) l.set(null, null, null, null);
            return;
        }
        if (l == null) {
            l = new RubyLayer();
            final RubyLayer layer = l;
            card.getOverlay().add(l);
            card.addOnLayoutChangeListener((v, a, b, c2, d, oa, ob, oc, od) -> layer.setBounds(0, 0, v.getWidth(), v.getHeight()));
            tv.addOnLayoutChangeListener((v, a, b, c2, d, oa, ob, oc, od) -> layer.invalidateSelf());
            layers.put(card, l);
        }
        l.setBounds(0, 0, card.getWidth(), card.getHeight());
        l.set(tv, s, pos.toArray(new int[0][]), rd.toArray(new String[0]));
    }

    /** 卡片浮层上的一层：按歌名当前的位置、字号、颜色、透明度，在每个词上方画假名 */
    static final class RubyLayer extends android.graphics.drawable.Drawable {
        private java.lang.ref.WeakReference<TextView> title = new java.lang.ref.WeakReference<>(null);
        private String text;
        private int[][] pos;
        private String[] reading;
        private final Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Rect bounds = new android.graphics.Rect();

        void set(TextView title, String text, int[][] pos, String[] reading) {
            this.title = new java.lang.ref.WeakReference<>(title);
            this.text = text;
            this.pos = pos;
            this.reading = reading;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            TextView tv = title.get();
            if (tv == null || pos == null || tv.getVisibility() != android.view.View.VISIBLE || !text.contentEquals(tv.getText())) return;
            android.text.Layout l = tv.getLayout();
            if (l == null || l.getLineCount() == 0) return;
            if (tv.getEllipsize() == android.text.TextUtils.TruncateAt.MARQUEE && tv.isSelected()) return; // 走马灯滚动时假名跟不上
            Paint p = tv.getPaint();
            rp.set(p);
            rp.setTextSize(p.getTextSize() * 0.5f);
            rp.setColor(tv.getCurrentTextColor());
            rp.setAlpha(Math.round(Color.alpha(tv.getCurrentTextColor()) * tv.getAlpha()));
            // 假名紧贴汉字的实际顶端：汉字字形顶端 − 小间隙 − 假名字形底端
            p.getTextBounds("国", 0, 1, bounds);
            int kanjiTop = bounds.top;
            rp.getTextBounds("あ", 0, 1, bounds);
            float y = tv.getTop() + tv.getTranslationY() + tv.getExtendedPaddingTop() + l.getLineBaseline(0)
                    + kanjiTop - p.getTextSize() * 0.06f - bounds.bottom;
            float left = tv.getLeft() + tv.getTranslationX() + tv.getCompoundPaddingLeft() - tv.getScrollX();
            int visibleEnd = l.getEllipsisCount(0) > 0 ? l.getEllipsisStart(0) : l.getLineEnd(0); // 省略号之后的字没画出来，不标
            int n = pos.length;
            float[] cx = new float[n], x0s = new float[n], x1s = new float[n];
            float[] rawW = new float[n], w = new float[n];
            int[] visIdx = new int[n];
            int m = 0;
            rp.setTextScaleX(1f);
            for (int i = 0; i < n; i++) {
                int a = pos[i][0], b = pos[i][1];
                if (b > visibleEnd) continue;
                float x0 = l.getPrimaryHorizontal(a), x1 = b >= l.getLineEnd(0) ? l.getLineRight(0) : l.getPrimaryHorizontal(b);
                float base = x1 - x0;
                float rw = rp.measureText(reading[i]);
                // 单个词的假名最多比汉字宽两成；再宽先横向压窄（默认最窄压到一半）
                float wi = rw > base * 1.2f ? rw * Math.max(0.5f, base * 1.2f / rw) : rw;
                visIdx[m] = i;
                x0s[m] = x0;
                x1s[m] = x1;
                cx[m] = (x0 + x1) * 0.5f;
                rawW[m] = rw;
                w[m] = wi;
                m++;
            }
            // 相邻两词假名间距不足时，只对称压瘦（优先压超出自己边界的那一侧），绝不偏移汉字正中心
            float minGap = rp.getTextSize() * 0.28f;
            for (int k = 0; k + 1 < m; k++) {
                float gap = (cx[k + 1] - w[k + 1] * 0.5f) - (cx[k] + w[k] * 0.5f);
                if (gap >= minGap) continue;
                float need = minGap - gap;
                float mid = (x1s[k] + x0s[k + 1]) * 0.5f;
                float overL = Math.max(0f, (cx[k] + w[k] * 0.5f) - (mid - minGap * 0.5f));
                float overR = Math.max(0f, (mid + minGap * 0.5f) - (cx[k + 1] - w[k + 1] * 0.5f));
                float takeL, takeR;
                if (overL + overR > 0.001f) {
                    float fromOver = Math.min(need, overL + overR);
                    takeL = fromOver * (overL / (overL + overR));
                    takeR = fromOver - takeL;
                    float rem = need - fromOver;
                    if (rem > 0f) {
                        float sum = w[k] + w[k + 1];
                        if (sum > 0.001f) {
                            takeL += rem * (w[k] / sum);
                            takeR += rem * (w[k + 1] / sum);
                        }
                    }
                } else {
                    takeL = need * 0.5f;
                    takeR = need * 0.5f;
                }
                w[k] = Math.max(rawW[k] * 0.32f, w[k] - 2f * takeL);
                w[k + 1] = Math.max(rawW[k + 1] * 0.32f, w[k + 1] - 2f * takeR);
            }
            for (int k = 0; k < m; k++) {
                float sx = rawW[k] > 0.001f ? Math.min(1f, w[k] / rawW[k]) : 1f;
                rp.setTextScaleX(sx);
                float drawnW = rp.measureText(reading[visIdx[k]]);
                c.drawText(reading[visIdx[k]], left + cx[k] - drawnW * 0.5f, y, rp);
            }
        }

        TextView title() { return title.get(); }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
