package com.gxgloveyoimiya.reqqmusic;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * 用户自己配置的 AI 接口（OpenAI 兼容的 /chat/completions）判断本地歌曲该匹配哪一条搜索结果。
 * 只在规则判断不了时调用；AI 也没把握时交给用户。
 * chat() 不依赖 Xposed，设置页的“测试接口”也用它。
 */
final class AiJudge {
    private AiJudge() {}

    static volatile boolean on;
    static volatile String url = "", key = "", model = "";

    /** 网络出错（连不上、超时）后暂停调用到这个时间：连不上时每首都要等满超时，几百首会拖几个小时 */
    private static volatile long pausedUntil;
    static final long PAUSE_MS = 10 * 60_000L;

    /** 开关开着、地址和模型都填了，而且没在暂停中 */
    static boolean ready() {
        return on && url != null && !url.trim().isEmpty() && model != null && !model.trim().isEmpty()
                && System.currentTimeMillis() >= pausedUntil;
    }

    /** 自动匹配时网络出错：暂停一段时间，这期间的歌按规则判断，判断不了的交给用户 */
    static void pauseAfterNetworkError() { pausedUntil = System.currentTimeMillis() + PAUSE_MS; }

    /** 给 AI 的判断规则 */
    static final String SYSTEM_PROMPT = String.join("\n",
            "你是音乐库管理助手，负责把用户手机里的本地音乐文件匹配到 QQ音乐 的正式曲目。",
            "用户会给出本地文件的信息（文件名、标签里的歌名/歌手/专辑、文件时长）和一组 QQ音乐 搜索结果（编号、歌名、歌手、专辑、时长、与本地的时长差）。",
            "你要从搜索结果里选出与本地文件【同一个录音】的那一条；没有就不选。",
            "",
            "判断规则（按重要程度）：",
            "1. 必须是同一首歌的同一个录音。时长差 3 秒以内是正常的；3～6 秒要有其他强证据（歌名、歌手、专辑都对得上）才能选；超过 6 秒基本是不同版本，不要选。",
            "2. 歌手：优先原唱、官方发行。本地写的是罗马字、英文名、别名或团体成员时，判断是否同一人/同一组合（例：Kenshi Yonezu = 米津玄師，YOASOBI 的歌可能署 Ayase / ikura）。歌手明显不是同一人时，多半是翻唱，不要选。",
            "3. 排除以下版本，除非本地文件名或标签明确写着同样的版本：翻唱 / cover / 翻自、搬运、DJ 版 / remix / 混音、伴奏 / inst / off vocal / karaoke / 纯音乐、live / 现场 / 演唱会、TV size / 短版 / 片段 / 铃声、加速 / 降调 / 升调 / 变速、钢琴版 / 吉他版 / 八音盒 等改编、男声版 / 女声版、抖音 / 快手版。",
            "4. 语言版本：同一首歌常有中文、日文、韩文、英文等多语言版本，只能选和本地同语言的版本。依据本地歌名的文字（谚文=韩语，假名=日语）、文件名或标签里的“韩语版 / Korean ver.”之类标注。本地歌名只有英文或罗马字、无法判断语言时，看歌手和专辑。",
            "5. 同一个录音收录在单曲、专辑、合辑里，都算正确；优先原始的单曲或专辑，其次才是合辑、精选集、“热歌榜”之类的歌单式专辑。",
            "6. 歌名允许写法差异：繁简体、全半角、大小写、括号里的说明（主题曲、插曲、feat.）、翻译名与原名（例：本地中文译名、在线日文原名）。",
            "7. 拿不准就不选。选错比不选更糟：不选时用户会自己确认。",
            "",
            "只输出一个 JSON 对象，不要输出其他文字：",
            "{\"choice\": 选中的编号（整数，没有合适的填 0）, \"sure\": 是否有把握（true/false）, \"reason\": \"一句话理由\"}");

    static final class Answer { int choice; boolean sure; String reason = ""; }

