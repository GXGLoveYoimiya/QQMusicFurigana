package com.gxgloveyoimiya.reqqmusic;

import android.app.Application;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 用户的决定：本地文件路径 → 在线歌曲 ID（0 = 用户点过“还原”，不要匹配）。
 * 存在 QQ音乐 自己的 files 目录，自动匹配不会覆盖这些歌。
 */
final class Pins {
    private Pins() {}

    private static Map<String, Long> map;

    private static File file() throws Exception {
        Application app = (Application) Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication").invoke(null);
        return new File(app.getFilesDir(), "reqqmusic_match_pins.tsv");
    }

    private static synchronized Map<String, Long> load() {
        if (map != null) return map;
        map = new HashMap<>();
        try {
            File f = file();
            if (f.exists()) try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    int tab = line.lastIndexOf('\t');
                    if (tab > 0) map.put(line.substring(0, tab), Long.parseLong(line.substring(tab + 1)));
                }
            }
        } catch (Throwable t) { Match.log("pins load", t); }
        return map;
    }

    static synchronized Long get(String path) {
        return path == null ? null : load().get(path);
    }

    static synchronized void remove(String path) {
        if (path == null || load().remove(path) == null) return;
        save();
    }

    static synchronized void put(String path, long songId) {
        try { AutoMatch.Pending.remove(path); } catch (Throwable ignored) {}
        if (path == null) return;
        load().put(path, songId);
        save();
    }

    /** 先写临时文件再替换，写到一半被杀也不会丢 */
    private static void save() {
        try {
            File f = file(), tmp = new File(f.getPath() + ".tmp");
            try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
                for (Map.Entry<String, Long> e : map.entrySet()) w.write(e.getKey() + "\t" + e.getValue() + "\n");
            }
            if (!tmp.renameTo(f)) throw new IllegalStateException("rename failed");
        } catch (Throwable t) { Match.log("pins save", t); }
    }
}
