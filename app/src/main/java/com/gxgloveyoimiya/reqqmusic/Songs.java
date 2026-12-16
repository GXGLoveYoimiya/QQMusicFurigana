package com.gxgloveyoimiya.reqqmusic;

import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

import de.robv.android.xposed.XposedHelpers;

/** QQ音乐内部类的反射封装（20.9.8.8 / 21.0.6.8，各版改了名的见 Q） */
final class Songs {
    private Songs() {}

    static final String SONG = "com.tencent.qqmusicplayerprocess.songinfo.SongInfo";
    static final String MATCH_MANAGER = "com.tencent.qqmusic.business.userdata.localmatch.d";
    static final String SONG_SAVER = "com.tencent.qqmusic.business.userdata.localmatch.g";
    static final String SONG_QUERY = "com.tencent.qqmusic.business.song.query.d";
    static final String QUERY_LISTENER = "com.tencent.qqmusic.business.song.query.d$i";
    static final String QUERY_REPORT = "com.tencent.qqmusic.business.userdata.songswitch.songqueryreport.songquery.a";

    static String name(Object s) { return (String) XposedHelpers.callMethod(s, Q.NAME); }
    static String singer(Object s) { return (String) XposedHelpers.callMethod(s, Q.SINGER); }
    static String album(Object s) { return (String) XposedHelpers.callMethod(s, "y1"); }
    static long duration(Object s) { return (Long) XposedHelpers.callMethod(s, "b2"); }
    static String path(Object s) { return (String) XposedHelpers.callMethod(s, "m2"); }
    static long id(Object s) { return (Long) XposedHelpers.callMethod(s, "I2"); }
    private static final java.util.Map<String, Long> FILE_DUR = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 音频文件本身的时长（毫秒）。不能用 b2()：匹配后它会变成在线歌的时长。
     * 用 QQ音乐构造匹配请求时读文件时长的同一个方法 mediascan.g.a(path)；读不到再退回 b2()。
     */
    static long fileDuration(Object s) {
        String path = path(s);
        if (path != null) {
            Long c = FILE_DUR.get(path);
            if (c != null) return c;
            long d = -1;
            try {
                // QQ音乐读文件时长的方法；要等播放服务连上才有结果，没连上返回 -1
                d = (Long) cls("com.tencent.qqmusic.business.local.mediascan.g").getMethod("a", String.class).invoke(null, path);
            } catch (Throwable t) { Match.log("file duration", t); }
            if (d <= 0) d = retrieverDuration(path);
            if (d > 0) { FILE_DUR.put(path, d); return d; }
        }
        // 已匹配的歌 b2() 是在线歌的时长，拿来比会处处“一致”：宁可当作不知道
        return isMatched(s) ? -1 : duration(s);
    }

