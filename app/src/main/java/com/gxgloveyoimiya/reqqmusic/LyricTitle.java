package com.gxgloveyoimiya.reqqmusic;

import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 不连蓝牙也在系统播放控件（通知栏、锁屏）显示歌词。
 *
 * QQ音乐 只在“连着蓝牙”时把当前歌词行写进 MediaSession 元数据的 TITLE（它的蓝牙/车载歌词），
 * 歌手一栏写成“歌名-歌手”。这个判断在 MediaSessionUpdateController（Q.MEDIA_SESSION_CONTROLLER）
 * 里唯一的 private、无参、返回 boolean 的方法：return !m.x().i0() && BluetoothDeviceManager.E()。
 * 它只在更新元数据那一处被调用，让它恒返回 true 就行，不伪造任何系统蓝牙接口。
 *
 * 运行在播放进程（com.tencent.qqmusic:QQPlayerService）：媒体会话由播放进程更新。
 */
final class LyricTitle {
    private LyricTitle() {}

    private static final String PKG = "com.tencent.qqmusicplayerprocess.servicenew.mediasession.";

    static void init(ClassLoader cl) {
        Class<?> c = find(cl);
        if (c == null) { Log.w(Hook.TAG, "控件歌词：找不到 MediaSessionUpdateController"); return; }
        Method gate = gate(c);
        XposedBridge.hookMethod(gate, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) { p.setResult(Boolean.TRUE); }
        });
        Log.i(Hook.TAG, "控件歌词：已挂钩 " + c.getName() + "." + gate.getName());
    }

    /** 先试 Q 里的已知类名；QQ音乐 更新后混淆名变了，就在同一个包里按特征找 */
    private static Class<?> find(ClassLoader cl) {
        Class<?> c = load(cl, Q.MEDIA_SESSION_CONTROLLER);
        if (c != null && isController(c)) return c;
        String abc = "abcdefghijklmnopqrstuvwxyz";
        for (int i = 0; i < abc.length(); i++) {
            c = load(cl, PKG + abc.charAt(i));
            if (c != null && isController(c)) return c;
        }
        for (int i = 0; i < abc.length(); i++) {
            for (int j = 0; j < abc.length(); j++) {
                c = load(cl, PKG + abc.charAt(i) + abc.charAt(j));
                if (c != null && isController(c)) return c;
            }
        }
        return null;
    }

    /** 特征：有一个只收 MediaSessionCompat 的构造器，并且恰好有一个 private、无参、返回 boolean 的实例方法 */
    private static boolean isController(Class<?> c) {
        try {
            boolean ctor = false;
            for (Constructor<?> k : c.getDeclaredConstructors()) {
                Class<?>[] p = k.getParameterTypes();
                if (p.length == 1 && p[0].getName().endsWith(".MediaSessionCompat")) ctor = true;
            }
            return ctor && gate(c) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 那个判断方法；不唯一时返回 null（宁可不挂，也不挂错） */
    private static Method gate(Class<?> c) {
        Method found = null;
        for (Method m : c.getDeclaredMethods()) {
            int mod = m.getModifiers();
            if (Modifier.isPrivate(mod) && !Modifier.isStatic(mod)
                    && m.getReturnType() == boolean.class && m.getParameterTypes().length == 0) {
                if (found != null) return null;
                found = m;
            }
        }
        return found;
    }

    private static Class<?> load(ClassLoader cl, String name) {
        try { return Class.forName(name, false, cl); } catch (Throwable t) { return null; }
    }
}