    /** 本地信息 + 候选 → AI 的选择；接口出错抛异常 */
    static Answer judge(String fileName, String title, String singer, String album, long durMs, List<MatchUi.Hit> hits) throws Exception {
        StringBuilder u = new StringBuilder();
        u.append("本地文件：\n");
        u.append("- 文件名：").append(fileName).append('\n');
        u.append("- 歌名：").append(empty(title)).append('\n');
        u.append("- 歌手：").append(empty(singer)).append('\n');
        u.append("- 专辑：").append(empty(album)).append('\n');
        u.append("- 时长：").append(durMs > 0 ? mmss(durMs) : "未知").append("\n\n");
        u.append("QQ音乐 搜索结果：\n");
        for (int i = 0; i < hits.size(); i++) {
            MatchUi.Hit h = hits.get(i);
            u.append(i + 1).append(". ").append(h.name).append(" | 歌手：").append(h.singers)
                    .append(" | 专辑：").append(empty(h.album)).append(" | 时长：").append(h.seconds > 0 ? mmss(h.seconds * 1000L) : "未知");
            if (durMs > 0 && h.seconds > 0) {
                long d = Math.round((h.seconds * 1000L - durMs) / 1000.0);
                u.append(" | 时长差：").append(d > 0 ? "+" : "").append(d).append(" 秒");
            }
            u.append('\n');
        }
        String text = chat(url, key, model, SYSTEM_PROMPT, u.toString());
        int a = text.indexOf('{'), b = text.lastIndexOf('}');
        if (a < 0 || b <= a) throw new IllegalStateException("AI 没有返回 JSON：" + text);
        JSONObject o = new JSONObject(text.substring(a, b + 1));
        Answer ans = new Answer();
        ans.choice = o.optInt("choice", 0);
        ans.sure = o.optBoolean("sure", false);
        ans.reason = o.optString("reason", "");
        if (ans.choice < 0 || ans.choice > hits.size()) ans.choice = 0;
        return ans;
    }

