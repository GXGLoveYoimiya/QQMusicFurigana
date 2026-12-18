package com.gxgloveyoimiya.reqqmusic;

import android.content.ContentValues;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;

/**
 * 自己导入的歌曲不算 QQ音乐 下载（QQ音乐 21.0.7.8）。
 *
 * 扫描本地歌曲时 QQ音乐 用 songidtag.b.b(路径) 读文件里它自己写入的歌曲标识（UFID / SongIdTag），
 * 读到了就把这首当成“QQ音乐 下载的在线歌曲”（type 2）存库，而不是本地歌曲（type 0）。
 * 从 QQ音乐 下载后解码、再自己导入的文件也带着这个标识，于是被误认成下载。
 *
 * 判断：不在下载文件夹（存储根目录/qqmusic/song/）里的就一定不是 QQ音乐 下载的；
 * 但 QQ音乐 的加密格式（mflac、mgg、qmc 等）要靠这个标识找解密密钥，不管在哪都照旧读。
 *
 * 1. 扫描：不符合的文件让 b.b 返回 null，按普通本地歌曲入库。
 * 2. 已经被误认的：启动后用 QQ音乐 扫描时替换记录的同一个方法 localsong.g.t0(旧, 新) 换成本地歌曲，
 *    再匹配回标识对应的那首在线歌（歌词、封面不变）。
 *    t0 里会调 adapter.d 的“删除本地歌曲”（Q.DEL_LOCAL_SONG），它会把在线歌那条记录整个删掉，
 *    而这首歌还可能在“我喜欢”等歌单里，所以换成只把它移出本地歌曲、清掉文件路径。文件本身不动。
 */
final class ImportFix {
    private ImportFix() {}

    private static final String TAG = Hook.TAG;
    /** 正在转换的在线歌曲 ID → 删除那一步做完时放行 */
    private static final Map<Long, CountDownLatch> CONVERTING = new ConcurrentHashMap<>();
    /** 写库时清掉过文件信息的路径（每个只记一次日志） */
    private static final java.util.Set<String> CLEARED = ConcurrentHashMap.newKeySet();

