package com.gxgloveyoimiya.reqqmusic;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedHelpers;

/**
 * 启动 QQ音乐时检查模块更新（默认开启，可在设置里关掉）：查 GitHub 上最新的 Release，比当前版本新就在 QQ音乐 界面上弹窗，可直接打开下载页。
 * 只请求 GitHub 的公开接口，不发送任何其他信息。
 */
final class UpdateCheck {
    private UpdateCheck() {}

    private static final String TAG = Hook.TAG;
    private static final String API = "https://api.github.com/repos/GXGLoveYoimiya/ReQQMusic/releases/latest";
    private static volatile boolean started;
    /** 查到、还没让用户看到的新版本 {版本号, 下载页}；用户点过按钮后清空。 */
    private static volatile String[] pending;
    /** 当前在前台的 QQ音乐 页面。 */
    private static WeakReference<Activity> resumed = new WeakReference<>(null);
    private static AlertDialog showing;
    private static Activity showingOn;

    static Activity current() { return resumed.get(); }
    private static final Handler main = new Handler(Looper.getMainLooper());

    static void start(Application app) {
        if (started) return;
        started = true;
        boolean on;
        try {
            XSharedPreferences sp = new XSharedPreferences(BuildConfig.APPLICATION_ID, SettingsActivity.PREFS);
            on = sp.getBoolean(SettingsActivity.KEY_CHECK_UPDATE, true);
        } catch (Throwable e) {
            on = true;
        }
        if (!on) return;
        // 记下前台页面，弹窗要挂在页面上（启动页很快会关掉，所以每次切到新页面都再看一眼要不要弹）
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    resumed = new WeakReference<>((Activity) p.thisObject);
                    if (pending != null) main.postDelayed(UpdateCheck::tryShow, 1500);
                }
            });
            XposedHelpers.findAndHookMethod(Activity.class, "onPause", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (resumed.get() == p.thisObject) resumed = new WeakReference<>(null);
                    // 弹窗所在的页面要关掉了：先收起弹窗（直接销毁页面不会回调“已关闭”，会一直以为还在弹），到下个页面再弹
                    Activity act = (Activity) p.thisObject;
                    if (showing != null && showingOn == act && act.isFinishing()) showing.dismiss();
                }
            });
        } catch (Throwable e) {
            Log.w(TAG, "挂钩页面切换失败: " + e);
        }
        Thread t = new Thread(() -> {
            try {
                check();
            } catch (Throwable e) {
                Log.w(TAG, "检查更新失败: " + e);
            }
        }, "ReQQMusic-update");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static void check() throws Exception {
        String[] r = fetchLatest();
        if (compare(r[0], BuildConfig.VERSION_NAME) <= 0) {
            Log.i(TAG, "已是最新版本 " + BuildConfig.VERSION_NAME);
            return;
        }
        Log.i(TAG, "有新版本 " + r[0]);
        pending = r;
        main.postDelayed(UpdateCheck::tryShow, 1500);
    }

    static final String RELEASES = "https://github.com/GXGLoveYoimiya/ReQQMusic/releases/latest";

    /** 查 GitHub 上最新 Release：返回 {版本号（不带 v）, 下载页地址}。设置页的“立即检查”也用它。 */
    static String[] fetchLatest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "ReQQMusic-UpdateCheck");
        String body;
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            body = out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
        org.json.JSONObject j = new org.json.JSONObject(body);
        String latest = j.optString("tag_name", "").replaceFirst("^[vV]", "");
        if (latest.isEmpty()) throw new java.io.IOException("Release 没有版本号");
        return new String[]{latest, j.optString("html_url", RELEASES), j.optString("body", "")};
    }

    /**
     * 从 Release 说明里取当前语言那一段，去掉 Markdown 记号。说明按“**简体中文** / **日本語** / **English**”分段写；
     * 没有对应语言就用英文，没有分段就整段显示。
     */
    static String notes(String body, java.util.Locale loc) {
        if (body == null || body.trim().isEmpty()) return "";
        String want = "zh".equals(loc.getLanguage()) ? "zh" : "ja".equals(loc.getLanguage()) ? "ja" : "en";
        java.util.Map<String, StringBuilder> parts = new java.util.HashMap<>();
        StringBuilder cur = null;
        for (String line : body.replace("\r", "").split("\n")) {
            String t = line.trim();
            if (t.startsWith("**") && t.endsWith("**") && t.length() > 4) {
                String h = t.substring(2, t.length() - 2);
                String k = h.contains("中文") ? "zh" : h.contains("日本語") ? "ja" : h.contains("English") ? "en" : null;
                if (k != null) {
                    cur = new StringBuilder();
                    parts.put(k, cur);
                    continue;
                }
            }
            if (cur != null) cur.append(line).append('\n');
        }
        CharSequence pick = parts.get(want);
        if (pick == null) pick = parts.get("en");
        if (pick == null) pick = body;
        return pick.toString().replaceAll("(?m)^\\s*[-*]\\s+", "• ").replace("**", "").replace("`", "").trim();
    }

    /** 按点分的数字比较版本号（1.10 > 1.9）。 */
    static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return 0;
    }

    private static int num(String s) {
        int n = 0;
        for (int i = 0; i < s.length() && Character.isDigit(s.charAt(i)); i++) n = n * 10 + (s.charAt(i) - '0');
        return n;
    }

    /** 弹窗文字取自模块自己的词条（跟随系统语言）；模块资源从模块 APK 读，不依赖 QQ音乐 能否看到模块的包。 */
    static Resources moduleResources(android.content.Context a) throws Exception {
        String path = Furigana.modulePath;
        PackageInfo pi = a.getPackageManager().getPackageArchiveInfo(path, 0);
        ApplicationInfo ai = pi.applicationInfo;
        ai.sourceDir = ai.publicSourceDir = path;
        Resources r = a.getPackageManager().getResourcesForApplication(ai);
        r.updateConfiguration(a.getResources().getConfiguration(), a.getResources().getDisplayMetrics());
        return r;
    }

    private static String withNotes(String head, String notes) {
        return notes.isEmpty() ? head : head + "\n\n" + notes;
    }

    /** 在主线程调用：有待提示的新版本、前台有页面、还没在弹，就弹出来。 */
    private static void tryShow() {
        String[] r = pending;
        Activity a = resumed.get();
        if (r == null || a == null || a.isFinishing() || a.isDestroyed() || showing != null) return;
        try {
            Resources res = moduleResources(a);
            boolean night = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            final boolean[] acted = {false};
            AlertDialog d = new AlertDialog.Builder(a, night ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                    .setTitle(res.getString(R.string.update_title, r[0]))
                    .setMessage(withNotes(res.getString(R.string.update_text, BuildConfig.VERSION_NAME),
                            notes(r.length > 2 ? r[2] : "", a.getResources().getConfiguration().getLocales().get(0))))
                    .setPositiveButton(res.getString(R.string.update_download), (x, w) -> {
                        acted[0] = true;
                        try {
                            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(r[1])).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Throwable e) {
                            Log.w(TAG, "打开下载页失败: " + e);
                        }
                    })
                    .setNegativeButton(res.getString(R.string.update_later), (x, w) -> acted[0] = true)
                    .create();
            d.setCanceledOnTouchOutside(false);
            d.setOnDismissListener(x -> {
                showing = null;
                showingOn = null;
                // 用户点了按钮或按返回键才算看过；页面被关掉顺带关掉的，换到下个页面再弹
                if (acted[0] || !a.isFinishing()) pending = null;
            });
            d.setOnCancelListener(x -> acted[0] = true);
            showing = d;
            showingOn = a;
            d.show();
        } catch (Throwable e) {
            showing = null;
            showingOn = null;
            Log.w(TAG, "弹出更新提示失败: " + e);
        }
    }
}
