package com.gxgloveyoimiya.reqqmusic;

import android.util.Log;

import de.robv.android.xposed.XposedHelpers;

/**
 * QQ音乐 更新时容易改名的混淆名，集中放在这里（按 QQ音乐 21.0.7.8）。QQ音乐 一更新，类里插进新方法，
 * 后面的混淆名就整体顺延，同一个名字在新版里会变成别的方法，所以不能只看名字在不在。
 * 适配新版时：用新旧两版 dex 对比模块用到的类，把改了名的改在这里。没改过名的类和方法直接写在各处。
 */
final class Q {
    private Q() {}

    // SongInfo
    static final String NAME = "s3", SINGER = "h4", IS_LOCAL = "w6", IS_MATCHED = "m6", SET_DURATION = "Y7", SET_MATCH_STATE = "R8";
    // BasicSongPro（SongInfo.b()）的两个 int setter：音质（字段 d0，列 quality）、码率（字段 Z，列 file_bitrate）。
    // B4 是付费类型（A0），不要弄混
    static final String PRO_SET_H = "C4", PRO_SET_D = "p3";
    // SongInfo 的歌曲类型（0 本地、2 在线）
    static final String TYPE = "b5";
    // db.adapter.d 的“删除本地歌曲”（日志 [deleteLocalFolderSong]，参数 SongInfo）
    static final String DEL_LOCAL_SONG = "q1";
    // 迷你播放条封面缓存（MinibarImageLoaderHelper）
    static final String MINIBAR_CACHE = "com.tencent.qqmusic.ui.minibar.g2";
    // 播放页进度条（SeekBarViewDelegate，副歌标记所在）：按副歌时间摆标记的方法、主题变化时重新上色的方法
    static final String SEEKBAR_DELEGATE = "com.tencent.qqmusic.business.playernew.view.playersong.xj0";
    static final String SEEKBAR_PLACE_MARK = "c4", SEEKBAR_UPDATE_COLOR = "i4";
    // 事件：播放器事件 PlayEvent（int, Context, Intent）、它的分发器（静态 a(Object)）、歌曲信息变更事件（构造参数 SongInfo）
    static final String PLAY_EVENT = "com.tencent.qqmusic.business.message.y";
    static final String PLAY_EVENT_BUS = "com.tencent.qqmusic.business.message.z";
    static final String SONG_CHANGED_EVENT = "com.tencent.qqmusic.business.message.r0";
    // 主进程拿播放器接口（common.ipc.b0 的静态方法，返回 common.ipc.d）
    static final String PLAYER_GET = "u";
    // 播放进程的 MediaSessionUpdateController（找不到时 LyricTitle 会在同一个包里按特征找）
    static final String MEDIA_SESSION_CONTROLLER = "com.tencent.qqmusicplayerprocess.servicenew.mediasession.s";

    /** 启动时核对几个关键名字的返回类型，对不上说明 QQ音乐 又更新了，记一笔方便排查 */
    static void init(ClassLoader cl) {
        try {
            Class<?> song = XposedHelpers.findClass(Songs.SONG, cl);
            check(song, NAME, String.class);
            check(song, SINGER, String.class);
            check(song, IS_LOCAL, boolean.class);
            check(song, IS_MATCHED, boolean.class);
            check(song, TYPE, int.class);
        } catch (Throwable t) {
            Log.w(Hook.TAG, "QQ音乐 版本未适配: " + t);
        }
    }

    private static void check(Class<?> c, String m, Class<?> ret) throws NoSuchMethodException {
        Class<?> r = c.getMethod(m).getReturnType();
        if (r != ret) Log.w(Hook.TAG, "QQ音乐 版本未适配：" + c.getSimpleName() + "." + m + " 返回 " + r.getName());
    }
}
