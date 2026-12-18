package com.gxgloveyoimiya.reqqmusic;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * QQ音乐（21.0.7.8 测试）：
 * 1. 歌词加载完成（LyricLoadBean 构造）时，后台给原歌词每句注音，有罗马音歌词就用它校正；
 * 2. 歌词行绘制（com.lyricengine 的行对象 v / SentenceUI20）期间拦截 Canvas.drawText，
 *    在汉字上方用同一画笔缩小字号画假名，高亮颜色、描边会一并生效。
 */
public class Hook implements IXposedHookLoadPackage, de.robv.android.xposed.IXposedHookZygoteInit {

    @Override
    public void initZygote(StartupParam sp) {
        Furigana.modulePath = sp.modulePath;
    }

    static final String TAG = "ReQQMusic";
    static final boolean DEBUG = false;

    /** 注音字号相对正文的比例。 */
    static final float RUBY_SCALE = 0.5f;

    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ReQQMusic");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    /** 句子文本 → 注音（当前及最近歌曲） */
    private static final Map<String, List<Furigana.Ruby>> sentenceCache = Collections.synchronizedMap(lru(3000));
    /** 屏幕上的行文本（可能是句子折行后的一部分）→ 注音；空列表表示没有或正在计算 */
    private static final Map<String, List<Furigana.Ruby>> lineCache = Collections.synchronizedMap(lru(3000));
    private static volatile String lastSong;
    private static volatile List<String> currentSentences = Collections.emptyList();
    /**
     * 最近加载过的几份歌词。同一首歌除了原文还会单独加载翻译等歌词（会把 currentSentences 换成翻译），
     * 折行/逐字高亮时画的是原文的一段，要在这几份里都找，不然找不到整句、只能单独硬标这一段。
     */
    private static final java.util.concurrent.CopyOnWriteArrayList<List<String>> recentSongs = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** 当前正在绘制的歌词行文本（每个线程一份）。 */
    private static final ThreadLocal<String> drawingLine = new ThreadLocal<>();
    private static final String NONE = new String("");
    /** 正在画的是翻译行：不标注音（翻译常和原文同字，按文字区分不了，只能按行对象区分）。 */
    private static final String TRANS = new String("");
    /** 已认出的翻译行对象（弱引用，行重新排版后旧对象自动回收）。 */
    private static final java.util.Set<Object> transLines =
            java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()));
    /** 翻译歌词对象 → 上次收集时的行签名（只在主线程读写）。 */
    private static final java.util.Map<Object, Integer> transSig = new java.util.WeakHashMap<>();
    private static final ThreadLocal<java.util.ArrayDeque<String>> lineStack = ThreadLocal.withInitial(java.util.ArrayDeque::new);
    private static final ThreadLocal<Boolean> inRuby = new ThreadLocal<>();
    private static final ThreadLocal<Paint> rubyPaint = ThreadLocal.withInitial(Paint::new);

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        boolean systemUi = "com.android.systemui".equals(lp.packageName);
        if (!"com.tencent.qqmusic".equals(lp.packageName) && !systemUi) return;
        try { // 调试用：setprop debug.reqqmusic.off 1 时整个模块不生效，用来对比原版表现
            if ("1".equals(Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "debug.reqqmusic.off"))) return;
        } catch (Throwable ignored) {
        }
        // 系统界面：“为播放控件中的歌词注音”（在播放卡片的歌名上画注音）；“拆分播放控件中的长句”里放不下的句子缩小字号
        if (systemUi) {
            if (!lp.packageName.equals(lp.processName)) return;
            boolean ruby = pref(SettingsActivity.KEY_LYRIC_TITLE_RUBY), fit = pref(SettingsActivity.KEY_LYRIC_TITLE_SPLIT);
            if (pref(SettingsActivity.KEY_LYRIC_TITLE) && (ruby || fit)) try { ControlRuby.initSystemUi(lp.classLoader, ruby, fit); } catch (Throwable t) { Log.w(TAG, "控件注音: " + t); }
            return;
        }
        // 播放进程：只做“在播放控件中显示歌词”（媒体会话由播放进程更新），其它功能都只在主进程
        if ("com.tencent.qqmusic:QQPlayerService".equals(lp.processName)) {
            if (pref(SettingsActivity.KEY_LYRIC_TITLE)) {
                try { LyricTitle.init(lp.classLoader); } catch (Throwable t) { Log.w(TAG, "控件歌词: " + t); }
                if (pref(SettingsActivity.KEY_LYRIC_TITLE_SPLIT))
                {
                    try { ControlRuby.hookRemoteSplit(lp.classLoader); } catch (Throwable t) { Log.w(TAG, "控件长句拆分: " + t); }
                    try { ControlRuby.markFit(); } catch (Throwable t) { Log.w(TAG, "控件歌词缩小字号: " + t); }
                }
                if (pref(SettingsActivity.KEY_LYRIC_TITLE_RUBY)) {
                    controlRuby = true;
                    try { ControlRuby.initPlayer(lp.classLoader); } catch (Throwable t) { Log.w(TAG, "控件注音: " + t); }
                }
            }
            return;
        }
        if (!lp.packageName.equals(lp.processName)) return;
        ClassLoader cl = lp.classLoader;
        // 各功能开关（模块设置页里改，重启 QQ音乐 后生效）
        boolean furigana = true, guard = false, manual = false, all = false, chorus = false, chorusCustom = false, tagFix = false, importFix = false, moduleMatch = false;
        int chorusColor = SettingsActivity.DEFAULT_CHORUS_COLOR;
        try {
            de.robv.android.xposed.XSharedPreferences sp = new de.robv.android.xposed.XSharedPreferences(BuildConfig.APPLICATION_ID, SettingsActivity.PREFS);
            furigana = sp.getBoolean(SettingsActivity.KEY_FURIGANA, true);
            guard = sp.getBoolean(SettingsActivity.KEY_MATCH_GUARD, false);
            manual = sp.getBoolean(SettingsActivity.KEY_MATCH_MANUAL, false);
            all = sp.getBoolean(SettingsActivity.KEY_MATCH_ALL, false);
            tagFix = sp.getBoolean(SettingsActivity.KEY_TAG_FIX, false);
            importFix = sp.getBoolean(SettingsActivity.KEY_IMPORT_FIX, false);
            controlRuby = sp.getBoolean(SettingsActivity.KEY_LYRIC_TITLE, false) && sp.getBoolean(SettingsActivity.KEY_LYRIC_TITLE_RUBY, false);
            moduleMatch = sp.getBoolean(SettingsActivity.KEY_MATCH_MODULE, false);
            AiJudge.on = sp.getBoolean(SettingsActivity.KEY_AI_MATCH, false);
            AiJudge.url = sp.getString(SettingsActivity.KEY_AI_URL, SettingsActivity.DEFAULT_AI_URL);
            AiJudge.key = sp.getString(SettingsActivity.KEY_AI_KEY, "");
            AiJudge.model = sp.getString(SettingsActivity.KEY_AI_MODEL, "");
            chorus = sp.getBoolean(SettingsActivity.KEY_CHORUS_MARK, false);
            chorusCustom = sp.getBoolean(SettingsActivity.KEY_CHORUS_CUSTOM, false);
            chorusColor = sp.getInt(SettingsActivity.KEY_CHORUS_COLOR, chorusColor);
        } catch (Throwable e) {
            Log.w(TAG, "读取设置失败: " + e);
        }
        Q.init(cl); // 核对容易改名的混淆名（见 Q）
        Match.init(cl, guard, manual, all);
        if (moduleMatch) try { AutoMatch.init(cl); } catch (Throwable t) { Log.w(TAG, "模块匹配: " + t); }
        if (tagFix) try { TagFix.init(cl); } catch (Throwable t) { Log.w(TAG, "标签修正: " + t); }
        if (importFix) try { ImportFix.init(cl); } catch (Throwable t) { Log.w(TAG, "导入歌曲区分: " + t); }
        if (chorus) try { ChorusMark.init(cl, chorusCustom, chorusColor); } catch (Throwable t) { Log.w(TAG, "副歌标记: " + t); }
        // QQ音乐启动（Application 创建完）后检查模块更新；设置里关掉了就什么都不做
        try {
            XposedHelpers.findAndHookMethod(android.app.Instrumentation.class, "callApplicationOnCreate", android.app.Application.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    UpdateCheck.start((android.app.Application) p.args[0]);
                }
            });
        } catch (Throwable e) {
            Log.w(TAG, "挂钩应用启动失败: " + e);
        }
        if (!furigana) { Log.i(TAG, "振假名已关闭"); return; }
        if (!skip("load")) hookLoad(cl);
        // 记下界面上的歌词控件：注音在后台算好后让它们重画一次（暂停时 QQ音乐 不会自己重画，注音就一直出不来）
        try {
            XposedBridge.hookAllConstructors(XposedHelpers.findClass("com.lyricengine.ui.base.BaseLyricView", cl), new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    synchronized (lyricViews) { lyricViews.put((android.view.View) p.thisObject, Boolean.TRUE); }
                }
            });
        } catch (Throwable e) {
            Log.w(TAG, "挂钩歌词控件失败: " + e);
        }
        if (!skip("line")) hookLineDraw(cl, "com.lyricengine.base.v", "a");
        if (!skip("line")) hookLineDraw(cl, "com.lyricengine.ui.base.f", "mText");
        if (!skip("trans"))
        for (String v : new String[]{"com.lyricengine.ui.LineFeedAnimationLyricView$InnerLyricView",
                "com.lyricengine.ui.MultiAnimationLyricView$InnerLyricView", "com.lyricengine.ui.MultiLyricView$d"})
            hookTransOwner(cl, v);
        if (!skip("canvas")) hookCanvas();
        // 底部迷你播放条、播放页顶部的单行歌词（SingleLyricView）也只有一行高，注音会被父容器切掉：
        // 布局后让上面几层不裁剪子内容（只放开裁剪，不改大小和位置）
        if (!skip("clip1")) {
        try {
            XposedHelpers.findAndHookMethod("com.lyricengine.ui.SingleLyricView", cl, "onDraw", Canvas.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    android.view.View v = (android.view.View) p.thisObject;
                    if (v.getTag(0x7f0f0f0f) != null) return;
                    v.setTag(0x7f0f0f0f, Boolean.TRUE);
                    unclipFor(v);
                }
            });
        } catch (Throwable e) {
            Log.w(TAG, "挂钩单行歌词布局失败: " + e);
        }
        }
        // 封面页那行歌词是高度只有一行（81px）的 LineFeedAnimationLyricView，外面套着固定尺寸的容器，
        // 超出顶部的注音会被这几层裁掉。单行高度的歌词控件布局后，让它和上面几层父容器不裁剪子内容。
        if (!skip("clip2")) {
        try {
            // LineFeedAnimationLyricView 本身没重写 onLayout（继承 ScrollView），挂它里面的 InnerLyricView
            XposedHelpers.findAndHookMethod("com.lyricengine.ui.LineFeedAnimationLyricView$InnerLyricView", cl, "onLayout",
                    boolean.class, int.class, int.class, int.class, int.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            if (!(((android.view.View) p.thisObject).getParent() instanceof android.view.View)) return;
                            android.view.View v = (android.view.View) ((android.view.View) p.thisObject).getParent();
                            if (v.getHeight() <= 0 || v.getHeight() > v.getResources().getDisplayMetrics().density * 80) return;
                            if (v.getTag(0x7f0f0f0f) != null) return; // 已放开过（onLayout 很频繁，不必每次都设）
                            v.setTag(0x7f0f0f0f, Boolean.TRUE);
                            if (v instanceof android.view.ViewGroup) {
                                ((android.view.ViewGroup) v).setClipChildren(false);
                                ((android.view.ViewGroup) v).setClipToPadding(false);
                            }
                            unclipFor(v);
                        }
                    });
        } catch (Throwable e) {
            Log.w(TAG, "找不到单行歌词控件: " + e);
        }
        }
        // 封面那行：歌词照原样只露出一行（遮挡关系不变）；这一行里的注音先记下来，
        // 等整个控件画完、裁剪恢复后再浮在上层补画，位置跟着歌词一起滚动。
        // 字已经滚出可见范围的行，注音也不画，不会露出上一行的残影。
        if (!skip("feed")) {
        try {
            XposedHelpers.findAndHookMethod("com.lyricengine.ui.LineFeedAnimationLyricView", cl, "draw", Canvas.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    android.view.View v = (android.view.View) p.thisObject;
                    int h = v.getHeight();
                    if (h <= 0 || h > v.getResources().getDisplayMetrics().density * 80) return;
                    Canvas c = (Canvas) p.args[0];
                    clipSave.set(c.save());
                    c.clipRect(v.getScrollX(), v.getScrollY(), v.getScrollX() + v.getWidth(), v.getScrollY() + h);
                    android.graphics.Matrix entry = c.getMatrix();
                    android.graphics.Matrix inv = new android.graphics.Matrix();
                    entry.invert(inv);
                    entryInverse.set(inv);
                    entryCanvas.set(c);
                    entryView.set(v);
                    deferred.set(new ArrayList<>());
                }

                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    Integer sc = clipSave.get();
                    if (sc == null) return;
                    clipSave.remove();
                    List<Deferred> list = deferred.get();
                    deferred.remove();
                    entryInverse.remove();
                    entryCanvas.remove();
                    entryView.remove();
                    Canvas c = (Canvas) p.args[0];
                    c.restoreToCount(sc);
                    android.view.View v = (android.view.View) p.thisObject;
                    // 里面的歌词这一帧没重画（只是滚动）时没有新记录，沿用上次记下的
                    if (list != null && (!list.isEmpty() || Boolean.TRUE.equals(childDrew.get()))) deferCache.put(v, list);
                    else list = deferCache.get(v);
                    childDrew.remove();
                    if (list == null) return;
                    android.graphics.Matrix entry = c.getMatrix();
                    float winTop = 0, winBottom = v.getHeight();
                    // 静止时当前行（字完整落在窗口里）的基线位置，用来算注音刚好需要的顶部空间
                    for (Deferred d : list) {
                        float t0 = d.top - v.getScrollY(), b0 = d.bottom - v.getScrollY();
                        if (t0 >= -1 && b0 <= winBottom + 1) { restBase.put(v, b0); break; }
                    }
                    Float rb = restBase.get(v);
                    float base = rb != null ? rb : winBottom * 0.8f;
                    for (Deferred d : list) {
                        int save = c.save();
                        android.graphics.Matrix old = null;
                        try {
                            // 注音所在的窗口 = 原来那一行的窗口 + 顶部刚好放下注音的一条；位置固定，
                            // 歌词上滑时注音（在字上方）先碰到上边缘先消失，下一行的注音从下边缘先露出
                            float t = d.top - v.getScrollY(), b = d.bottom - v.getScrollY();
                            if (b <= winTop - d.shift || t >= winBottom + d.shift) continue;
                            c.setMatrix(entry);
                            int sx = v.getScrollX(), sy = v.getScrollY(), wd = v.getWidth();
                            // 注音静止时的顶边（窗口坐标）再留 2px，正好包住注音，不多留
                            float room = Math.max(0f, d.shift + d.paint.getTextSize() * 0.95f - base + 2f);
                            c.clipRect(sx - wd, sy - room, sx + 2 * wd, sy + winBottom);
                            android.graphics.Matrix m = new android.graphics.Matrix(d.matrix);
                            m.postConcat(entry);
                            c.setMatrix(m);
                            // 卡拉OK 高亮那一遍是用左右裁剪只露出已唱部分：注音也只在同样的左右范围里画
                            c.clipRect(d.clipLeft, -100000f, d.clipRight, 100000f);
                            if (d.shader != null) {
                                old = new android.graphics.Matrix();
                                if (!d.shader.getLocalMatrix(old)) old.reset();
                                d.shader.setLocalMatrix(d.shaderMatrix);
                            }
                            c.drawText(d.text, d.x, d.y, d.paint);
                        } catch (Throwable e) {
                            if (DEBUG) Log.w(TAG, "补画注音出错", e);
                        } finally {
                            if (old != null) d.shader.setLocalMatrix(old);
                            c.restoreToCount(save);
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Log.w(TAG, "挂钩单行歌词绘制失败: " + e);
        }
        }
        // 硬件加速下，里面的歌词 View 单独重画时不会经过外层的 draw()：这时注音会被直接画一遍，
        // 加上外层补画的那一遍就成了两层（颜色变深/上下不一）。所以单独重画时也只记录，
        // 交给外层补画，并让外层重画一次。
        if (!skip("inner")) {
        try {
            XposedHelpers.findAndHookMethod("com.lyricengine.ui.LineFeedAnimationLyricView$InnerLyricView", cl, "onDraw", Canvas.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    // 已在外层 draw() 里：标记“内层这次真的重画了”，外层就用这次的结果（哪怕是空的，
                    // 比如切到没有歌词的歌），不再沿用上一次缓存的注音
                    if (deferred.get() != null) { childDrew.set(Boolean.TRUE); return; }
                    android.view.View inner = (android.view.View) p.thisObject;
                    if (!(inner.getParent() instanceof android.view.View)) return;
                    android.view.View outer = (android.view.View) inner.getParent();
                    int h = outer.getHeight();
                    if (h <= 0 || h > outer.getResources().getDisplayMetrics().density * 80) return;
                    deferred.set(new ArrayList<>());
                    entryView.set(outer);
                    innerOwned.set(Boolean.TRUE);
                }

                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (innerOwned.get() == null) return;
                    innerOwned.remove();
                    List<Deferred> list = deferred.get();
                    deferred.remove();
                    android.view.View outer = entryView.get();
                    entryView.remove();
                    childDrew.remove();
                    if (outer == null || list == null) return;
                    deferCache.put(outer, list); // 内层单独重画过：以这次为准
                    outer.invalidate();
                }
            });
        } catch (Throwable e) {
            Log.w(TAG, "挂钩单行歌词内层绘制失败: " + e);
        }
        }
        // 换行动画期间 QQ音乐把当前行/上一行先画成只有一行高的位图（getGradientBitmap）再缩放绘制，
        // 位图里放不下注音。记下位图里那行字的位置和画笔，画位图时按同样的缩放补画注音。
        if (!skip("bmp")) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("com.lyricengine.ui.LineFeedAnimationLyricView$InnerLyricView", cl),
                    "getGradientBitmap", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam p) {
                            bitmapText.set(new BitmapLine[1]);
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            BitmapLine[] h = bitmapText.get();
                            bitmapText.remove();
                            if (h != null && h[0] != null && p.getResult() instanceof android.graphics.Bitmap)
                                bitmapLines.put((android.graphics.Bitmap) p.getResult(), h[0]);
                        }
                    });
            hookDrawBitmap();
            Log.i(TAG, "已挂钩换行位图动画");
        } catch (Throwable e) {
            Log.w(TAG, "挂钩换行位图动画失败: " + e);
        }
        }
    }


    /** 让一行高的歌词控件 v 能在自身上方画出注音：放开上面几层父容器的裁剪 */
    static void unclipFor(android.view.View v) {
        android.view.ViewParent pp = v.getParent();
        for (int k = 0; k < 4 && pp instanceof android.view.ViewGroup; k++, pp = pp.getParent()) {
            ((android.view.ViewGroup) pp).setClipChildren(false);
            ((android.view.ViewGroup) pp).setClipToPadding(false);
        }
    }

    private static final java.util.Map<android.view.View, Boolean> lyricViews = new java.util.WeakHashMap<>();
    private static final Runnable REFRESH = () -> {
        List<android.view.View> vs;
        synchronized (lyricViews) { vs = new ArrayList<>(lyricViews.keySet()); }
        for (android.view.View v : vs) {
            if (!v.isAttachedToWindow()) continue;
            v.invalidate();
            // 封面那行的注音由外层补画（见 feed）：外层也要重画
            if (v.getParent() instanceof android.view.View) ((android.view.View) v.getParent()).invalidate();
        }
    };

    /** 注音结果有更新：稍后让歌词控件重画（多行同时算好时合并成一次） */
    static void refreshLyrics() {
        if (main == null) main = new android.os.Handler(android.os.Looper.getMainLooper());
        main.removeCallbacks(REFRESH);
        main.postDelayed(REFRESH, 30);
    }

    /** 调试：setprop debug.reqqmusic.skip "canvas,bmp" 之类，跳过指定挂钩（查性能问题时逐个排除） */
    private static String skipList;
    /** 读一个默认关闭的开关；读不到按关闭处理 */
    private static boolean pref(String key) {
        try {
            return new de.robv.android.xposed.XSharedPreferences(BuildConfig.APPLICATION_ID, SettingsActivity.PREFS).getBoolean(key, false);
        } catch (Throwable e) {
            Log.w(TAG, "读取设置失败: " + e);
            return false;
        }
    }

    /** “为播放控件中的歌词注音”：主进程把整首注音写给播放进程 */
    static volatile boolean controlRuby;

    static boolean skip(String k) {
        if (skipList == null) {
            try { skipList = "," + Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "debug.reqqmusic.skip") + ","; }
            catch (Throwable t) { skipList = ""; }
        }
        boolean r = skipList.contains("," + k + ",");
        if (r) Log.i(TAG, "调试：跳过挂钩 " + k);
        return r;
    }

    // ---------------- 歌词加载 ----------------

    private void hookLoad(ClassLoader cl) {
        Class<?> bean = XposedHelpers.findClassIfExists("com.tencent.qqmusic.business.lyricnew.load.model.b", cl);
        Class<?> lyric = XposedHelpers.findClassIfExists("com.lyricengine.base.k", cl);
        if (bean == null || lyric == null) {
            Log.w(TAG, "找不到歌词加载类，只能逐行注音（无罗马音校正）");
            return;
        }
        XposedBridge.hookAllConstructors(bean, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                Object[] a = p.args;
                if (a == null || a.length < 4) return;
                Object lrc = a[1], roma = a[3];
                if (!lyric.isInstance(lrc)) return;
                final List<Object[]> lines = sentences(lrc);
                final List<Object[]> romaLines = lyric.isInstance(roma) ? sentences(roma) : Collections.emptyList();
                if (lines.isEmpty()) return;
                String sig = lines.size() + "|" + romaLines.size() + "|" + lines.get(0)[0] + "|" + lines.get(lines.size() - 1)[0];
                if (sig.equals(lastSong)) return;
                lastSong = sig;
                if (controlRuby) ControlRuby.markMainSong(sig);
                // 若播放进程后台切歌时已算好并写入共享缓存，直接复用，免去 1.5 秒等待和词典重载
                List<String> cachedTexts = new ArrayList<>();
                if (controlRuby && ControlRuby.loadSongInto(lines, sentenceCache, cachedTexts)) {
                    songJapanese = true;
                    currentSentences = cachedTexts;
                    pushRecent(cachedTexts);
                    songPending = false;
                    lineCache.clear();
                    refreshLyrics();
                    Log.i(TAG, "命中共享注音缓存：" + cachedTexts.size() + " 句，首句：" + cachedTexts.get(0));
                    return;
                }
                // 切歌时 QQ音乐 同时在换封面、做转场动画；词典加载要分配上百 MB，马上开始会让主线程等 GC，
                // 封面迟迟换不过来。稍等界面换完再开始（这期间画到的行照常排队，整首算完后统一用整首的结果）
                if (main == null) main = new android.os.Handler(android.os.Looper.getMainLooper());
                songPending = true;
                main.postDelayed(() -> worker.execute(() -> {
                    long t = System.currentTimeMillis();
                    try { annotateSong(lines, romaLines); } finally { songPending = false; lineCache.clear(); refreshLyrics(); }
                    Log.i(TAG, "耗时 " + (System.currentTimeMillis() - t) + "ms");
                    scheduleRelease();
                }), SONG_START_DELAY_MS);
            }
        });
        Log.i(TAG, "已挂钩歌词加载");
    }

    /** 把一首歌放到“最近几首”最前面，只留 3 首；主线程和注音线程都会调用 */
    private static void pushRecent(List<String> texts) {
        synchronized (recentSongs) {
            recentSongs.add(0, texts);
            while (recentSongs.size() > 3) recentSongs.remove(recentSongs.size() - 1);
        }
    }

    static void runInWorker(Runnable r) {
        worker.execute(r);
    }

    /** 取出歌词对象里每句的 [文本, 开始时间]。 */
    static List<Object[]> sentences(Object lyric) {
        List<Object[]> out = new ArrayList<>();
        try {
            Object list = XposedHelpers.getObjectField(lyric, "e");
            if (!(list instanceof List)) return out;
            for (Object s : (List<?>) list) {
                Object text = XposedHelpers.getObjectField(s, "a");
                long start = XposedHelpers.getLongField(s, "b");
                if (text instanceof String) out.add(new Object[]{text, start});
            }
        } catch (Throwable e) {
            Log.w(TAG, "读取歌词句子失败: " + e);
        }
        return out;
    }

    static void annotateSong(List<Object[]> lines, List<Object[]> roma) {
        try {
            boolean byIndex = roma.size() == lines.size();
            List<String> texts = new ArrayList<>();
            int done = 0, fixed = 0, withRoma = 0;
            Furigana.romaMismatch = 0;
            // 按整首判断是否日文歌：含汉字或假名的行里，带假名的占三成以上
            int cjk = 0, kana = 0;
            for (Object[] l : lines) {
                String t = (String) l[0];
                boolean k = Kana.looksJapanese(t);
                if (k || Kana.hasKanji(t)) cjk++;
                if (k) kana++;
            }
            boolean jp = cjk > 0 && kana * 10 >= cjk * 3;
            NameLookup.load();
            Furigana.pendingWords.get().clear();
            final java.util.Map<String, String> lineRoma = new java.util.HashMap<>(); // 每句用到的罗马音（查到新词后重算用）
            List<String> who = new ArrayList<>();   // 要现场查读音的人名
            List<Integer> nameLines = new ArrayList<>(); // 含人名的行（标题行、作词作曲行），查到后重算
            songJapanese = jp;
            for (int i = 0; i < lines.size(); i++) {
                String text = (String) lines.get(i)[0];
                long start = (Long) lines.get(i)[1];
                texts.add(text);
                if (jp && Furigana.isCredit(text)) {
                    int c = Math.max(text.indexOf(':'), text.indexOf('：'));
                    for (String n : NameLookup.candidates(text.substring(c + 1))) if (!who.contains(n)) who.add(n);
                    nameLines.add(i);
                }
                if (!jp || !Kana.hasRubyTarget(text)) { sentenceCache.put(text, Collections.emptyList()); continue; }
                String r = null;
                if (!roma.isEmpty()) {
                    if (byIndex && Math.abs((Long) roma.get(i)[1] - start) < 1500) r = (String) roma.get(i)[0];
                    else {
                        // 行数对不上时按开始时间找最近的一句（2 秒内）
                        long best = 2000;
                        for (Object[] x : roma) {
                            long d = Math.abs((Long) x[1] - start);
                            if (d < best) { best = d; r = (String) x[0]; }
                        }
                    }
                }
                if (r != null && r.trim().isEmpty()) r = null;
                // 开头的“歌名 - 歌手”行：歌名按括号分段，是日文的段才标；歌手部分只按艺人名单标实际读音
                if (i < 3) {
                    int dash = text.indexOf(" - ");
                    if (dash > 0) {
                        for (String n : NameLookup.candidates(text.substring(dash + 3))) if (!who.contains(n)) who.add(n);
                        nameLines.add(i);
                        sentenceCache.put(text, titleLine(text, dash));
                        done++;
                        continue;
                    }
                }
                // 没有假名的纯汉字行：含简体专用字的当作中文跳过。
                // 署名行除外：职务名常是简体（“词：内澤崇仁”），只标冒号后面名单里的日文人名，不受影响
                if (!Furigana.isCredit(text) && !Kana.looksJapanese(text) && Kana.hasChineseOnly(text)) { sentenceCache.put(text, Collections.emptyList()); continue; }
                lineRoma.put(text, r == null ? "" : r);
                List<Furigana.Ruby> rb = Furigana.annotate(text, r, true);
                if (r != null) {
                    withRoma++;
                    // 只为统计“校正了几句”再算一遍无罗马音的结果；这一遍记下的待查词不算（这句有罗马音，不用查）
                    java.util.Set<String> keep = new java.util.HashSet<>(Furigana.pendingWords.get());
                    List<Furigana.Ruby> plain = Furigana.annotate(text, null, true);
                    Furigana.pendingWords.get().retainAll(keep);
                    if (!plain.toString().equals(rb.toString())) fixed++;
                }
                sentenceCache.put(text, rb);
                done++;
            }
            currentSentences = texts;
            pushRecent(texts);
            if (controlRuby && jp) ControlRuby.save(recentSongs, sentenceCache);
            lineCache.clear();
            final List<String> words = new ArrayList<>(Furigana.pendingWords.get());
            Furigana.pendingWords.get().clear();
            if (!who.isEmpty() || !words.isEmpty()) {
                final List<String> mine = texts;
                lookup.execute(() -> {
                    boolean gotName = !who.isEmpty() && NameLookup.resolve(who);
                    // 词典不认识、又没有罗马音可核对的词（如“銀花”），去コトバンク查读音
                    boolean gotWord = !words.isEmpty() && NameLookup.resolveWords(words);
                    if (!(gotName || gotWord)) return;
                    // 查到后回到注音线程重算：和整首注音用同一个线程，不会两边同时占着词典，用完也会按时释放。
                    // 只要这首歌还在最近加载的几份歌词里就重算（QQ音乐加载完原文后常紧接着加载别的歌词）
                    worker.execute(() -> {
                    boolean live = false;
                    for (List<String> x : recentSongs) if (x == mine) live = true;
                    if (!live) return;
                    if (gotName) for (int k : nameLines) {
                        String t = (String) lines.get(k)[0];
                        int dash = t.indexOf(" - ");
                        sentenceCache.put(t, k < 3 && dash > 0 ? titleLine(t, dash) : Furigana.annotate(t, null, true));
                    }
                    if (gotWord) for (java.util.Map.Entry<String, String> e : lineRoma.entrySet()) {
                        boolean has = false;
                        for (String w : words) if (e.getKey().contains(w)) has = true;
                        if (has) sentenceCache.put(e.getKey(), Furigana.annotate(e.getKey(), e.getValue().isEmpty() ? null : e.getValue(), true));
                    }
                    Furigana.pendingWords.get().clear();
                    lineCache.clear();
                    if (controlRuby) ControlRuby.save(recentSongs, sentenceCache);
                    refreshLyrics();
                    scheduleRelease();
                    });
                });
            }
            Log.i(TAG, (jp ? "日文歌（" : "非日文歌（") + kana + "/" + cjk + " 行带假名）首句：" + texts.get(0));
            Log.i(TAG, "整首注音完成：" + done + " 句，罗马音 " + roma.size() + " 句，配上 " + withRoma + " 句，对不上 " + Furigana.romaMismatch + " 句，校正 " + fixed + " 句");
        } catch (Throwable e) {
            Log.e(TAG, "整首注音失败", e);
        }
    }

    /** 现场查人名读音用的单独线程（联网慢，不挡注音）。 */
    private static final java.util.concurrent.ExecutorService lookup = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        // 联网查读音：低优先级、守护线程，不和界面抢 CPU，也不拖住进程退出
        Thread t = new Thread(r, "ReQQMusic-lookup");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });

    /** “歌名 - 歌手”行的注音。 */
    static List<Furigana.Ruby> titleLine(String text, int dash) {
        List<Furigana.Ruby> out = new ArrayList<>();
        // 歌名：按括号拆段（“ラブレター (情书)”里括号内常是中文译名），每段单独判断是不是日文
        int segStart = 0;
        for (int k = 0; k <= dash; k++) {
            char c = k < dash ? text.charAt(k) : '(';
            if ("()（）[]【】「」『』".indexOf(c) < 0) continue;
            String seg = text.substring(segStart, k);
            if (Kana.hasKanji(seg) && !Kana.hasChineseOnly(seg)) {
                // 带假名，或纯汉字但没有日文里不存在的字（整首已判定为日文歌）：当作日文
                for (Furigana.Ruby r : Furigana.annotate(seg, null, true))
                    out.add(new Furigana.Ruby(r.start + segStart, r.end + segStart, r.reading));
            }
            segStart = k + 1;
        }
        // 歌手：只标名单里有的名字
        out.addAll(Furigana.nameRubies(text, dash + 3, text.length(), null));
        return out;
    }

    /** 当前歌是否日文歌；还没加载过歌词时为 null（退回逐行判断）。 */
    private static volatile Boolean songJapanese;

    /** 歌词加载后等多久再开始整首注音（让切歌的封面、动画先完成） */
    private static final long SONG_START_DELAY_MS = 1500;
    /** 整首注音已排上但还没做完：这期间单行不自己算（算了也会被整首的结果替换，还会提前加载词典） */
    private static volatile boolean songPending;

    private static volatile long lastUse;
    /** 主线程 Handler：用时再建（类在 zygote 里加载时还没有主线程 Looper，提前建会让整个模块加载失败） */
    private static android.os.Handler main;

    /** 词典约占 150MB：最后一次使用 30 秒后释放，下首歌再加载。 */
    static void scheduleRelease() {
        final long mark = lastUse = System.currentTimeMillis();
        if (main == null) main = new android.os.Handler(android.os.Looper.getMainLooper());
        main.postDelayed(() -> worker.execute(() -> {
            if (lastUse == mark) {
                Furigana.release();
                Log.i(TAG, "已释放词典");
            }
        }), 30000);
    }

    /** 查一行文字的注音；没有就后台计算，本次先不画。 */
    static List<Furigana.Ruby> rubiesForLine(String line) {
        List<Furigana.Ruby> r = lineCache.get(line);
        if (r != null) return r;
        r = fromSongs(line);
        if (r != null) {
            lineCache.put(line, r);
            return r;
        }
        lineCache.put(line, Collections.emptyList());
        // 当前歌已判定为非日文歌时，它自己的歌词行（含折行片段）一律不标
        if (Boolean.FALSE.equals(songJapanese)) {
            for (String s : currentSentences) if (s.contains(line)) return Collections.emptyList();
        }
        if (Kana.hasRubyTarget(line) && Kana.looksJapanese(line)) {
            if (songPending) return Collections.emptyList();
            worker.execute(() -> {
                try {
                    // 歌词刚加载时，整首注音还没做完，界面就已经在画了，这些行会先排队单独计算。
                    // 但队列里整首注音排在前面：轮到这里时整首（带罗马音校正）的结果已经有了，
                    // 必须用整首的，不能再用单独硬标的结果把它盖掉（否则 私 会变回 わたくし、銀花 会丢注音）。
                    List<Furigana.Ruby> song = fromSongs(line);
                    lineCache.put(line, song != null ? song : Furigana.annotate(line, null));
                    refreshLyrics();
                    scheduleRelease();
                } catch (Throwable e) {
                    Log.w(TAG, "注音失败: " + e);
                }
            });
        }
        return Collections.emptyList();
    }

    /** 在整首注音的结果里找这一行（整句，或折行后的一部分）；找不到返回 null。 */
    private static List<Furigana.Ruby> fromSongs(String line) {
        List<Furigana.Ruby> r = sentenceCache.get(line);
        if (r == null) {
            // 折行后的一部分：在最近加载的几份歌词的句子里找
            search:
            for (List<String> song : recentSongs) for (String s : song) {
                int off = s.indexOf(line);
                if (off < 0 || s.length() == line.length()) continue;
                List<Furigana.Ruby> whole = sentenceCache.get(s);
                if (whole == null) continue;
                List<Furigana.Ruby> part = new ArrayList<>();
                for (Furigana.Ruby x : whole) {
                    if (x.start >= off && x.end <= off + line.length())
                        part.add(new Furigana.Ruby(x.start - off, x.end - off, x.reading));
                    else if (x.parts != null && x.start < off + line.length() && x.end > off)
                        // 折行正好把一个词切开：这一半里放得下的各段照原样标
                        for (Furigana.Ruby y : x.parts)
                            if (y.start >= off && y.end <= off + line.length())
                                part.add(new Furigana.Ruby(y.start - off, y.end - off, y.reading));
                }
                r = part;
                break search;
            }
        }
        return r;
    }

    // ---------------- 绘制 ----------------

    private void hookLineDraw(ClassLoader cl, String cls, String textField) {
        Class<?> c = XposedHelpers.findClassIfExists(cls, cl);
        if (c == null) {
            Log.w(TAG, "找不到 " + cls);
            return;
        }
        XC_MethodHook h = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                Object t = XposedHelpers.getObjectField(p.thisObject, textField);
                // 嵌套调用时保存外层，after 里恢复（Vector 的旧 API 没有 setObjectExtra，自己用栈）
                lineStack.get().push(drawingLine.get() == null ? NONE : drawingLine.get());
                if (transLines.contains(p.thisObject)) drawingLine.set(TRANS);
                else drawingLine.set(t instanceof String ? (String) t : null);
            }

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                java.util.ArrayDeque<String> st = lineStack.get();
                String prev = st.isEmpty() ? NONE : st.pop();
                drawingLine.set(prev == NONE ? null : prev);
            }
        };
        int n = 0;
        for (Method m : c.getDeclaredMethods()) {
            Class<?>[] ps = m.getParameterTypes();
            if (Modifier.isStatic(m.getModifiers()) || Modifier.isAbstract(m.getModifiers())) continue;
            if (ps.length > 0 && ps[0] == Canvas.class) {
                XposedBridge.hookMethod(m, h);
                n++;
            }
        }
        Log.i(TAG, "已挂钩 " + cls + " 的 " + n + " 个绘制方法");
    }

    /** 歌词控件绘制前，把它的翻译歌词（trLyric，原文下面那一行行翻译）的行对象记进 transLines。 */
    private void hookTransOwner(ClassLoader cl, String cls) {
        Class<?> c = XposedHelpers.findClassIfExists(cls, cl);
        if (c == null) return;
        final java.lang.reflect.Field tf;
        try {
            tf = c.getDeclaredField("trLyric");
            tf.setAccessible(true);
        } catch (Throwable e) {
            Log.w(TAG, cls + " 找不到 trLyric: " + e);
            return;
        }
        XposedBridge.hookAllMethods(c, "onDraw", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    markTrans(tf.get(p.thisObject));
                } catch (Throwable e) {
                    if (DEBUG) Log.w(TAG, "取翻译行失败", e);
                }
            }
        });
    }

    /** 歌词 k.e（句子列表）、句子 u.e / u.f（两种行对象列表：旧 v / 新 SentenceUI20）。每帧都要读，字段只反射一次。 */
    private static java.lang.reflect.Field lyricSentences, sentenceLinesOld, sentenceLinesNew;

    /** 记下翻译歌词里所有句子的行对象。每帧都会调用：先只算签名，行数或末行对象变了（重新排版）才收集。 */
    private static void markTrans(Object tr) throws IllegalAccessException {
        if (tr == null) return;
        if (lyricSentences == null) lyricSentences = field(tr.getClass(), "e");
        Object list = lyricSentences.get(tr);
        if (!(list instanceof List) || ((List<?>) list).isEmpty()) return;
        List<?> sentences = (List<?>) list;
        if (sentenceLinesNew == null) {
            Class<?> u = sentences.get(0).getClass();
            sentenceLinesOld = field(u, "e");
            sentenceLinesNew = field(u, "f");
        }
        int sig = 1;
        for (Object u : sentences) {
            sig = sig(sig, sentenceLinesOld.get(u));
            sig = sig(sig, sentenceLinesNew.get(u));
        }
        Integer old = transSig.get(tr);
        if (old != null && old == sig) return;
        transSig.put(tr, sig);
        for (Object u : sentences) {
            Object a = sentenceLinesOld.get(u), b = sentenceLinesNew.get(u);
            if (a instanceof List) transLines.addAll((List<?>) a);
            if (b instanceof List) transLines.addAll((List<?>) b);
        }
    }

    private static java.lang.reflect.Field field(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                java.lang.reflect.Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new IllegalStateException(c.getName() + " 没有字段 " + name);
    }

    private static int sig(int sig, Object l) {
        if (!(l instanceof List)) return sig;
        List<?> ls = (List<?>) l;
        sig = sig * 31 + ls.size();
        return ls.isEmpty() ? sig : sig * 31 + System.identityHashCode(ls.get(ls.size() - 1));
    }

    private void hookCanvas() {
        XC_MethodHook h = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                String line = drawingLine.get();
                if (line == TRANS) return;
                BitmapLine[] bh = bitmapText.get();
                if (line == null && bh != null && bh[0] == null && p.args[0] instanceof String) {
                    bh[0] = new BitmapLine((String) p.args[0], (Float) p.args[1], (Float) p.args[2], new Paint((Paint) p.args[3]));
                    return;
                }
                if (line == null || inRuby.get() != null) return;
                if (deferred.get() != null) childDrew.set(Boolean.TRUE);
                try {
                    inRuby.set(Boolean.TRUE);
                    drawRuby((Canvas) p.thisObject, (String) p.args[0], (Float) p.args[1], (Float) p.args[2], (Paint) p.args[3], line);
                } catch (Throwable e) {
                    if (DEBUG) Log.w(TAG, "画注音出错", e);
                } finally {
                    inRuby.remove();
                }
            }
        };
        // 硬件加速时实际是 RecordingCanvas，它在 BaseRecordingCanvas 里重写了 drawText，只挂 Canvas 抓不到
        for (String cn : new String[]{"android.graphics.BaseCanvas", "android.graphics.Canvas", "android.graphics.BaseRecordingCanvas", "android.graphics.RecordingCanvas"}) {
            try {
                Class<?> c = Class.forName(cn);
                Method m = c.getDeclaredMethod("drawText", String.class, float.class, float.class, Paint.class);
                XposedBridge.hookMethod(m, h);
                Log.i(TAG, "已挂钩 " + cn + ".drawText");
            } catch (Throwable ignored) {
            }
        }
    }

    static final class BitmapLine {
        final String text;
        final float x, y;
        final Paint paint;

        BitmapLine(String text, float x, float y, Paint paint) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.paint = paint;
        }
    }

    private static final ThreadLocal<Integer> clipSave = new ThreadLocal<>();
    private static final ThreadLocal<List<Deferred>> deferred = new ThreadLocal<>();
    private static final ThreadLocal<android.graphics.Matrix> entryInverse = new ThreadLocal<>();
    private static final ThreadLocal<Canvas> entryCanvas = new ThreadLocal<>();
    private static final ThreadLocal<android.view.View> entryView = new ThreadLocal<>();
    private static final Map<Object, Float> restBase = Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final ThreadLocal<Boolean> innerOwned = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> childDrew = new ThreadLocal<>();
    private static final Map<Object, List<Deferred>> deferCache = Collections.synchronizedMap(new java.util.WeakHashMap<>());

    static final class Deferred {
        final android.graphics.Matrix matrix, shaderMatrix;
        final String text;
        final float x, y, top, bottom, shift, clipLeft, clipRight;
        final Paint paint;
        final android.graphics.Shader shader;

        Deferred(android.graphics.Matrix matrix, float clipLeft, float clipRight, float top, float bottom, float shift, String text, float x, float y, Paint paint, android.graphics.Shader shader, android.graphics.Matrix shaderMatrix) {
            this.matrix = matrix;
            this.top = top;
            this.bottom = bottom;
            this.shift = shift;
            this.clipLeft = clipLeft;
            this.clipRight = clipRight;
            this.text = text;
            this.x = x;
            this.y = y;
            this.paint = paint;
            this.shader = shader;
            this.shaderMatrix = shaderMatrix;
        }
    }
    private static final ThreadLocal<BitmapLine[]> bitmapText = new ThreadLocal<>();
    private static final Map<android.graphics.Bitmap, BitmapLine> bitmapLines = Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private void hookDrawBitmap() {
        XC_MethodHook h = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (bitmapLines.isEmpty() || inRuby.get() != null) return;
                android.graphics.Bitmap bmp = (android.graphics.Bitmap) p.args[0];
                BitmapLine bl = bitmapLines.get(bmp);
                android.graphics.RectF dst = (android.graphics.RectF) p.args[2];
                if (bl == null || dst == null || bmp.getWidth() <= 0 || bmp.getHeight() <= 0) return;
                Canvas c = (Canvas) p.thisObject;
                Paint drawPaint = (Paint) p.args[3];
                int save = c.save();
                try {
                    inRuby.set(Boolean.TRUE);
                    c.translate(dst.left, dst.top);
                    c.scale(dst.width() / bmp.getWidth(), dst.height() / bmp.getHeight());
                    Paint paint = bl.paint;
                    if (drawPaint != null && drawPaint.getAlpha() < 255) {
                        paint = new Paint(bl.paint);
                        paint.setAlpha(bl.paint.getAlpha() * drawPaint.getAlpha() / 255);
                    }
                    drawRuby(c, bl.text, bl.x, bl.y, paint, bl.text);
                } catch (Throwable e) {
                    if (DEBUG) Log.w(TAG, "位图补画注音出错", e);
                } finally {
                    c.restoreToCount(save);
                    inRuby.remove();
                }
            }
        };
        for (String cn : new String[]{"android.graphics.BaseCanvas", "android.graphics.Canvas", "android.graphics.BaseRecordingCanvas", "android.graphics.RecordingCanvas"}) {
            try {
                Method m = Class.forName(cn).getDeclaredMethod("drawBitmap", android.graphics.Bitmap.class, android.graphics.Rect.class, android.graphics.RectF.class, Paint.class);
                XposedBridge.hookMethod(m, h);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void drawRuby(Canvas c, String s, float x, float y, Paint p, String line) {
        if (s == null || s.isEmpty() || p == null) return;
        List<Furigana.Ruby> rubies = rubiesForLine(line);
        if (rubies.isEmpty()) return;
        int off = line.startsWith(s) ? 0 : line.indexOf(s);
        if (off < 0) return;
        int end = off + s.length();

        float left = x;
        Paint.Align align = p.getTextAlign();
        if (align == Paint.Align.CENTER) left = x - p.measureText(s) / 2f;
        else if (align == Paint.Align.RIGHT) left = x - p.measureText(s);

        float size = p.getTextSize();
        Paint rp = rubyPaint.get();
        rp.set(p);
        rp.setTextAlign(Paint.Align.CENTER);
        rp.setTextSize(size * RUBY_SCALE);
        if (p.getStyle() != Paint.Style.FILL) rp.setStrokeWidth(p.getStrokeWidth() * RUBY_SCALE);
        // 正文字形顶部约在基线上方 0.88 个字号处，注音基线再往上留一点空隙
        float baseline = y - size * 0.92f;
        // 画笔若带渐变（封面页单行歌词是竖直渐变，只覆盖正文那一行），注音会落进透明区：
        // 画注音期间把渐变往上平移同样距离，画完恢复。
        android.graphics.Shader sh = p.getShader();
        android.graphics.Matrix saved = null;
        if (sh != null) {
            saved = new android.graphics.Matrix();
            boolean has = sh.getLocalMatrix(saved);
            if (!has) saved.reset();
            android.graphics.Matrix m = new android.graphics.Matrix(saved);
            // 竖直方向的渐变（淡入淡出）若按位置套到注音上，注音会上浅下深。
            // 把整段注音的高度压到正文中线附近的一条细线上取色：注音整体是正文中间那一处的颜色；
            // 横向的卡拉OK渐变不受竖直缩放影响。
            float textMid = y - size * 0.35f, rubyMid = baseline - size * RUBY_SCALE * 0.35f;
            m.postTranslate(0, -textMid);
            m.postScale(1f, 100f);
            m.postTranslate(0, rubyMid);
            sh.setLocalMatrix(m);
        }

        // 先算每段注音的位置和宽度：每段始终在自己的汉字正上方居中，相邻挤在一起时只压窄并留小空隙
        int n = 0;
        float[] cx = new float[rubies.size()], w = new float[rubies.size()], sx = new float[rubies.size()];
        String[] txt = new String[rubies.size()];
        float gap = size * RUBY_SCALE * 0.15f;
        for (Furigana.Ruby r : rubies) {
            if (r.start < off || r.start >= end) continue;
            int bEnd = Math.min(r.end, line.length());
            float bx = left + p.measureText(s, 0, r.start - off);
            float bw = p.measureText(line, r.start, bEnd);
            float rw = rp.measureText(r.reading);
            float avail = bw + size * 0.25f;
            float scale = rw > avail ? Math.max(0.6f, avail / rw) : 1f;
            cx[n] = bx + bw / 2f;
            sx[n] = scale;
            w[n] = rw * scale;
            txt[n] = r.reading;
            n++;
        }
        // 相邻两段挤在一起时只横向压窄、不挪位置：每段注音始终在自己的汉字正上方居中
        for (int i = 1; i < n; i++) {
            float space = cx[i] - cx[i - 1] - gap; // 两段中心之间可用的宽度（扣掉空隙）
            float need = w[i - 1] / 2f + w[i] / 2f;
            if (need <= space || space <= 0) continue;
            float k = space / need;
            for (int j : new int[]{i - 1, i}) {
                w[j] *= k;
                sx[j] *= k;
            }
        }
        List<Deferred> defer = deferred.get();
        android.graphics.Matrix rel = null;
        float[] ys = null;
        if (defer != null) {
            // 记成单行控件内容坐标里的位置（画布进入 draw 时已含滚动偏移），滚动时可直接沿用
            rel = c.getMatrix();
            if (c == entryCanvas.get()) rel.postConcat(entryInverse.get());
            else {
                // 硬件加速：里面的歌词 View 用自己的画布（以它自己的左上角为原点），换算到外层内容坐标
                android.view.View outer = entryView.get();
                if (outer instanceof android.view.ViewGroup && ((android.view.ViewGroup) outer).getChildCount() > 0) {
                    android.view.View inner = ((android.view.ViewGroup) outer).getChildAt(0);
                    rel.postTranslate(inner.getLeft(), inner.getTop());
                }
            }
            ys = new float[]{0, y - size * 0.88f, 0, y, 0, baseline};
            rel.mapPoints(ys);
        }
        for (int i = 0; i < n; i++) {
            rp.setTextScaleX(sx[i]);
            if (deferred.get() != null) {
                if (rel != null) {
                    android.graphics.Matrix sm = null;
                    if (sh != null) {
                        sm = new android.graphics.Matrix();
                        if (!sh.getLocalMatrix(sm)) sm.reset();
                    }
                    android.graphics.Rect cb = c.getClipBounds();
                    // 裁剪框若就是控件左右边缘（不是卡拉OK的进度裁剪），就不限制左右，免得行首注音伸出左边时被切
                    android.view.View ov = entryView.get();
                    int vw = ov != null ? ov.getWidth() : Integer.MAX_VALUE;
                    float cl = cb.left <= 0 ? -100000f : cb.left, cr = cb.right >= vw ? 100000f : cb.right;
                    defer.add(new Deferred(rel, cl, cr, ys[1], ys[3], ys[3] - ys[5], txt[i], cx[i], baseline, new Paint(rp), sh, sm));
                }
            } else c.drawText(txt[i], cx[i], baseline, rp);
        }
        if (sh != null) sh.setLocalMatrix(saved);
    }

    private static <K, V> Map<K, V> lru(int max) {
        return new LinkedHashMap<K, V>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> e) {
                return size() > max;
            }
        };
    }
}
