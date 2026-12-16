package com.gxgloveyoimiya.reqqmusic;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * QQ音乐本地歌曲匹配，三项各有开关（默认都关）：
 * - 防止错误匹配：自动匹配结果与本地文件时长相差太多时不采用；用户自选或“还原”过的歌曲不再被自动匹配覆盖
 * - 手动选择匹配：歌曲菜单里长按封面或标题，搜索并选择要匹配的歌曲
 * - 启动时匹配全部：启动 30 秒后在后台把还没匹配过的本地歌曲全部匹配一遍
 */
final class Match {
    static final String TAG = Hook.TAG;
    static ClassLoader cl;

    /** 自动匹配允许的最大时长差（毫秒） */
    static final long MAX_DIFF_MS = 10_000;

    private Match() {}

    static void init(ClassLoader loader, boolean guard, boolean manual, boolean all) {
        cl = loader;
        if (guard) {
            try { hookAutoMatch(); } catch (Throwable t) { log("hookAutoMatch", t); }
            try { hookRestore(); } catch (Throwable t) { log("hookRestore", t); }
        }
        if (manual) try { hookMenu(); } catch (Throwable t) { log("hookMenu", t); }
        if (all) try { scheduleMatchAll(); } catch (Throwable t) { log("scheduleMatchAll", t); }
        Log.i(TAG, "match features: guard=" + guard + " manual=" + manual + " all=" + all);
    }