    /** 调一次 OpenAI 兼容接口，返回回复文字 */
    static String chat(String base, String apiKey, String mdl, String system, String user) throws Exception {
        if (base == null || base.trim().isEmpty()) throw new IllegalArgumentException("API 地址为空");
        String endpoint = base.trim().replaceAll("/+$", "");
        if (!endpoint.endsWith("/chat/completions")) endpoint += "/chat/completions";
        JSONObject body = new JSONObject();
        body.put("model", mdl == null ? "" : mdl.trim());
        body.put("temperature", 0);
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "system").put("content", system));
        msgs.put(new JSONObject().put("role", "user").put("content", user));
        body.put("messages", msgs);
        String[] out = post(endpoint, apiKey, body);
        // 有的模型（推理模型等）不接受 temperature：去掉再试一次
        if (out[0].equals("400") && out[1].toLowerCase(Locale.ROOT).contains("temperature")) {
            body.remove("temperature");
            out = post(endpoint, apiKey, body);
        }
        int code = Integer.parseInt(out[0]);
        String resp = out[1];
        if (code >= 400) throw new IllegalStateException("HTTP " + code + "：" + shorten(resp));
        JSONObject r = new JSONObject(resp);
        JSONArray ch = r.optJSONArray("choices");
        if (ch == null || ch.length() == 0) throw new IllegalStateException("返回内容没有 choices：" + shorten(resp));
        return ch.getJSONObject(0).getJSONObject("message").optString("content", "");
    }

    /** POST JSON，返回 {状态码, 回复文字} */
    private static String[] post(String endpoint, String apiKey, JSONObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(60_000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        if (apiKey != null && !apiKey.trim().isEmpty()) c.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
        try (OutputStream os = c.getOutputStream()) { os.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        String resp = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
        c.disconnect();
        return new String[]{String.valueOf(code), resp};
    }

    /** 已知服务商：名字、OpenAI 兼容地址、推荐模型（排在列表最前，可能随时间过时，所以只作推荐） */
    static final String[][] PROVIDERS = {
            {"DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"},
            {"Kimi", "https://api.moonshot.cn/v1", "moonshot-v1-8k"},
            {"通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"},
            {"硅基流动", "https://api.siliconflow.cn/v1", ""},
            {"OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"},
            {"OpenRouter", "https://openrouter.ai/api/v1", ""},
            {"Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", ""},
            {"Claude", "https://api.anthropic.com/v1", ""},
            {"智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"},
            {"Groq", "https://api.groq.com/openai/v1", ""},
            {"xAI", "https://api.x.ai/v1", ""},
    };

    static final class Detected { String name, url, recommend; java.util.List<String> models; }

    /**
     * 只凭 API Key 认出服务商：先看 Key 的前缀，分不出的（sk- 开头的好几家都是）就拿 Key 同时去这几家
     * 请求模型列表，哪家接受就是哪家。都不认返回 null。
     */
    static Detected detect(String apiKey) throws Exception {
        String k = apiKey == null ? "" : apiKey.trim();
        if (k.isEmpty()) return null;
        java.util.List<String[]> cands = new java.util.ArrayList<>();
        if (k.startsWith("AIza") || k.startsWith("AQ.")) cands.add(provider("Google Gemini"));
        else if (k.startsWith("sk-or-")) cands.add(provider("OpenRouter"));
        else if (k.startsWith("sk-ant-")) cands.add(provider("Claude"));
        else if (k.startsWith("gsk_")) cands.add(provider("Groq"));
        else if (k.startsWith("xai-")) cands.add(provider("xAI"));
        else if (k.matches("[0-9a-fA-F]{32}\\.[A-Za-z0-9]+")) cands.add(provider("智谱 GLM"));
        else for (String[] p : PROVIDERS) cands.add(p);
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(Math.min(cands.size(), 8));
        try {
            java.util.List<java.util.concurrent.Future<java.util.List<String>>> fs = new java.util.ArrayList<>();
            for (String[] p : cands) fs.add(ex.submit(() -> verify(p, k)));
            for (int i = 0; i < cands.size(); i++) {
                try {
                    java.util.List<String> models = fs.get(i).get(40, java.util.concurrent.TimeUnit.SECONDS);
                    Detected d = new Detected();
                    d.name = cands.get(i)[0]; d.url = cands.get(i)[1]; d.recommend = cands.get(i)[2];
                    d.models = models;
                    return d;
                } catch (Throwable ignored) {}
            }
            return null;
        } finally { ex.shutdownNow(); }
    }

    /**
     * 确认这个 Key 真是这家的：请求必须带对 Key 才会成功。
     * OpenRouter 的模型列表是公开的（随便什么 Key 都返回成功，之前因此把别家的 Key 认成了它），改用需要 Key 的 /key 接口；
     * 其他家如果不带 Key 也能拿到列表，同样说明不了什么，不算。
     */
    private static java.util.List<String> verify(String[] p, String k) throws Exception {
        if (p[0].equals("OpenRouter")) {
            HttpURLConnection c = (HttpURLConnection) new URL(p[1] + "/key").openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            c.setRequestProperty("Authorization", "Bearer " + k);
            int code = c.getResponseCode();
            c.disconnect();
            if (code != 200) throw new IllegalStateException("HTTP " + code);
        } else {
            boolean open;
            try { listModels(p[1], null); open = true; } catch (Throwable t) { open = false; }
            if (open) throw new IllegalStateException("models list is public, cannot verify key");
        }
        return listModels(p[1], k);
    }

    private static String[] provider(String name) {
        for (String[] p : PROVIDERS) if (p[0].equals(name)) return p;
        throw new IllegalArgumentException(name);
    }

    /** 接口提供的模型列表（GET /models），只留对话模型，按名字排序 */
    static java.util.List<String> listModels(String base, String apiKey) throws Exception {
        if (base == null || base.trim().isEmpty()) throw new IllegalArgumentException("API 地址为空");
        String endpoint = base.trim().replaceAll("/+$", "").replaceAll("/chat/completions$", "") + "/models";
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        if (apiKey != null && !apiKey.trim().isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
            c.setRequestProperty("x-api-key", apiKey.trim());
            c.setRequestProperty("anthropic-version", "2023-06-01");
        }
        int code = c.getResponseCode();
        String resp = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
        c.disconnect();
        if (code >= 400) throw new IllegalStateException("HTTP " + code + "：" + shorten(resp));
        JSONObject r = new JSONObject(resp);
        JSONArray data = r.optJSONArray("data");
        if (data == null) data = r.optJSONArray("models");
        if (data == null) throw new IllegalStateException("返回内容不是模型列表");
        java.util.List<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject m = data.optJSONObject(i);
            String id = m == null ? data.optString(i) : m.optString("id", m.optString("name"));
            if (id == null || id.isEmpty()) continue;
            if (id.startsWith("models/")) id = id.substring(7);
            String l = id.toLowerCase(Locale.ROOT);
            if (l.contains("embed") || l.contains("tts") || l.contains("whisper") || l.contains("audio") || l.contains("image")
                    || l.contains("dall") || l.contains("rerank") || l.contains("moderation") || l.contains("speech")
                    || l.contains("vision") || l.contains("ocr") || l.contains("video")) continue;
            if (!out.contains(id)) out.add(id);
        }
        java.util.Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        try (InputStream i = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }

    private static String shorten(String s) { return s == null ? "" : s.length() > 300 ? s.substring(0, 300) + "…" : s; }

    private static String empty(String s) { return s == null || s.trim().isEmpty() ? "（无）" : s.trim(); }

    private static String mmss(long ms) {
        long s = Math.max(0, Math.round(ms / 1000.0));
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
