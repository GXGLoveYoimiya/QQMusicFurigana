package com.gxgloveyoimiya.reqqmusic;

import android.graphics.Color;
import android.util.Log;
import android.widget.ImageView;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 播放页进度条上的“副歌”标记（QQ音乐 20.9.8.8：playersong.gg0 的 ImageView A。
 * 图是白色的竖线 player_progress_demo_line 或圆点 seekbar_hilight_circle，在 h4() 里用 setColorFilter
 * 染色，部分主题还 setAlpha(0.5)；在 b4() 里按副歌开始时间摆位置）。
 * - 自动：改成进度条已播放部分的颜色、不透明；
 * - 自定义：用用户选的颜色。
 * 两种都不换图，形状和原来一样。
 */
final class ChorusMark {
    private ChorusMark() {}

    static final String DELEGATE = "com.tencent.qqmusic.business.playernew.view.playersong.gg0";

    private static boolean custom;
    private static int customColor;

    static void init(ClassLoader cl, boolean customOn, int color) {
        custom = customOn;
        customColor = color | 0xFF000000;
        Class<?> c = XposedHelpers.findClassIfExists(DELEGATE, cl);
        if (c == null) { Log.w(Hook.TAG, "找不到副歌标记所在的类"); return; }
        XC_MethodHook h = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try { apply(p.thisObject); } catch (Throwable t) { Log.w(Hook.TAG, "副歌标记上色失败: " + t); }
            }
        };
        int n = 0;
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
            // h4()：主题/颜色变化时重新上色；b4(SongInfo)：换歌后重新摆放（顺便确认颜色没被别处改掉）
            if ((m.getName().equals("h4") && m.getParameterTypes().length == 0)
                    || (m.getName().equals("b4") && m.getParameterTypes().length == 1)) {
                XposedBridge.hookMethod(m, h);
                n++;
            }
        }
        Log.i(Hook.TAG, "副歌标记：挂钩 " + n + " 个方法，" + (custom ? "自定义颜色 #" + Integer.toHexString(customColor) : "自动对比"));
    }

    private static void apply(Object delegate) {
        Object a = XposedHelpers.getObjectField(delegate, "A");
        if (!(a instanceof ImageView)) return;
        ImageView iv = (ImageView) a;
        // 形状用 QQ音乐 自己设的图（不同主题下是竖线或圆点），只改颜色和透明度
        if (custom) {
            iv.setColorFilter(customColor);
        } else {
            // 部分特殊皮肤用自带的彩色图、不染色：保持原样
            if (iv.getColorFilter() == null) return;
            // 有些主题下 QQ音乐 把标记设成半透明，又用了很淡的颜色，就和背景混在一起了。
            // 改成和进度条已播放部分同一个颜色、不透明：这个颜色是按主题设计成在背景上看得清的
            iv.setColorFilter(themeColor(delegate));
        }
        iv.setAlpha(1f);
        try {
            Object bar = XposedHelpers.getObjectField(delegate, "q");
            if (bar instanceof android.widget.ProgressBar) {
                android.widget.ProgressBar pb = (android.widget.ProgressBar) bar;
                // 切歌重新配色时 QQ音乐 会把原图换回来：当场换成短条，不等下一帧，
                // 否则原图会显示一帧，和短条差 1～2 像素，看起来上下跳一下。还没排版时才等下一帧
                if (iv.getHeight() > 0 && pb.getHeight() > 0) align(iv, pb, 0);
                else iv.post(() -> align(iv, pb, 0));
            }
        } catch (Throwable t) { Log.w(Hook.TAG, "副歌标记对齐失败: " + t); }
    }

    /**
     * QQ音乐 的副歌竖线是一张 9×90 的图（中间 18 行是两头圆的短条），按 1.25 倍、再按 0.91 倍缩放后
     * 约 10.3×20.5 像素，落在半像素上：上面凸出 1 像素、下面 2 像素，两头圆角也被模糊得不一样。
     * 原来颜色淡看不出来，颜色加深后就很明显。这里画同样形状（两头圆的短条）、同样颜色，
     * 但宽高取整数像素，并按进度条那条轨道的实际像素位置上下各凸出一样多。
     * 只处理这张竖线图；别的主题用的圆点或皮肤自带的图不动。
     */
    /** View.setTag 的键（要像资源 ID：高字节 ≥ 2），存改之前的缩放方式 */
    private static final int SCALE_TAG = 0x7E5A0002;

    private static void align(ImageView iv, android.widget.ProgressBar bar, int pass) {
        android.graphics.drawable.Drawable d = iv.getDrawable();
        if (d instanceof Pill) return;
        int dw = d == null ? 0 : d.getIntrinsicWidth(), dh = d == null ? 0 : d.getIntrinsicHeight();
        if (!(d instanceof android.graphics.drawable.BitmapDrawable) || dw <= 0 || dh < dw * 5) {
            // 不是那张细长竖线（换了主题）：把之前改过的缩放方式还原
            Object old = iv.getTag(SCALE_TAG);
            if (old instanceof ImageView.ScaleType) { iv.setScaleType((ImageView.ScaleType) old); iv.setTag(SCALE_TAG, null); }
            return;
        }
        if (iv.getHeight() <= 0 || bar.getHeight() <= 0) return;
        if (iv.getTag(SCALE_TAG) == null) iv.setTag(SCALE_TAG, iv.getScaleType());
        float dp = iv.getResources().getDisplayMetrics().density;
        // 轨道粗细：QQ音乐 存在进度条的 int 字段里（20.9.8.8 是 p，约 5dp）；取不到就按 5dp
        int trackH = 0;
        try { trackH = XposedHelpers.getIntField(bar, "p"); } catch (Throwable ignored) {}
        if (trackH <= 0 || trackH > bar.getHeight()) trackH = Math.round(5 * dp);
        int[] a = new int[2], b = new int[2];
        iv.getLocationOnScreen(a);
        bar.getLocationOnScreen(b);
        int trackTop = b[1] + bar.getPaddingTop() + (bar.getHeight() - bar.getPaddingTop() - bar.getPaddingBottom() - trackH) / 2;
        int ext = Math.max(1, Math.round(0.5f * dp));             // 上下各凸出约 0.5dp（原来约 1.25 像素）
        int w = Math.max(2, Math.round(dw * (float) iv.getHeight() / dh)); // 宽度和原来缩放后一样（取整）
        int top = trackTop - ext - (a[1] - Math.round(iv.getTranslationY()));
        Pill pill = new Pill(iv.getWidth(), iv.getHeight(), (iv.getWidth() - w) / 2, top, w, trackH + 2 * ext);
        iv.setImageDrawable(pill);
        iv.setScaleType(ImageView.ScaleType.MATRIX);
        iv.setImageMatrix(new android.graphics.Matrix());
        iv.setTranslationY(0);
        if (pass == 0 && Hook.DEBUG) Log.i(Hook.TAG, "副歌标记：轨道 y=" + trackTop + " 高 " + trackH + "，标记 " + w + "x" + (trackH + 2 * ext));
    }

    /** 两头圆的短条，画在整数像素位置上（颜色由 ImageView 的 colorFilter 决定，这里画白色） */
    static final class Pill extends android.graphics.drawable.Drawable {
        private final int vw, vh;
        private final android.graphics.RectF r;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        Pill(int vw, int vh, int x, int y, int w, int h) {
            this.vw = vw; this.vh = vh;
            r = new android.graphics.RectF(x, y, x + w, y + h);
            paint.setColor(Color.WHITE);
        }
        @Override public void draw(android.graphics.Canvas c) { c.drawRoundRect(r, r.width() / 2, r.width() / 2, paint); }
        @Override public int getIntrinsicWidth() { return vw; }
        @Override public int getIntrinsicHeight() { return vh; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** 进度条当前的“已播放”颜色（QQMusicSeekBar.h，没设过为 -1） */
    private static int themeColor(Object delegate) {
        try {
            Object bar = XposedHelpers.getObjectField(delegate, "q");
            int h = XposedHelpers.getIntField(bar, "h");
            if (h != -1 && h != 0) return h | 0xFF000000;
        } catch (Throwable ignored) {}
        return Color.WHITE;
    }
}
