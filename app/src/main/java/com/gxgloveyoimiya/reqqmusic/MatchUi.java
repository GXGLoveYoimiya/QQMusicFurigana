package com.gxgloveyoimiya.reqqmusic;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import de.robv.android.xposed.XposedHelpers;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 自选匹配面板（测试版，文字先写死中文；合并进正式模块时改为词条） */
final class MatchUi {
    private MatchUi() {}

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final ExecutorService COVER_IO = Executors.newFixedThreadPool(4);
    private static final LruCache<String, Bitmap> COVERS = new LruCache<>(60);
    private static final int GREEN = 0xFF1ECF73;
    /** 列表里标“时长一致”的误差：在线时长按整秒给，2 秒内算同一个版本 */
    private static final long SAME_MS = 2_000;

    static final class Hit {
        long id; String name, singers, album, albumMid, albumPmid, singerMid; int seconds;
    }

    /** 配色 */
    private static final class Pal {
        final int bg, card, text, sub, hint, field, divider, selected;
        Pal(boolean night) {
            bg = night ? 0xFF1C1C1E : 0xFFFFFFFF;
            card = night ? 0xFF2C2C2E : 0xFFF5F6F8;
            text = night ? 0xFFF2F2F2 : 0xFF1A1A1A;
            sub = night ? 0xFF9A9A9E : 0xFF808080;
            hint = night ? 0xFF6E6E73 : 0xFFAAAAAA;
            field = night ? 0xFF2C2C2E : 0xFFF2F3F5;
            divider = night ? 0x22FFFFFF : 0x14000000;
            selected = night ? 0x331ECF73 : 0x1F1ECF73;
        }
    }

    private static boolean night(Activity a) {
        return (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int dp(Activity a, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()));
    }

    private static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    private static TextView text(Activity a, float sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setIncludeFontPadding(false);
        return t;
    }

    private static void toast(Activity a, String s) {
        MAIN.post(() -> Toast.makeText(a.getApplicationContext(), s, Toast.LENGTH_SHORT).show());
    }

    private static String mmss(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static String fileName(String path) {
        if (path == null) return "";
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : path;
    }

    /** 面板状态 */
    private static final class Sheet {
        Activity a; Object song; Runnable dismissMenu; Pal p; Dialog dlg;
        EditText field; LinearLayout list; ProgressBar spinner; TextView status, action;
        Hit chosen; View chosenRow; int searchSeq;
    }

    /** 界面文字取自模块自己的词条（跟随 QQ音乐 当前语言） */
    private static android.content.res.Resources res;

    static void ensureRes(Activity a) throws Exception {
        if (res == null) res = UpdateCheck.moduleResources(a);
    }

    static String t(int id, Object... args) {
        return args.length == 0 ? res.getString(id) : res.getString(id, args);
    }

    /** 底部面板外壳（与匹配面板相同的圆角、遮罩和动画） */
    private static Dialog sheet(Activity a, View root) {
        Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout wrap = new FrameLayout(a);
        wrap.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        dlg.setContentView(wrap);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
            w.setDimAmount(0.45f);
        }
        dlg.setCanceledOnTouchOutside(true);
        return dlg;
    }