    static void init(ClassLoader cl) {
        Class<?> song = XposedHelpers.findClass(Songs.SONG, cl);
        Class<?> storage = XposedHelpers.findClass("com.tencent.qqmusiccommon.storage.a", cl);
        XposedHelpers.findAndHookMethod("com.tencent.qqmusic.common.id3.songidtag.b", cl, "b", String.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    String path = (String) p.args[0];
                    if (path != null && !counts(storage, path)) p.setResult(null);
                } catch (Throwable t) { Match.log("import tag", t); }
            }
        });
        // 3. 转换后 QQ音乐 内存里还留着旧的在线歌对象（带着导入文件的路径），之后会被原样存回歌曲表，
        //    下次启动又被当成下载。所有歌曲写库都经过 transSong(SongInfo) 生成数据：在线歌（type 2）
        //    带着不算数的文件路径时，把文件信息清掉，和转换时 removeFromLocal 清的那几项一致。
        XposedHelpers.findAndHookMethod("com.tencent.qqmusic.common.db.table.music.d", cl, "transSong", song, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (!(p.getResult() instanceof ContentValues)) return;
                    ContentValues cv = (ContentValues) p.getResult();
                    Integer type = cv.getAsInteger("type");
                    String file = cv.getAsString("file");
                    if (type == null || type != 2 || file == null || file.isEmpty() || counts(storage, file)) return;
                    cv.put("file", "");
                    cv.put("download_time", 0);
                    cv.put("parentPath", "");
                    cv.put("interval", -1);
                    if (CLEARED.add(file)) Log.i(TAG, "import fix: keep download info off " + file);
                } catch (Throwable t) { Match.log("import save", t); }
            }
        });
        XposedHelpers.findAndHookMethod("com.tencent.qqmusic.common.db.adapter.d", cl, Q.DEL_LOCAL_SONG, song, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    Object s = p.args[0];
                    long id = Songs.id(s);
                    CountDownLatch l = CONVERTING.get(id);
                    if (l == null || Songs.type(s) != 2) return;
                    removeFromLocal(cl, id);
                    p.setResult(null);
                    CONVERTING.remove(id);
                    l.countDown();
                } catch (Throwable t) { Match.log("import delete", t); }
            }
        });
        // 本地歌曲列表载入后再转换；和匹配全部错开
        new Handler(Looper.getMainLooper()).postDelayed(() -> new Thread(() -> convertAll(cl, storage), "ReQQMusic-import").start(), 20_000);
        Log.i(TAG, "导入歌曲区分：已挂钩");
    }

    /** 这个文件的歌曲标识要不要算数：在下载文件夹里，或是 QQ音乐 加密格式 */
    private static boolean counts(Class<?> storage, String path) throws Exception {
        if (path.toLowerCase(Locale.ROOT).contains("/qqmusic/song/")) return true;
        return (Boolean) storage.getMethod("e", String.class).invoke(null, path)
                || (Boolean) storage.getMethod("m", String.class).invoke(null, path);
    }

    /** 和 QQ音乐 删除本地歌曲一样，但不删歌曲记录本身：移出本地歌曲、清掉文件信息 */
    private static void removeFromLocal(ClassLoader cl, long id) throws Exception {
        Object db = XposedHelpers.findClass("com.tencent.qqmusic.common.db.d", cl).getMethod("J").invoke(null);
        Class<?> args = XposedHelpers.findClass("com.tencent.component.xdb.sql.args.c", cl);
        Object inFolder = XposedHelpers.callMethod(XposedHelpers.callMethod(XposedHelpers.callMethod(
                XposedHelpers.newInstance(args), "i", "type", 2), "i", "folderid", 0), "i", "id", id);
        XposedHelpers.callMethod(db, "j", "User_Folder_Song_table", inFolder);
        ContentValues cv = new ContentValues();
        cv.put("file", "");
        cv.put("download_time", 0);
        cv.put("parentPath", "");
        cv.put("interval", -1); // 文件码率（列名就叫 interval）
        Object row = XposedHelpers.callMethod(XposedHelpers.callMethod(
                XposedHelpers.newInstance(args), "i", "type", 2), "i", "id", id);
        XposedHelpers.callMethod(db, "F", "Song_table", cv, row);
    }

    private static void convertAll(ClassLoader cl, Class<?> storage) {
        try {
            Object lib = XposedHelpers.findClass("com.tencent.qqmusic.business.userdata.localsong.g", cl).getMethod("s").invoke(null);
            List<?> all = (List<?>) XposedHelpers.callMethod(lib, "N");
            if (all == null) return;
            List<Object> wrong = new ArrayList<>();
            for (Object s : new ArrayList<>(all)) {
                String path = s == null ? null : Songs.path(s);
                if (path == null || path.isEmpty() || Songs.type(s) != 2 || counts(storage, path) || !new File(path).isFile()) continue;
                wrong.add(s);
            }
            Log.i(TAG, "import fix: " + wrong.size() + " imported songs recorded as downloads");
            Class<?> factory = XposedHelpers.findClass("com.tencent.qqmusic.business.local.mediascan.h", cl);
            for (Object old : wrong) {
                try { convert(lib, factory, old); } catch (Throwable t) { Match.log("import convert", t); }
            }
        } catch (Throwable t) { Match.log("import fix", t); }
    }

    private static void convert(Object lib, Class<?> factory, Object old) throws Exception {
        String path = Songs.path(old);
        long id = Songs.id(old);
        Object local = factory.getMethod("f", String.class).invoke(null, path);
        if (local == null) return;
        CountDownLatch l = new CountDownLatch(1);
        CONVERTING.put(id, l);
        try {
            XposedHelpers.callMethod(lib, "t0", old, local);
        } catch (Throwable t) { CONVERTING.remove(id); throw t; }
        // 替换在 QQ音乐 的数据库线程上做；删除那步之后紧接着写入新记录。
        // 超时也不撤掉登记：删除那步晚些才执行时仍要拦下，否则会把在线歌曲记录（可能在“我喜欢”里）整条删掉
        if (!l.await(15, TimeUnit.SECONDS)) { Log.w(TAG, "import fix: timeout " + path); return; }
        // 替换时 QQ音乐 会把新歌的信息写进旧对象（更新播放列表用），旧对象已经不是在线歌的信息了，
        // 所以按 ID 重新查一次在线信息再匹配
        CountDownLatch q = new CountDownLatch(1);
        Songs.queryOnline(id, online -> {
            try {
                if (online == null) { Log.w(TAG, "import fix: online info unavailable " + id); return; }
                Songs.apply(local, online);
                Pins.put(path, id);
                Log.i(TAG, "import fix: " + path + " -> local, matched to " + id);
            } catch (Throwable t) { Match.log("import match", t); }
            finally { q.countDown(); }
        });
        q.await(30, TimeUnit.SECONDS);
    }
}