    /** 所有自动匹配（单首、批量、听歌识曲）最后都调 e.b0(本地歌, 在线歌) 把结果写进本地歌 */
    private static void hookAutoMatch() {
        Class<?> song = XposedHelpers.findClass(Songs.SONG, cl);
        XposedHelpers.findAndHookMethod("com.tencent.qqmusicplayerprocess.songinfo.e", cl, "b0", song, song, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Object local = p.args[0], online = p.args[1];
                if (local == null || online == null) return;
                try {
                    if (reject(local, online) != null) p.setResult(false);
                } catch (Throwable t) { log("b0", t); }
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                // QQ音乐 只在本地时长 > 0 时保留它；扫描时没读到时长（存的是 -1）的歌，匹配后会变成在线歌的时长，
                // 播放页总时长、拖动位置都会错。匹配成功后改回文件本身的时长。
                if (!Boolean.TRUE.equals(p.getResult())) return;
                try {
                    Object local = p.args[0];
                    long fd = Songs.fileDuration(local);
                    if (fd > 0 && Math.abs(Songs.duration(local) - fd) > 1000) {
                        XposedHelpers.callMethod(local, Q.SET_DURATION, fd);
                        Log.i(TAG, "  duration restored to file length " + fd);
                    }
                } catch (Throwable t) { log("b0 after", t); }
                queueRefresh(p.args[0], p.args[1]);
            }
        });

        // 听歌识曲（声纹）匹配：b0 返回 false 时这条路既不通知监听者也不通知管理器，等它的歌词加载会一直挂着。
        // 所以在它调 b0 之前先判断，要拒绝就把结果当成“没查到”交给它自己的失败流程。
        try {
            Class<?> fp = XposedHelpers.findClass("com.tencent.qqmusic.business.userdata.localmatch.d$f$a", cl);
            XposedHelpers.findAndHookMethod(fp, "onSuccess", long.class, song, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Object online = p.args[1];
                    if (online == null) return;
                    try {
                        Object local = fingerLocal(p.thisObject, song);
                        if (local != null && reject(local, online) != null) p.args[1] = null;
                    } catch (Throwable t) { log("finger", t); }
                }
            });
        } catch (Throwable t) { log("hook finger", t); }

        // 发给服务器的时长：扫描时没读到（-1）就发 0 秒，服务器没法按时长挑版本。读不到时自己读文件。
        try {
            XposedHelpers.findAndHookMethod("com.tencent.qqmusic.business.userdata.localmatch.f", cl, "a", song, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object r = p.getResult();
                        if (r instanceof Long && (Long) r > 0) return;
                        long fd = Songs.fileDuration(p.args[0]);
                        if (fd > 0) p.setResult(fd);
                    } catch (Throwable t) { log("request duration", t); }
                }
            });
        } catch (Throwable t) { log("hook request duration", t); }

        // 发给匹配服务器的歌名、歌手：QQ音乐 原样发“01_清仙谣”“歌手A_歌手B”，服务器配不上。只在构造匹配请求时清理
        try {
            ThreadLocal<Boolean> inRequest = new ThreadLocal<>();
            XposedHelpers.findAndHookMethod("com.tencent.qqmusic.business.userdata.localmatch.f", cl, "b", song, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) { inRequest.set(Boolean.TRUE); }
                @Override protected void afterHookedMethod(MethodHookParam p) { inRequest.remove(); }
            });
            XposedHelpers.findAndHookMethod("com.tencent.qqmusiccommon.util.parser.h", cl, "addRequestXml", String.class, String.class, boolean.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (inRequest.get() == null || p.args[1] == null) return;
                    String key = (String) p.args[0], v = (String) p.args[1], n = v;
                    if ("song".equals(key)) n = Songs.cleanTitle(v);
                    else if ("singer".equals(key) && !v.contains("未知")) n = Songs.cleanSinger(v);
                    if (!n.equals(v)) { p.args[1] = n; Log.i(TAG, "match request " + key + ": " + v + " -> " + n); }
                }
            });
        } catch (Throwable t) { log("hook match request", t); }

        // 单首匹配：请求前把歌曲 ID 放进“匹配中”集合，只有网络失败才拿出来（还用错了 ID），
        // 成功、没匹配上都留在里面，之后再匹配这首都直接被当成“正在匹配”跳过。结果回来后拿掉。
        try {
            XposedHelpers.findAndHookMethod("com.tencent.qqmusic.business.userdata.localmatch.d$b", cl, "a", int.class, song, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object local = null;
                        for (java.lang.reflect.Field f : p.thisObject.getClass().getDeclaredFields())
                            if (f.getType() == song) { f.setAccessible(true); local = f.get(p.thisObject); break; }
                        if (local == null) return;
                        Object mgr = XposedHelpers.findClass(Songs.MATCH_MANAGER, cl).getMethod("n").invoke(null);
                        java.util.Set<?> busy = (java.util.Set<?>) XposedHelpers.getObjectField(mgr, "b");
                        synchronized (busy) {
                            busy.remove(Songs.id(local));
                            busy.remove(XposedHelpers.callMethod(local, "K2"));
                        }
                    } catch (Throwable t) { log("match busy", t); }
                }
            });
        } catch (Throwable t) { log("hook match busy", t); }

        // “本地扫描歌曲智能匹配”关掉后，退到后台时的补充声纹匹配等几条路仍会跑：开关关着就不跑
        for (String m : new String[]{"j", "k", "l"}) {
            try {
                XposedHelpers.findAndHookMethod(Songs.MATCH_MANAGER, cl, m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            if (!Songs.smartMatchOn()) { p.setResult(null); Log.i(TAG, "smart match off, skip " + m); }
                        } catch (Throwable t) { log("switch " + m, t); }
                    }
                });
            } catch (Throwable t) { log("hook switch " + m, t); }
        }
    }

    /**
     * QQ音乐 自己匹配成功（播放时逐首匹配、匹配全部）后只改数据、存库，不通知界面：
     * 封面、歌词、列表缩略图要等重启才变。这里等它存完（1 秒内没有新的匹配结果）再统一刷新，
     * 和手动匹配后做的一样。匹配全部时结果一批批回来，合并成一次。
     */
    private static final java.util.LinkedHashMap<String, Object[]> pendingRefresh = new java.util.LinkedHashMap<>();
    private static Handler refreshHandler;
    private static final Runnable FLUSH = Match::flushRefresh;

    private static void queueRefresh(Object local, Object online) {
        try {
            String path = Songs.path(local);
            if (path == null || online == null) return;
            synchronized (pendingRefresh) { pendingRefresh.put(path, new Object[]{local, online}); }
            if (refreshHandler == null) {
                android.os.HandlerThread ht = new android.os.HandlerThread("ReQQMusicRefresh");
                ht.start();
                refreshHandler = new Handler(ht.getLooper());
            }
            refreshHandler.removeCallbacks(FLUSH);
            refreshHandler.postDelayed(FLUSH, 1000);
        } catch (Throwable t) { log("queue refresh", t); }
    }

    private static void flushRefresh() {
        java.util.List<Object[]> list;
        synchronized (pendingRefresh) { list = new java.util.ArrayList<>(pendingRefresh.values()); pendingRefresh.clear(); }
        Log.i(TAG, "auto match refresh: " + list.size() + " song(s)");
        for (Object[] o : list) {
            try { Songs.updateLibraryCopies(o[0], o[1]); } catch (Throwable t) { log("refresh copies", t); }
            try { Songs.refreshUi(o[0], o[1]); } catch (Throwable t) { log("refresh ui", t); }
        }
    }

    /** 声纹匹配回调对象 → 外层任务 → 本地歌 */
    private static Object fingerLocal(Object cb, Class<?> song) throws IllegalAccessException {
        for (java.lang.reflect.Field f : cb.getClass().getDeclaredFields()) {
            if (f.getType().getName().endsWith("localmatch.d$f")) {
                f.setAccessible(true);
                Object task = f.get(cb);
                if (task == null) return null;
                for (java.lang.reflect.Field g : task.getClass().getDeclaredFields())
                    if (g.getType() == song) { g.setAccessible(true); return g.get(task); }
            }
        }
        return null;
    }

    /** 不同版本的标记：在线歌带着、本地文件名/标签里没有，就是配到了别的版本 */
    static final String[] VERSION_WORDS = {
            "伴奏", "伴唱", "纯音乐", "instrumental", "inst.", "off vocal", "offvocal", "karaoke", "カラオケ",
            "live", "现场", "演唱会", "tv size", "tv ver", "tvsize", "remix", "piano ver", "acoustic", "demo",
            // 语言版本
            "韩语", "韩文", "korean", "kor ver", "한국어", "日语", "日文", "japanese", "jpn ver", "jp ver", "日本語",
            "英文版", "英语版", "english ver", "eng ver", "中文版", "国语", "普通话", "chinese ver", "粤语", "cantonese",
    };

    static boolean isLanguageWord(String w) {
        int i = java.util.Arrays.asList(VERSION_WORDS).indexOf("韩语");
        return java.util.Arrays.asList(VERSION_WORDS).indexOf(w) >= i;
    }

    /** 韩文（谚文）、日文假名：歌名里有没有这种文字，本地和在线必须一致（多语言版本的歌常常只有这点区别） */
    static boolean hasHangul(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0xAC00 && c <= 0xD7A3) || (c >= 0x1100 && c <= 0x11FF) || (c >= 0x3130 && c <= 0x318F)) return true;
        }
        return false;
    }

    static boolean hasKana(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x3041 && c <= 0x3096) || (c >= 0x30A1 && c <= 0x30FA)) return true;
        }
        return false;
    }

    private static boolean hasCjk(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3041 && c <= 0x30FA) || (c >= 0xAC00 && c <= 0xD7A3)) return true;
        }
        return false;
    }

    /** 本地歌名和在线歌名文字种类不同（韩文版配成中文版之类）时返回原因 */
    static String languageMismatch(String localTitle, String onlineName) {
        if (localTitle == null || onlineName == null || !hasCjk(localTitle)) return null; // 本地是英文/罗马字歌名时没法判断
        if (hasHangul(localTitle) != hasHangul(onlineName)) return "language differs (hangul)";
        if (hasKana(localTitle) != hasKana(onlineName)) return "language differs (kana)";
        return null;
    }

    /** 不采用这个自动匹配结果的原因；采用返回 null */
    static String reject(Object local, Object online) {
        String path = Songs.path(local);
        long onlineId = Songs.id(online);
        Long pin = Pins.get(path);
        long ld = Songs.fileDuration(local), od = Songs.duration(online);
        Log.i(TAG, "auto match " + Songs.name(local) + " -> " + onlineId + " " + Songs.name(online)
                + " / " + Songs.singer(online) + " dur " + ld + " vs " + od + " pin " + pin);
        String why = null;
        if (pin != null) {
            if (pin != onlineId) why = "user pinned " + pin;
        } else if (ld > 0 && od > 0 && Math.abs(ld - od) > MAX_DIFF_MS) {
            why = "duration differs";
        } else {
            String on = (Songs.name(online) + " " + Songs.album(online)).toLowerCase(java.util.Locale.ROOT);
            String[] tags = Songs.fileTags(path);
            String mine = (tags[0] + " " + Songs.name(local) + " " + Songs.album(local) + " " + path).toLowerCase(java.util.Locale.ROOT);
            // 反查只看歌名和文件名，不看文件夹（“日文歌”之类的文件夹名会误判整个文件夹）
            String fname = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
            String mineFile = (tags[0] + " " + Songs.name(local) + " " + fname).toLowerCase(java.util.Locale.ROOT);
            for (String w : VERSION_WORDS) {
                if (contains(on, w) && !contains(mine, w)) { why = "other version (" + w + ")"; break; }
                // 反过来：本地标着某种语言版（文件名/标签里写了“韩语版”“Korean ver.”），在线那首没标
                if (isLanguageWord(w) && contains(mineFile, w) && !contains(on, w)) { why = "other version (not " + w + ")"; break; }
            }
            if (why == null) {
                String localTitle = tags[0].isEmpty() ? Songs.name(local) : tags[0];
                why = languageMismatch(localTitle, Songs.name(online));
            }
        }
        if (why != null) Log.i(TAG, "  rejected: " + why);
        return why;
    }

    /** 英文词按整词找（live 不匹配 alive/deliver），中日文按子串 */
    static boolean contains(String text, String w) {
        if (w.charAt(0) > 0x7f) return text.contains(w);
        int i = -1;
        while ((i = text.indexOf(w, i + 1)) >= 0) {
            boolean l = i == 0 || !Character.isLetter(text.charAt(i - 1));
            int e = i + w.length();
            boolean r = e >= text.length() || !Character.isLetter(text.charAt(e));
            if (l && r) return true;
        }
        return false;
    }

    /** “还原”= 用户不要这个匹配结果：记下来，以后不再自动匹配这首 */
    private static void hookRestore() {
        Class<?> song = XposedHelpers.findClass("com.tencent.qqmusicplayerprocess.songinfo.SongInfo", cl);
        XposedHelpers.findAndHookMethod("com.tencent.qqmusic.common.id3.songidtag.b", cl, "d", song, android.content.Context.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    String path = Songs.path(p.args[0]);
                    Pins.put(path, 0L);
                    Log.i(TAG, "restore " + path);
                } catch (Throwable t) { log("restore", t); }
            }
        });
    }

    /** 播放页 / 列表的歌曲菜单头部：本地歌曲点按封面或标题弹出匹配面板（代替原来的点击动作） */
    private static void hookMenu() {
        Class<?> song = XposedHelpers.findClass("com.tencent.qqmusicplayerprocess.songinfo.SongInfo", cl);
        XposedHelpers.findAndHookMethod("com.tencent.qqmusic.ui.newactionsheet.viewholder.ListActionSheetHeaderViewHolder", cl,
                "showActionSheetTip", song, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                Object s = p.args[0], holder = p.thisObject;
                try {
                    if (s == null || !Songs.isLocal(s)) return;
                    Activity act = (Activity) XposedHelpers.callMethod(holder, "getActivity");
                    View.OnClickListener l = v -> {
                        MatchUi.show(act, s, () -> {
                            try { XposedHelpers.callMethod(holder, "dismissPlayingPopMenu"); } catch (Throwable ignored) {}
                        });
                    };
                    for (String getter : new String[]{"getAlbumCover", "getMScrollTitle"}) {
                        try {
                            View v = (View) XposedHelpers.callMethod(holder, getter);
                            if (v != null) v.setOnClickListener(l);
                        } catch (Throwable t) { log(getter, t); }
                    }
                } catch (Throwable t) { log("menu", t); }
            }
        });
    }

    /** 启动 30 秒后把还没匹配过的本地歌曲全部匹配一遍（QQ音乐自己只在播放时逐首匹配） */
    private static void scheduleMatchAll() {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                if (AutoMatch.on) { AutoMatch.runAll(false); return; }
                if (!Songs.smartMatchOn()) { Log.i(TAG, "smart match switch off, skip match all"); return; }
                Songs.matchAll(false);
                Log.i(TAG, "match all started");
            } catch (Throwable t) { log("matchAll", t); }
        }, 30_000);
    }

    static void log(String where, Throwable t) {
        Log.w(TAG, where, t);
        XposedBridge.log(TAG + " " + where + ": " + t);
    }
}