    private static LinearLayout sheetRoot(Activity a, Pal p) {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(p.bg);
        float r = dp(a, 20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        root.setBackground(bg);
        root.setPadding(dp(a, 20), dp(a, 22), dp(a, 20), dp(a, 16));
        return root;
    }

    /** 卡片里的小按钮：filled = 绿底白字，否则为浅底 */
    private static TextView pill(Activity a, Pal p, String label, boolean filled, int textColor) {
        TextView b = text(a, 14, filled ? Color.WHITE : textColor, filled);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setPadding(dp(a, 12), 0, dp(a, 12), 0);
        int ripple = filled ? 0x33FFFFFF : p.divider;
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), round(filled ? GREEN : p.field, dp(a, 17)), null));
        return b;
    }

    /**
     * 待确认的歌曲：每首一张卡片，写明原因和当前匹配，下面三个按钮——
     * 选择结果（打开匹配面板）/ 保留当前（已匹配时才有，记为用户确认）/ 不匹配（已匹配的还原，以后也不再自动匹配）。
     */
    static void showPending(Activity a) {
        if (a == null || a.isFinishing()) return;
        try { ensureRes(a); } catch (Throwable t) { Match.log("res", t); return; }
        List<java.util.Map.Entry<String, Integer>> items = AutoMatch.Pending.list();
        if (items.isEmpty()) return;
        Pal p = new Pal(night(a));
        LinearLayout root = sheetRoot(a, p);

        TextView title = text(a, 19, p.text, true);
        title.setText(t(R.string.match_pending_title));
        root.addView(title);
        TextView hint = text(a, 13, p.sub, false);
        hint.setText(t(R.string.match_pending_hint));
        hint.setLineSpacing(dp(a, 3), 1f);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.topMargin = dp(a, 8);
        root.addView(hint, hl);

        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = dp(a, 12);
        root.addView(scroll, sl);

        Dialog dlg = sheet(a, root);
        // 卡片多时限制高度（超出部分滚动）；处理掉几张后高度跟着缩
        int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.6f);
        list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int want = b - t > maxH ? maxH : ViewGroup.LayoutParams.WRAP_CONTENT;
            if (sl.height != want) { sl.height = want; scroll.post(() -> scroll.setLayoutParams(sl)); }
        });

        for (java.util.Map.Entry<String, Integer> e : items) {
            String path = e.getKey();
            Object song = AutoMatch.findSong(path);
            boolean matched = song != null && Songs.isMatched(song);

            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(round(p.card, dp(a, 14)));
            card.setPadding(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));

            TextView name = text(a, 15, p.text, true);
            name.setText(fileName(path));
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setLineSpacing(dp(a, 2), 1f);
            card.addView(name);

            StringBuilder detail = new StringBuilder(t(AutoMatch.reasonText(e.getValue())));
            String note = AutoMatch.Pending.note(path);
            if (note != null && !note.isEmpty()) detail.append("\nAI：").append(note);
            if (song == null) detail.append('\n').append(t(R.string.match_pending_missing));
            else detail.append('\n').append(matched ? t(R.string.match_current, Songs.name(song) + " / " + Songs.singer(song)) : t(R.string.match_none));
            TextView info = text(a, 13, p.sub, false);
            info.setText(detail);
            info.setLineSpacing(dp(a, 3), 1f);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            il.topMargin = dp(a, 6);
            card.addView(info, il);

            LinearLayout buttons = new LinearLayout(a);
            buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bl.topMargin = dp(a, 12);
            card.addView(buttons, bl);

            Runnable done = () -> {
                list.removeView(card);
                if (list.getChildCount() == 0) { dlg.dismiss(); toast(a, t(R.string.match_pending_done)); }
            };
            TextView skip = pill(a, p, t(R.string.match_pending_skip), false, p.sub);
            skip.setOnClickListener(v -> {
                if (matched) restore(a, song);
                Pins.put(path, 0L);
                done.run();
            });
            addPill(a, buttons, skip);
            if (matched) {
                TextView keep = pill(a, p, t(R.string.match_pending_keep), false, GREEN);
                keep.setOnClickListener(v -> {
                    try { Pins.put(path, (Long) XposedHelpers.callMethod(song, "j2")); } // j2：匹配到的在线歌曲 ID
                    catch (Throwable t) { Match.log("pending keep", t); return; }
                    done.run();
                });
                addPill(a, buttons, keep);
            }
            if (song != null) {
                TextView choose = pill(a, p, t(R.string.match_pending_choose), true, 0);
                choose.setOnClickListener(v -> { dlg.dismiss(); show(a, song, () -> {}); });
                addPill(a, buttons, choose);
            }

            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (list.getChildCount() > 0) cl.topMargin = dp(a, 10);
            list.addView(card, cl);
        }
        dlg.show();
    }

    private static void addPill(Activity a, LinearLayout row, TextView b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(a, 34));
        if (row.getChildCount() > 0) lp.leftMargin = dp(a, 8);
        row.addView(b, lp);
    }

    /**
     * 用 QQ音乐 自己的“还原”（songidtag.b.d）把已匹配的本地歌曲恢复成未匹配。
     * 这里拿到的是曲库里那份对象，本地歌曲列表显示的是另一份，还原后要让 QQ音乐 重新载入列表（localsong.g.k()）才会刷新。
     */
    private static void restore(Activity a, Object song) {
        android.content.Context ctx = a.getApplicationContext();
        IO.execute(() -> {
            try {
                Match.cl.loadClass("com.tencent.qqmusic.common.id3.songidtag.b")
                        .getMethod("d", Match.cl.loadClass(Songs.SONG), android.content.Context.class)
                        .invoke(null, song, ctx);
                Object lib = Match.cl.loadClass("com.tencent.qqmusic.business.userdata.localsong.g").getMethod("s").invoke(null);
                XposedHelpers.callMethod(lib, "k");
            } catch (Throwable t) { Match.log("pending restore", t); }
        });
    }

    static void show(Activity a, Object song, Runnable dismissMenu) {
        try { res = UpdateCheck.moduleResources(a); } catch (Throwable e) { Match.log("module resources", e); return; }
        if (a == null || a.isFinishing()) return;
        Sheet s = new Sheet();
        s.a = a; s.song = song; s.dismissMenu = dismissMenu; s.p = new Pal(night(a));
        Pal p = s.p;

        LinearLayout root = sheetRoot(a, p);

        // 标题行
        LinearLayout titleRow = new LinearLayout(a);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(a, 19, p.text, true);
        title.setText(t(R.string.match_title));
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView all = text(a, 14, GREEN, false);
        all.setText(t(R.string.match_all));
        all.setPadding(dp(a, 10), dp(a, 6), 0, dp(a, 6));
        all.setOnClickListener(v -> {
            try {
                if (AutoMatch.on) AutoMatch.runAll(true); else Songs.matchAll(true);
                toast(a, t(R.string.match_all_started));
            } catch (Throwable t) { Match.log("matchAll ui", t); toast(a, t(R.string.match_failed, String.valueOf(t))); }
        });
        titleRow.addView(all);
        root.addView(titleRow);
        if (AutoMatch.on && (Songs.isMatched(song) || Pins.get(Songs.path(song)) != null)) {
            TextView rm = text(a, 14, GREEN, false);
            rm.setText(t(R.string.match_rematch));
            rm.setPadding(0, dp(a, 6), 0, dp(a, 2));
            rm.setOnClickListener(v -> {
                if (AutoMatch.rematch(song)) toast(a, t(R.string.match_rematch_started));
                if (s.dlg != null) s.dlg.dismiss();
                s.dismissMenu.run();
            });
            root.addView(rm);
        }
        int pend = AutoMatch.on ? AutoMatch.Pending.count() : 0;
        if (pend > 0) {
            TextView pl = text(a, 14, GREEN, false);
            pl.setText(t(R.string.match_pending, pend));
            pl.setPadding(0, dp(a, 6), 0, dp(a, 2));
            pl.setOnClickListener(v -> {
                if (s.dlg != null) s.dlg.dismiss();
                // 后面的歌曲菜单显示的是旧信息，处理完待确认后会对不上，一起关掉
                s.dismissMenu.run();
                AutoMatch.showPending(a);
            });
            root.addView(pl);
        }

        // 本地文件信息
        TextView info = text(a, 13, p.sub, false);
        String state = Songs.isMatched(song) ? t(R.string.match_current, Songs.name(song)) : t(R.string.match_none);
        info.setText(fileName(Songs.path(song)) + " · " + mmss(Songs.fileDuration(song)) + "\n" + state);
        info.setLineSpacing(dp(a, 4), 1f);
        info.setMaxLines(3);
        info.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        il.topMargin = dp(a, 8);
        root.addView(info, il);

        // 搜索框
        LinearLayout search = new LinearLayout(a);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setBackground(round(p.field, dp(a, 22)));
        search.setPadding(dp(a, 16), 0, dp(a, 4), 0);
        EditText et = new EditText(a);
        et.setBackground(null);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        et.setTextColor(p.text);
        et.setHintTextColor(p.hint);
        et.setHint(t(R.string.match_hint));
        et.setPadding(0, 0, 0, 0);
        // 已匹配的歌 name/singer 是在线歌的（可能是错的），默认关键词用文件自己的标签或文件名
        String[] tags = Songs.fileTags(Songs.path(song));
        String q = Songs.cleanTitle(tags[0]);
        String singer = Songs.cleanSinger(tags[1]);
        if (!TextUtils.isEmpty(singer) && !singer.contains("未知")) q += " " + singer.split("[/、,，&]")[0].trim();
        et.setText(q);
        LinearLayout.LayoutParams etl = new LinearLayout.LayoutParams(0, dp(a, 44), 1);
        etl.rightMargin = dp(a, 8);
        search.addView(et, etl);
        TextView go = text(a, 14, Color.WHITE, true);
        go.setText(t(R.string.match_search));
        go.setGravity(Gravity.CENTER);
        go.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(GREEN, dp(a, 18)), null));
        search.addView(go, new LinearLayout.LayoutParams(dp(a, 64), dp(a, 36)));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = dp(a, 14);
        root.addView(search, sl);
        s.field = et;

        // 状态行
        LinearLayout stateRow = new LinearLayout(a);
        stateRow.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar spin = new ProgressBar(a);
        spin.setIndeterminateTintList(ColorStateList.valueOf(GREEN));
        stateRow.addView(spin, new LinearLayout.LayoutParams(dp(a, 16), dp(a, 16)));
        TextView status = text(a, 12, p.sub, false);
        LinearLayout.LayoutParams stl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stl.leftMargin = dp(a, 8);
        stateRow.addView(status, stl);
        stateRow.setPadding(dp(a, 8), 0, dp(a, 8), 0);
        LinearLayout.LayoutParams srl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 34));
        srl.topMargin = dp(a, 4);
        root.addView(stateRow, srl);
        s.spinner = spin; s.status = status;

        // 结果列表
        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        int listH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.45f);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, listH));
        s.list = list;

        // 底部按钮
        TextView action = text(a, 16, Color.WHITE, true);
        action.setGravity(Gravity.CENTER);
        action.setText(t(R.string.match_pick));
        action.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(GREEN, dp(a, 24)), null));
        action.setAlpha(0.4f);
        action.setEnabled(false);
        action.setSingleLine(true);
        action.setEllipsize(TextUtils.TruncateAt.END);
        action.setPadding(dp(a, 16), 0, dp(a, 16), 0);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 48));
        al.topMargin = dp(a, 12);
        root.addView(action, al);
        s.action = action;
        action.setOnClickListener(v -> { if (s.chosen != null) apply(s); });

        Dialog dlg = sheet(a, root);
        Window w = dlg.getWindow();
        if (w != null) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        s.dlg = dlg;

        Runnable doSearch = () -> {
            InputMethodManager imm = (InputMethodManager) a.getSystemService(Activity.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(et.getWindowToken(), 0);
            et.clearFocus();
            search(s, et.getText().toString().trim());
        };
        go.setOnClickListener(v -> doSearch.run());
        et.setOnEditorActionListener((v, id, ev) -> { doSearch.run(); return true; });

        dlg.show();
        search(s, q.trim());
    }

    private static void setBusy(Sheet s, boolean busy, String msg) {
        s.spinner.setVisibility(busy ? View.VISIBLE : View.GONE);
        s.status.setText(msg);
    }

    private static void search(Sheet s, String query) {
        if (query.isEmpty()) return;
        int seq = ++s.searchSeq;
        s.chosen = null; s.chosenRow = null;
        s.action.setText(t(R.string.match_pick));
        s.action.setEnabled(false);
        s.action.setAlpha(0.4f);
        s.list.removeAllViews();
        setBusy(s, true, t(R.string.match_searching));
        IO.execute(() -> {
            try {
                List<Hit> hits = parseHits(Songs.searchInApp(query));
                MAIN.post(() -> { if (seq == s.searchSeq && s.dlg.isShowing()) showHits(s, hits); });
            } catch (Throwable t) {
                Match.log("search", t);
                MAIN.post(() -> { if (seq == s.searchSeq) setBusy(s, false, t(R.string.match_search_failed, String.valueOf(t.getMessage()))); });
            }
        });
    }

    private static String norm(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    /** 3 = 歌名相同，2 = 一方包含另一方，1 = 文字种类（谚文 / 假名）一致，0 = 都不是 */
    static int titleScore(String mine, String name) {
        String a = norm(mine), b = norm(name);
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 3;
        if (a.contains(b) || b.contains(a)) return 2;
        return Match.hasHangul(mine) == Match.hasHangul(name) && Match.hasKana(mine) == Match.hasKana(name) ? 1 : 0;
    }

    private static void showHits(Sheet s, List<Hit> hits) {
        Activity a = s.a; Pal p = s.p;
        long local = Songs.fileDuration(s.song);
        long current = Songs.isMatched(s.song) ? (Long) de.robv.android.xposed.XposedHelpers.callMethod(s.song, "j2") : -1;
        if (hits.isEmpty()) { setBusy(s, false, t(R.string.match_no_result)); return; }
        // 服务器按热度排，同一首歌的其他语言版本（韩文版文件排出日文版）常排在前面：
        // 先按歌名吻合程度，再按时长是否一致排（稳定排序，同分保持服务器顺序）
        String mine = Songs.cleanTitle(Songs.fileTags(Songs.path(s.song))[0]);
        hits = new java.util.ArrayList<>(hits);
        java.util.Collections.sort(hits, (x, y) -> {
            int c = Integer.compare(titleScore(mine, y.name), titleScore(mine, x.name));
            return c != 0 ? c : Boolean.compare(sameLength(y, local), sameLength(x, local));
        });
        int same = 0;
        for (Hit h : hits) if (sameLength(h, local)) same++;
        setBusy(s, false, (same > 0 ? t(R.string.match_results_same, hits.size(), same) : t(R.string.match_results, hits.size())));
        for (Hit h : hits) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(a, 8), dp(a, 10), dp(a, 8), dp(a, 10));
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(p.divider), round(Color.TRANSPARENT, dp(a, 12)), round(Color.WHITE, dp(a, 12))));

            ImageView cover = new ImageView(a);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackground(round(p.card, dp(a, 8)));
            cover.setClipToOutline(true);
            row.addView(cover, new LinearLayout.LayoutParams(dp(a, 52), dp(a, 52)));
            loadCover(cover, h);

            LinearLayout texts = new LinearLayout(a);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView n = text(a, 15, p.text, false);
            n.setText(h.name);
            n.setSingleLine(true);
            n.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(n);
            TextView sub = text(a, 12, p.sub, false);
            sub.setText(h.singers);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subl.topMargin = dp(a, 6);
            texts.addView(sub, subl);
            if (!h.album.isEmpty()) {
                TextView alb = text(a, 12, p.hint, false);
                alb.setText(h.album);
                alb.setSingleLine(true);
                alb.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams albl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                albl.topMargin = dp(a, 4);
                texts.addView(alb, albl);
            }
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            tl.leftMargin = dp(a, 12);
            tl.rightMargin = dp(a, 8);
            row.addView(texts, tl);

            LinearLayout right = new LinearLayout(a);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            TextView dur = text(a, 13, p.sub, false);
            dur.setText(mmss(h.seconds * 1000L));
            dur.setSingleLine(true);
            right.addView(dur, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            boolean match = sameLength(h, local);
            String tag = h.id == current ? t(R.string.match_tag_current) : match ? t(R.string.match_tag_same) : null;
            if (tag != null) {
                TextView chip = text(a, 10, GREEN, false);
                chip.setText(tag);
                GradientDrawable cb = round(Color.TRANSPARENT, dp(a, 4));
                cb.setStroke(dp(a, 1), GREEN);
                chip.setBackground(cb);
                chip.setPadding(dp(a, 4), dp(a, 2), dp(a, 4), dp(a, 2));
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cl.topMargin = dp(a, 6);
                right.addView(chip, cl);
            }
            row.addView(right, new LinearLayout.LayoutParams(dp(a, 64), ViewGroup.LayoutParams.WRAP_CONTENT));

            row.setOnClickListener(v -> {
                if (s.chosenRow != null) s.chosenRow.setBackground(new RippleDrawable(ColorStateList.valueOf(p.divider), round(Color.TRANSPARENT, dp(a, 12)), round(Color.WHITE, dp(a, 12))));
                row.setBackground(round(p.selected, dp(a, 12)));
                s.chosen = h; s.chosenRow = row;
                s.action.setText(t(R.string.match_apply, h.name));
                s.action.setEnabled(true);
                s.action.setAlpha(1f);
            });
            s.list.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private static boolean sameLength(Hit h, long localMs) {
        return localMs > 0 && h.seconds > 0 && Math.abs(h.seconds * 1000L - localMs) <= SAME_MS;
    }

    /**
     * 封面：依次试 专辑图（pmid → mid）→ 歌手图，第一张能解出来的就用。
     * 原来只用专辑 mid：单曲/没有专辑的歌 mid 为空，部分专辑只有带版本号的 pmid 才有图，这些都显示空白。
     */
    private static void loadCover(ImageView iv, Hit h) {
        List<String> urls = new ArrayList<>();
        for (String m : new String[]{h.albumPmid, h.albumMid})
            if (!TextUtils.isEmpty(m)) urls.add("https://y.gtimg.cn/music/photo_new/T002R150x150M000" + m + ".jpg");
        if (!TextUtils.isEmpty(h.singerMid)) urls.add("https://y.gtimg.cn/music/photo_new/T001R150x150M000" + h.singerMid + ".jpg");
        if (urls.isEmpty()) return;
        String key = urls.get(0);
        Bitmap cached = COVERS.get(key);
        if (cached != null) { iv.setImageBitmap(cached); return; }
        iv.setTag(key);
        COVER_IO.execute(() -> {
            for (String url : urls) {
                Bitmap b = fetch(url);
                if (b == null) continue;
                COVERS.put(key, b);
                MAIN.post(() -> { if (key.equals(iv.getTag())) iv.setImageBitmap(b); });
                return;
            }
            android.util.Log.i(Match.TAG, "no cover for " + h.name + " " + urls);
        });
    }

    private static Bitmap fetch(String url) {
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0");
                int code = c.getResponseCode();
                if (code == 404) return null; // 这个地址没有图，换下一个
                if (code != 200) continue;
                try (InputStream in = c.getInputStream()) {
                    Bitmap b = BitmapFactory.decodeStream(in);
                    // 没有图时服务器会回一张极小的占位图
                    if (b != null && b.getWidth() > 8) return b;
                    return null;
                }
            } catch (Throwable t) {
                // 超时等网络问题：再试一次
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return null;
    }

    private static void apply(Sheet s) {
        Hit h = s.chosen;
        Activity a = s.a;
        String path = Songs.path(s.song);
        s.action.setEnabled(false);
        s.action.setAlpha(0.4f);
        setBusy(s, true, t(R.string.match_writing));
        try {
            Songs.queryOnline(h.id, online -> IO.execute(() -> {
                if (online == null) {
                    MAIN.post(() -> { setBusy(s, false, t(R.string.match_info_failed)); s.action.setEnabled(true); s.action.setAlpha(1f); });
                    return;
                }
                try {
                    Pins.put(path, h.id);
                    Songs.apply(s.song, online);
                    toast(a, t(R.string.match_done, h.name));
                    MAIN.post(() -> { s.dlg.dismiss(); s.dismissMenu.run(); });
                } catch (Throwable t) {
                    Match.log("apply", t);
                    MAIN.post(() -> { setBusy(s, false, t(R.string.match_failed, String.valueOf(t))); s.action.setEnabled(true); s.action.setAlpha(1f); });
                }
            }));
        } catch (Throwable t) {
            Match.log("query", t);
            setBusy(s, false, t(R.string.match_failed, String.valueOf(t)));
            s.action.setEnabled(true);
            s.action.setAlpha(1f);
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("<[^>]+>", "").trim();
    }

    /** 解析 DoSearchForQQMusicMobile 的结果（body.item_song；兼容网页版 body.song.list） */
    static List<Hit> parseHits(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject body = root.optJSONObject("body");
        if (body == null) body = root;
        JSONArray list = body.optJSONArray("item_song");
        if (list == null && body.optJSONObject("song") != null) list = body.getJSONObject("song").optJSONArray("list");
        List<Hit> out = new ArrayList<>();
        if (list == null) {
            android.util.Log.i(Match.TAG, "search: no song list, keys=" + body.names());
            return out;
        }
        for (int i = 0; i < list.length(); i++) {
            JSONObject s = list.getJSONObject(i);
            long id = s.optLong("id", 0);
            if (id <= 0) continue;
            Hit h = new Hit();
            h.id = id;
            String name = clean(s.optString("name"));
            if (name.isEmpty()) name = clean(s.optString("title"));
            h.name = name;
            JSONArray sg = s.optJSONArray("singer");
            StringBuilder sb = new StringBuilder();
            if (sg != null) for (int j = 0; j < sg.length(); j++) {
                JSONObject o = sg.optJSONObject(j);
                if (o == null) continue;
                if (sb.length() > 0) sb.append(" / ");
                String n = clean(o.optString("name"));
                sb.append(n.isEmpty() ? clean(o.optString("title")) : n);
            }
            h.singers = sb.toString();
            JSONObject al = s.optJSONObject("album");
            String an = al == null ? "" : clean(al.optString("name"));
            h.album = an.isEmpty() && al != null ? clean(al.optString("title")) : an;
            h.albumMid = al == null ? "" : al.optString("mid");
            h.albumPmid = al == null ? "" : al.optString("pmid");
            h.singerMid = "";
            if (sg != null && sg.length() > 0 && sg.optJSONObject(0) != null) h.singerMid = sg.optJSONObject(0).optString("mid");
            h.seconds = s.optInt("interval");
            out.add(h);
        }
        return out;
    }
}
