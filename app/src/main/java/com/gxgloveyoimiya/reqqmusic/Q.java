package com.gxgloveyoimiya.reqqmusic;

import android.util.Log;

import de.robv.android.xposed.XposedHelpers;

/**
 * QQ音乐 各版本之间改了名的混淆名。QQ音乐 一更新，类里插进新方法，后面的混淆名就整体顺延，
 * 同一个名字在新版里会变成别的方法（比如 SongInfo.r3 旧版是歌名、21.0.6.8 是一个数字），所以不能只看名字在不在。
 * 启动时按特征判断是哪一版，选对应的一套名字。没改名的类和方法直接写在各处，不放这里。
 *
 * 判断依据：SongInfo.r3() 旧版返回 String（歌名），21.0.6.8 起返回 long。
 */
final class Q {
    private Q() {}

    /** 识别出的版本：20.9.8.8 或 21.0.6.8（只用于日志） */
    static String version = "20.9.8.8";

    // SongInfo
    static String NAME = "r3", SINGER = "g4", IS_LOCAL = "v6", IS_MATCHED = "l6", SET_DURATION = "X7", SET_MATCH_STATE = "P8";
    // BasicSongPro（SongInfo.b()）的两个 int setter：音质（字段 d0，列 quality）、码率（字段 Z，列 file_bitrate）。
    // 21.0.6.8 里 B4 是付费类型（A0），不要弄混
    static String PRO_SET_H = "A4", PRO_SET_D = "o3";
    // SongInfo 的歌曲类型（0 本地、2 在线）；db.adapter.d 的“删除本地歌曲”（日志 [deleteLocalFolderSong]）。
    // 21.0.6.8 里 d.f1 是另一个写库方法，不要弄混
    static String TYPE = "a5", DEL_LOCAL_SONG = "f1";
    // 迷你播放条封面缓存（MinibarImageLoaderHelper）
    static String MINIBAR_CACHE = "com.tencent.qqmusic.ui.minibar.e2";
    // 播放页进度条（SeekBarViewDelegate，副歌标记所在）
    static String SEEKBAR_DELEGATE = "com.tencent.qqmusic.business.playernew.view.playersong.gg0";

    static void init(ClassLoader cl) {
        try {
            Class<?> song = XposedHelpers.findClass(Songs.SONG, cl);
            if (song.getMethod("r3").getReturnType() != String.class) {
                version = "21.0.6.8";
                NAME = "s3"; SINGER = "h4"; IS_LOCAL = "w6"; IS_MATCHED = "m6"; SET_DURATION = "Y7"; SET_MATCH_STATE = "R8";
                PRO_SET_H = "C4"; PRO_SET_D = "p3";
                TYPE = "b5"; DEL_LOCAL_SONG = "i1";
                MINIBAR_CACHE = "com.tencent.qqmusic.ui.minibar.g2";
                SEEKBAR_DELEGATE = "com.tencent.qqmusic.business.playernew.view.playersong.sj0";
            }
            // 选中的名字至少要都存在、类型对得上，否则说明又是没适配过的新版本，记一笔方便排查
            check(song, NAME, String.class);
            check(song, SINGER, String.class);
            check(song, IS_LOCAL, boolean.class);
            check(song, IS_MATCHED, boolean.class);
            check(song, TYPE, int.class);
            Log.i(Hook.TAG, "QQ音乐 内部名按 " + version + " 适配");
        } catch (Throwable t) {
            Log.w(Hook.TAG, "识别 QQ音乐 版本失败: " + t);
        }
    }

    private static void check(Class<?> c, String m, Class<?> ret) throws NoSuchMethodException {
        Class<?> r = c.getMethod(m).getReturnType();
        if (r != ret) Log.w(Hook.TAG, "QQ音乐 版本未适配：" + c.getSimpleName() + "." + m + " 返回 " + r.getName());
    }
}