    /** 系统自带的媒体信息读取（不依赖 QQ音乐 播放服务） */
    private static long retrieverDuration(String path) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            r.setDataSource(path);
            String v = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
            return v == null ? -1 : Long.parseLong(v.trim());
        } catch (Throwable t) {
            Match.log("retriever duration", t);
            return -1;
        } finally {
            try { r.release(); } catch (Throwable ignored) {}
        }
    }

    /** 歌曲类型：0 本地，2 在线（含 QQ音乐 下载的） */
    static int type(Object s) { return (Integer) XposedHelpers.callMethod(s, Q.TYPE); }
    /** 本地歌曲（含已匹配的） */
    static boolean isLocal(Object s) { return (Boolean) XposedHelpers.callMethod(s, Q.IS_LOCAL); }
    /** 已匹配到在线歌曲 */
    static boolean isMatched(Object s) { return (Boolean) XposedHelpers.callMethod(s, Q.IS_MATCHED); }

    private static Class<?> cls(String n) throws ClassNotFoundException { return Match.cl.loadClass(n); }

    private static Object matchManager() throws Exception {
        return cls(MATCH_MANAGER).getMethod("n").invoke(null);
    }

    /** “设置 → 本地扫描歌曲智能匹配”开关 */
    static boolean smartMatchOn() throws Exception {
        Object prefs = cls("com.tencent.qqmusic.sharedfileaccessor.e").getMethod("c").invoke(null);
        return (Boolean) XposedHelpers.callMethod(prefs, "getBoolean", "KEY_LOCAL_MATCH_SWITCH", true);
    }

    /** MatchManager.r(listener, force, finger)：QQ音乐写好但没有调用的“匹配全部本地歌曲” */
    static void matchAll(boolean force) throws Exception {
        Object mgr = matchManager();
        for (Method m : mgr.getClass().getDeclaredMethods()) {
            Class<?>[] pt = m.getParameterTypes();
            if (m.getName().equals("r") && pt.length == 3 && pt[1] == boolean.class && pt[2] == boolean.class) {
                m.setAccessible(true);
                m.invoke(mgr, null, force, false);
                Log.i(Match.TAG, "match all requested, force=" + force);
                return;
            }
        }
        throw new NoSuchMethodException("MatchManager.r");
    }

    /** 按在线歌曲 ID 查完整的歌曲信息；回调在 QQ音乐的网络线程上，失败时给 null */
    static void queryOnline(long songId, Consumer<Object> done) throws Exception {
        Class<?> listener = cls(QUERY_LISTENER);
        Class<?> report = cls(QUERY_REPORT);
        Object rep = null;
        try {
            Object inst = report.getMethod("b").invoke(null);
            rep = XposedHelpers.callMethod(inst, "h", 7);
        } catch (Throwable t) { Match.log("query report", t); }
        Object proxy = Proxy.newProxyInstance(Match.cl, new Class<?>[]{listener}, (p, m, a) -> {
            switch (m.getName()) {
                case "onSuccess": {
                    Object[] arr = (Object[]) a[0];
                    Object hit = null;
                    if (arr != null) for (Object o : arr) if (o != null && id(o) == songId) { hit = o; break; }
                    if (hit == null && arr != null && arr.length > 0) hit = arr[0];
                    done.accept(hit);
                    return null;
                }
                case "onError": done.accept(null); return null;
                case "hashCode": return System.identityHashCode(p);
                case "equals": return p == a[0];
                case "toString": return "ReQQMusicQuery";
                default: return null;
            }
        });
        cls(SONG_QUERY).getMethod("e", String[].class, listener, report)
                .invoke(null, new String[]{String.valueOf(songId)}, proxy, rep);
    }

    /**
     * 本地歌曲列表（localsong.g.s().N()）里同一个文件的对象和菜单拿到的不是同一个；
     * 自动匹配改的是列表里那份，缩略图等也读那份，所以这里一并更新。
     */
    static void updateLibraryCopies(Object local, Object online) {
        try {
            Object lib = cls("com.tencent.qqmusic.business.userdata.localsong.g").getMethod("s").invoke(null);
            java.util.List<?> all = (java.util.List<?>) XposedHelpers.callMethod(lib, "N");
            String path = path(local);
            int n = 0;
            java.util.List<Object> changed = new java.util.ArrayList<>();
            if (all != null && path != null) for (Object s : all) {
                // 只改本地歌曲；同一文件也可能对应一条在线歌曲记录（下载或已匹配的），不能用本地信息覆盖它
                if (s == null || s == local || !path.equals(path(s)) || type(s) != 0) continue;
                copyOnline(s, online);
                XposedHelpers.callMethod(s, Q.SET_MATCH_STATE, 2);
                changed.add(s);
                n++;
            }
            if (!changed.isEmpty())
                cls(SONG_SAVER).getMethod("c", java.util.List.class).invoke(null, changed);
            Log.i(Match.TAG, "library copies updated: " + n + " (library size " + (all == null ? -1 : all.size()) + ")");
        } catch (Throwable t) { Match.log("library copies", t); }
    }

    /** 迷你播放条封面按歌曲缓存（MinibarImageLoaderHelper 的静态 LruCache / 无图名单），不清掉就一直显示旧封面 */
    static void clearMinibarCache() {
        try {
            Class<?> c = cls(Q.MINIBAR_CACHE);
            int n = 0;
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                Object v = f.get(null);
                if (v instanceof android.util.LruCache) { ((android.util.LruCache<?, ?>) v).evictAll(); n++; }
                else if (v instanceof java.util.List && !(v instanceof java.util.concurrent.CopyOnWriteArrayList)) { ((java.util.List<?>) v).clear(); n++; }
            }
            Log.i(Match.TAG, "minibar cache cleared: " + n);
        } catch (Throwable t) { Match.log("minibar cache", t); }
    }

    /**
     * 歌词管理器 lyricnew.load.manager.h：换歌时调 V(歌曲, AiVirtuosoType)，
     * 它先看当前加载器 b 的歌是否“变了”，变了才新建加载器并通知界面。
     * 这里先停掉并清空 b，让它按“换了新歌”处理。
     */
    static void reloadLyric(Object song) {
        try {
            Class<?> hc = cls("com.tencent.qqmusic.business.lyricnew.load.manager.h");
            Object mgr = hc.getMethod("U").invoke(null);
            java.lang.reflect.Field fb = hc.getDeclaredField("b");
            fb.setAccessible(true);
            Object old = fb.get(mgr);
            if (old != null) {
                try { XposedHelpers.callMethod(old, "g"); } catch (Throwable t) { Match.log("lyric old.g", t); }
                fb.set(mgr, null);
            }
            try {
                java.lang.reflect.Field fl = hc.getDeclaredField("l");
                fl.setAccessible(true);
                fl.set(mgr, null);
            } catch (Throwable ignored) {}
            Class<?> ai = cls("com.tencent.qqmusic.business.aivirtuoso.AiVirtuosoType");
            Object unknown = Enum.valueOf((Class) ai, "UNKNOWN");
            Method v = hc.getDeclaredMethod("V", cls(SONG), ai);
            v.setAccessible(true);
            v.invoke(mgr, song, unknown);
            Log.i(Match.TAG, "lyric reload via V");
        } catch (Throwable t) { Match.log("lyric reload", t); }
    }

    /** 主进程把播放器广播转成 PlayEvent(message.x) 后用 message.y.a 分发，这里直接分发一个 */
    static void postPlayEvent(int type, String action) {
        try {
            android.app.Application app = (android.app.Application) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            android.content.Intent intent = new android.content.Intent(action);
            Class<?> x = cls("com.tencent.qqmusic.business.message.x");
            Object ev = x.getConstructor(int.class, android.content.Context.class, android.content.Intent.class)
                    .newInstance(type, app, intent);
            cls("com.tencent.qqmusic.business.message.y").getMethod("a", Object.class).invoke(null, ev);
            Log.i(Match.TAG, "play event " + type + " posted");
        } catch (Throwable t) { Match.log("play event " + type, t); }
    }

    /**
     * 和 QQ音乐“还原”之后做的一样：发歌曲信息变更事件（封面等刷新）；
     * 改的是正在播放的歌时，再按换歌流程刷新迷你播放条和歌词。
     */
    static void refreshUi(Object local, Object online) {
        try {
            Object ev = XposedHelpers.newInstance(cls("com.tencent.qqmusic.business.message.q0"), local);
            for (Method m : cls("com.tencent.qqmusic.business.message.g").getMethods())
                if (m.getName().equals("b") && m.getParameterTypes().length == 1 && m.getParameterTypes()[0] == Object.class
                        && java.lang.reflect.Modifier.isStatic(m.getModifiers())) { m.invoke(null, ev); break; }
        } catch (Throwable t) { Match.log("refresh event", t); }
        try {
            Object player = cls("com.tencent.qqmusic.common.ipc.b0").getMethod("t").invoke(null);
            Object playing = XposedHelpers.callMethod(player, "getPlaySong");
            String path = path(local);
            Log.i(Match.TAG, "refresh: playing=" + (playing == null ? null : name(playing) + " fake=" + XposedHelpers.callMethod(playing, "j2"))
                    + " sameObj=" + (playing == local) + " local fake=" + XposedHelpers.callMethod(local, "j2"));
            if (playing == null || path == null || !path.equals(path(playing))) return;
            Object target = playing;
            if (playing != local) {
                // 播放器那份是另一个对象：同样写一遍匹配信息
                copyOnline(playing, online);
                XposedHelpers.callMethod(playing, Q.SET_MATCH_STATE, 2);
            }
            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            main.post(() -> {
                clearMinibarCache();
                // 模拟播放器换歌时发给界面的事件：200 = 歌曲信息变化，202 = 当前歌曲变化
                postPlayEvent(200, "com.tencent.qqmusic.ACTION_META_CHANGED.QQMusicPhone");
                postPlayEvent(202, "com.tencent.qqmusic.ACTION_PLAYSONG_CHANGED.QQMusicPhone");
            });
            // 换歌事件里歌词管理器会因“同一首歌”跳过加载，所以稍后再强制按换歌流程重载一次
            main.postDelayed(() -> reloadLyric(target), 300);
        } catch (Throwable t) { Match.log("refresh lyric", t); }
    }

    /** 文件本身的歌名和歌手：先读标签（和 QQ音乐“还原”用的同一个读取方法），没有再从文件名“歌名 - 歌手”里拆 */
    static String[] fileTags(String path) {
        String title = "", singer = "";
        try {
            Object id3 = cls("com.tencent.qqmusic.common.id3.d").getMethod("d", String.class).invoke(null, path);
            if (id3 != null) {
                title = String.valueOf(XposedHelpers.callMethod(id3, "f")).trim();
                singer = String.valueOf(XposedHelpers.callMethod(id3, "e")).trim();
            }
        } catch (Throwable t) { Match.log("id3", t); }
        // QQ音乐 自己的解析器 MP3 常读错（缺一项整组丢、日文按 GBK 乱码）：用系统解析器读到的优先（只用于匹配，不改曲库）
        if (path != null) {
            String[] sys = TagFix.readSystem(path);
            if (sys != null) {
                boolean mp3 = path.toLowerCase(java.util.Locale.ROOT).endsWith(".mp3");
                if (sys[0] != null && (mp3 || title.isEmpty() || title.equals("null"))) title = sys[0];
                if (sys[1] != null && (mp3 || singer.isEmpty() || singer.equals("null") || singer.contains("未知"))) singer = sys[1];
            }
        }
        if (title.equals("null")) title = "";
        if (singer.equals("null")) singer = "";
        if (title.isEmpty() && path != null) {
            String fn = path.substring(path.lastIndexOf('/') + 1);
            int dot = fn.lastIndexOf('.');
            if (dot > 0) fn = fn.substring(0, dot);
            int dash = fn.indexOf(" - ");
            title = dash > 0 ? fn.substring(0, dash).trim() : fn.trim();
            if (singer.isEmpty() && dash > 0) singer = fn.substring(dash + 3).trim();
        }
        return new String[]{title, singer};
    }

    private static final java.util.regex.Pattern TRACK_NO =
            java.util.regex.Pattern.compile("^\\s*(?:(?:disc|cd)\\s*\\d+\\s*[-_.]?\\s*)?\\d{1,3}\\s*[._\\-、)）]+\\s*|^\\s*\\d{1,3}\\s+(?=[^\\x00-\\x7F])",
                    java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern NOISE = java.util.regex.Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:mastering|remaster(?:ed)?)(?:\\s*\\d{4})?(?![\\p{L}\\p{N}])|(?<![\\p{L}\\p{N}])(?:hi-?res|\\d{2}\\s*bit|\\d{2,3}(?:\\.\\d)?\\s*khz|flac|mp3|wav|ape|m4a)(?![\\p{L}\\p{N}])",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    /** 用来搜索 / 发给匹配服务器的歌名：去掉音轨号（01_、03.）、下划线、Mastering/Hi-Res 之类的文件标记 */
    static String cleanTitle(String s) {
        if (s == null) return null;
        String r = TRACK_NO.matcher(s).replaceFirst("");
        r = r.replace('_', ' ');
        r = NOISE.matcher(r).replaceAll(" ");
        r = r.replaceAll("[(\\[（【]\\s*[)\\]）】]", " ").replaceAll("\\s+", " ").trim();
        r = r.replaceAll("[\\s\\-–—]+$", "").trim();
        return r.isEmpty() ? s.trim() : r;
    }

    /** 歌手：文件名里常用下划线隔开多位歌手 */
    static String cleanSinger(String s) {
        if (s == null) return null;
        String r = s.replaceAll("\\s*_\\s*", "/").replaceAll("\\s+", " ").trim();
        return r.isEmpty() ? s.trim() : r;
    }

    static final String SEARCH_MODULE = "music.search.SearchCgiService";
    static final String SEARCH_METHOD = "DoSearchForQQMusicMobile";

    /**
     * 用 QQ音乐 App 自己的网络通道发搜索请求（和 App 搜索框同一个接口，带登录信息）。
     * 回调借用 QQ音乐 里“@歌手”搜索的现成监听类 atsinger.a$e：它把结果按给定类型解析后交给一个接口回调。
     * 阻塞等待，返回响应里 data 部分的 JSON 文本；失败抛异常。
     */
    static String searchInApp(String query) throws Exception {
        Class<?> jrCls = cls("com.tencent.qqmusiccommon.cgi.request.JsonRequest");
        Object jr = jrCls.getConstructor().newInstance();
        Method putStr = jrCls.getMethod("h", String.class, String.class);
        Method putInt = jrCls.getMethod("e", String.class, int.class);
        putStr.invoke(jr, "query", query);
        putStr.invoke(jr, "searchid", String.valueOf(System.currentTimeMillis()));
        putInt.invoke(jr, "search_type", 0);
        putInt.invoke(jr, "page_num", 1);
        putInt.invoke(jr, "num_per_page", 20);
        putInt.invoke(jr, "highlight", 0);
        putInt.invoke(jr, "cat", 2);
        putInt.invoke(jr, "grp", 1);

        Object args = cls("com.tencent.qqmusiccommon.cgi.request.e")
                .getMethod("n", String.class, String.class, jrCls).invoke(null, SEARCH_MODULE, SEARCH_METHOD, jr);

        Class<?> cbIface = cls("com.tencent.qqmusic.business.togetherroom.architecture.data.a$a");
        final String[] result = new String[1];
        final String[] error = new String[1];
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        Object cb = Proxy.newProxyInstance(Match.cl, new Class<?>[]{cbIface}, (p, m, a) -> {
            switch (m.getName()) {
                case "a": {
                    try {
                        Object data = XposedHelpers.callMethod(a[0], "a");
                        if (data != null) result[0] = data.toString();
                        else error[0] = String.valueOf(XposedHelpers.callMethod(a[0], "b"));
                    } catch (Throwable t) { error[0] = String.valueOf(t); }
                    latch.countDown();
                    return null;
                }
                case "hashCode": return System.identityHashCode(p);
                case "equals": return p == a[0];
                case "toString": return "ReQQMusicSearch";
                default: return null;
            }
        });
        Class<?> lsCls = cls("com.tencent.qqmusic.business.timeline.post.atsinger.data.source.a$e");
        java.lang.reflect.Constructor<?> ctor = null;
        for (java.lang.reflect.Constructor<?> c : lsCls.getDeclaredConstructors()) if (c.getParameterTypes().length == 5) ctor = c;
        if (ctor == null) throw new NoSuchMethodException("atsinger.a$e(5)");
        ctor.setAccessible(true);
        Object listener = ctor.newInstance(SEARCH_MODULE, SEARCH_METHOD, jr, cls("com.google.gson.JsonObject"), cb);
        Method send = null;
        for (Method m : args.getClass().getMethods())
            if (m.getName().equals("r") && m.getParameterTypes().length == 1 && m.getParameterTypes()[0].isInstance(listener)) send = m;
        if (send == null) throw new NoSuchMethodException("ModuleRequestArgs.r");
        send.invoke(args, listener);
        if (!latch.await(20, java.util.concurrent.TimeUnit.SECONDS)) throw new java.util.concurrent.TimeoutException("timeout");
        if (result[0] == null) throw new IllegalStateException(String.valueOf(error[0]));
        return result[0];
    }

    /** Q0 复制在线信息时会把时长也换成在线歌的；本地文件的时长要保留文件本身的，否则播放页总时长不对 */
    static void copyOnline(Object s, Object online) {
        long fd = fileDuration(s);
        XposedHelpers.callMethod(s, "Q0", online);
        if (fd > 0) {
            try { XposedHelpers.callMethod(s, Q.SET_DURATION, fd); } catch (Throwable t) { Match.log("set duration", t); }
        }
        android.util.Log.i(Match.TAG, "copy online: file=" + fd + " now=" + duration(s));
    }

    /** 和 QQ音乐 自动匹配成功时做的一样：复制在线信息、标记已匹配、存库、通知界面 */
    static void apply(Object local, Object online) throws Exception {
        copyOnline(local, online);
        try {
            Object up = XposedHelpers.newInstance(cls("com.tencent.qqmusic.business.upgrade.a"), local);
            int h = (Integer) XposedHelpers.callMethod(up, "h");
            int d = (Integer) XposedHelpers.callMethod(up, "d");
            Object pro = XposedHelpers.callMethod(local, "b");
            XposedHelpers.callMethod(pro, Q.PRO_SET_H, h);
            XposedHelpers.callMethod(pro, Q.PRO_SET_D, d);
        } catch (Throwable t) { Match.log("apply quality", t); }
        XposedHelpers.callMethod(local, Q.SET_MATCH_STATE, 2);
        Class<?> song = cls(SONG);
        cls(SONG_SAVER).getMethod("b", song).invoke(null, local);
        try {
            Object mgr = matchManager();
            Method t = mgr.getClass().getDeclaredMethod("t", boolean.class, song);
            t.setAccessible(true);
            t.invoke(mgr, true, local);
        } catch (Throwable t) { Match.log("apply notify", t); }
        updateLibraryCopies(local, online);
        refreshUi(local, online);
        Log.i(Match.TAG, "manual match " + path(local) + " -> " + id(online) + " " + name(online));
    }
}
