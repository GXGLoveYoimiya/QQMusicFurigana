package com.gxgloveyoimiya.reqqmusic;

import android.media.MediaMetadataRetriever;
import android.text.TextUtils;
import android.util.Log;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 本地歌曲标签读取修正（QQ音乐 20.9.8.8 / 21.0.6.8）。
 * 扫描本地歌曲时 QQ音乐 用 common.id3.d.h(Format, 读取器, 路径) 读歌名/歌手/专辑，它自带的解析器有几处问题：
 * - MP3 的 ID3v2 只要缺一项（比如没有专辑）就整个丢掉，退回只读 ID3v1；
 * - ID3v2.4 的帧长度按普通整数读（应为 synchsafe），遇到封面等大帧后面的帧全部错位；
 * - 不认识的编码（日文 Shift_JIS、韩文 EUC-KR）一律按 GBK 解码，变成乱码；
 * - 专辑艺术家（TPE2）会覆盖歌手；
 * - 没有标签时，只有几个特定下载目录才从文件名取信息，否则歌名就是整个文件名（带音轨号）。
 * 这里在它读完后用系统的 MediaMetadataRetriever 再读一遍（支持 ID3v2.2~2.4、FLAC、M4A、OGG，会自动识别编码），
 * QQ音乐 读到的是空的、“未知歌手/未知专辑”、乱码或只是文件名时，换成系统读到的值。
 */
final class TagFix {
    private TagFix() {}

    private static final String UNKNOWN_SINGER = "未知歌手", UNKNOWN_ALBUM = "未知专辑";

    static void init(ClassLoader cl) {
        Class<?> c = XposedHelpers.findClassIfExists("com.tencent.qqmusic.common.id3.d", cl);
        if (c == null) { Log.w(Hook.TAG, "标签修正：找不到 common.id3.d"); return; }
        int n = 0;
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
            Class<?>[] t = m.getParameterTypes();
            if (m.getName().equals("h") && t.length == 3 && t[2] == String.class
                    && m.getReturnType().getName().endsWith(".ID3")) {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        try { fix(p.getResult(), (String) p.args[2]); }
                        catch (Throwable e) { Log.w(Hook.TAG, "标签修正失败: " + e); }
                    }
                });
                n++;
            }
        }
        Log.i(Hook.TAG, "标签修正：挂钩 " + n + " 个方法");
    }

    /** ID3 对象：f()=歌名 e()=歌手 d()=专辑；m/l/k 是对应的设置方法 */
    private static void fix(Object id3, String path) {
        if (id3 == null || TextUtils.isEmpty(path)) return;
        String title = (String) XposedHelpers.callMethod(id3, "f");
        String singer = (String) XposedHelpers.callMethod(id3, "e");
        String album = (String) XposedHelpers.callMethod(id3, "d");
        String base = baseName(path);

        String[] sys = readSystem(path);
        String nt = title, ns = singer, na = album;
        if (sys != null && path.toLowerCase(java.util.Locale.ROOT).endsWith(".mp3")) {
            // MP3 用的是 QQ音乐 自己那个有问题的 ID3 解析器（上面几条都出在这里）：系统读得到的一律以系统为准。
            // 日文被当 GBK 解码出来的多半是合法汉字，靠内容判断不出乱码，所以不做判断
            if (sys[0] != null) nt = sys[0];
            if (sys[1] != null) ns = sys[1];
            if (sys[2] != null) na = sys[2];
        } else if (sys != null) {
            if (bad(title) || title.equals(base) || (garbled(title) && !garbled(sys[0]))) nt = pick(sys[0], title);
            if (bad(singer) || UNKNOWN_SINGER.equals(singer) || (garbled(singer) && !garbled(sys[1]))) ns = pick(sys[1], singer);
            if (bad(album) || UNKNOWN_ALBUM.equals(album) || (garbled(album) && !garbled(sys[2]))) na = pick(sys[2], album);
            // QQ音乐 让专辑艺术家覆盖了歌手：系统读到的歌手（TPE1）不一样时以它为准
            if (sys[1] != null && sys[3] != null && singer.equals(sys[3]) && !sys[1].equals(sys[3])) ns = sys[1];
        }
        // 仍然没有歌名（没有任何标签）：用去掉音轨号的文件名，比带“01.”的整个文件名更容易匹配
        if (bad(nt) || nt.equals(base)) {
            String s = stripTrackNo(base);
            if (!s.isEmpty()) nt = s;
        }
        if (!eq(nt, title)) XposedHelpers.callMethod(id3, "m", nt);
        if (!eq(ns, singer)) XposedHelpers.callMethod(id3, "l", ns);
        if (!eq(na, album)) XposedHelpers.callMethod(id3, "k", na);
        if (!eq(nt, title) || !eq(ns, singer) || !eq(na, album))
            Log.i(Hook.TAG, "标签修正 " + base + "：[" + title + " / " + singer + " / " + album + "] → [" + nt + " / " + ns + " / " + na + "]");
    }

    /** 系统读到的 {歌名, 歌手, 专辑, 专辑艺术家}，读不到返回 null */
    static String[] readSystem(String path) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(path);
            return new String[]{
                    clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)),
                    clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)),
                    clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)),
                    clean(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))};
        } catch (Throwable e) {
            return null;
        } finally {
            try { r.release(); } catch (Throwable ignored) {}
        }
    }

    private static String clean(String s) {
        if (s == null) return null;
        s = s.replace("\u0000", "").trim();
        return s.isEmpty() || s.equalsIgnoreCase("unknown") || s.equals("<unknown>") ? null : s;
    }

    private static String pick(String sys, String old) { return sys != null ? sys : old; }

    private static boolean bad(String s) { return s == null || s.trim().isEmpty(); }

    private static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }

    /** 确定是乱码的情况：含替换字符 U+FFFD、控制字符或私用区字符 */
    static boolean garbled(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '�' || (c < 0x20 && c != '\t') || (c >= 0xE000 && c <= 0xF8FF)) return true;
        }
        return false;
    }

    private static String baseName(String path) {
        int s = path.lastIndexOf('/') + 1, d = path.lastIndexOf('.');
        return d > s ? path.substring(s, d) : path.substring(s);
    }

    /** “01. 歌名”“01 - 歌名”“01_歌名”→“歌名” */
    static String stripTrackNo(String s) {
        return s.replaceFirst("^\\s*\\d{1,3}\\s*[.．_\\-、)）]\\s*", "").replaceFirst("^\\s*\\d{1,3}\\s+(?=[^\\x00-\\x7F])", "").trim();
    }
}
