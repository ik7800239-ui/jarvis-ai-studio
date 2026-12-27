package com.auto2d.studio;

import android.content.Context;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Multi-Provider AI Client for J.A.R.V.I.S. & CineForge 3D.
 * Supports Google Gemini (with multi-key rotation), Pollinations.ai (free, zero key),
 * Groq, OpenRouter (:free), Cerebras, NVIDIA NIM, Mistral, HuggingFace, Together,
 * DeepSeek, OpenAI, Ollama local, and Custom OpenAI-compatible endpoints.
 */
public class AiProviderClient {

    public static class ProviderPreset {
        public final String id;
        public final String label;
        public final String defaultBaseUrl;
        public final String defaultModel;
        public final boolean requiresKey;

        public ProviderPreset(String id, String label, String defaultBaseUrl, String defaultModel, boolean requiresKey) {
            this.id = id;
            this.label = label;
            this.defaultBaseUrl = defaultBaseUrl;
            this.defaultModel = defaultModel;
            this.requiresKey = requiresKey;
        }
    }

    public static class ChatResult {
        public boolean ok;
        public String text = "";
        public String providerId = "";
        public String model = "";
        public String error = "";
    }

    public static final ProviderPreset[] PRESETS = {
        new ProviderPreset("gemini", "✨ Google Gemini (Free AI Studio + Backup Pool)", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash", true),
        new ProviderPreset("pollinations", "🌸 Pollinations AI (100% Free • Zero API Key)", "https://text.pollinations.ai", "openai", false),
        new ProviderPreset("groq", "⚡ Groq (Ultra-Fast Free Llama 3.3)", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", true),
        new ProviderPreset("openrouter", "🌐 OpenRouter (:free Models Tier)", "https://openrouter.ai/api/v1", "meta-llama/llama-3.3-70b-instruct:free", true),
        new ProviderPreset("cerebras", "🧠 Cerebras (High-Speed Free Inference)", "https://api.cerebras.ai/v1", "llama-3.3-70b", true),
        new ProviderPreset("nvidia", "🟢 NVIDIA NIM (Free Developer Credits)", "https://integrate.api.nvidia.com/v1", "meta/llama-3.3-70b-instruct", true),
        new ProviderPreset("mistral", "🌀 Mistral AI (Free La Plateforme)", "https://api.mistral.ai/v1", "mistral-small-latest", true),
        new ProviderPreset("huggingface", "🤗 HuggingFace Inference Router", "https://router.huggingface.co/v1", "Qwen/Qwen2.5-72B-Instruct", true),
        new ProviderPreset("together", "🤝 Together AI (Open Models)", "https://api.together.xyz/v1", "meta-llama/Llama-3.3-70B-Instruct-Turbo-Free", true),
        new ProviderPreset("deepseek", "🔮 DeepSeek (Coding & Reasoning)", "https://api.deepseek.com/v1", "deepseek-chat", true),
        new ProviderPreset("openai", "🤖 OpenAI (GPT-4o / GPT-4o-mini)", "https://api.openai.com/v1", "gpt-4o-mini", true),
        new ProviderPreset("ollama", "🖥️ Ollama (Local / Termux Offline)", "http://127.0.0.1:11434/v1", "llama3.2", false),
        new ProviderPreset("custom", "🔌 Custom OpenAI-Compatible API", "", "", false)
    };

    public static ProviderPreset findPreset(String id) {
        String clean = id == null ? "gemini" : id.trim().toLowerCase(Locale.US);
        for (ProviderPreset p : PRESETS) {
            if (p.id.equals(clean)) return p;
        }
        return PRESETS[0];
    }

    public static JSONObject buildPresetsJson() {
        JSONObject out = new JSONObject();
        try {
            JSONArray arr = new JSONArray();
            for (ProviderPreset p : PRESETS) {
                arr.put(new JSONObject()
                    .put("id", p.id)
                    .put("label", p.label)
                    .put("baseUrl", p.defaultBaseUrl)
                    .put("model", p.defaultModel)
                    .put("requiresKey", p.requiresKey));
            }
            out.put("presets", arr);
        } catch (Exception ignored) {}
        return out;
    }

    public static JSONObject getProviderConfig(StudioPrefs prefs, String providerId) {
        ProviderPreset preset = findPreset(providerId);
        JSONObject res = new JSONObject();
        try {
            JSONObject all = new JSONObject(prefs.getAiProvidersJson());
            JSONObject saved = all.optJSONObject(preset.id);
            String baseUrl = saved != null ? saved.optString("baseUrl", "") : "";
            String apiKey = saved != null ? saved.optString("apiKey", "") : "";
            String model = saved != null ? saved.optString("model", "") : "";

            if ("gemini".equals(preset.id)) {
                if (apiKey.isEmpty()) apiKey = prefs.getGeminiKey();
                if (model.isEmpty()) model = prefs.getGeminiModel();
            }
            res.put("id", preset.id);
            res.put("baseUrl", baseUrl.isEmpty() ? preset.defaultBaseUrl : baseUrl);
            res.put("apiKey", apiKey);
            res.put("model", model.isEmpty() ? preset.defaultModel : model);
        } catch (Exception ignored) {}
        return res;
    }

    public static void saveProviderConfig(StudioPrefs prefs, String providerId, String baseUrl, String apiKey, String model) {
        ProviderPreset preset = findPreset(providerId);
        try {
            JSONObject all = new JSONObject(prefs.getAiProvidersJson());
            JSONObject entry = new JSONObject()
                .put("baseUrl", baseUrl == null ? "" : baseUrl.trim())
                .put("apiKey", apiKey == null ? "" : apiKey.trim())
                .put("model", model == null ? "" : model.trim());
            all.put(preset.id, entry);
            prefs.setAiProvidersJson(all.toString());
            if ("gemini".equals(preset.id)) {
                if (apiKey != null && !apiKey.trim().isEmpty()) prefs.setGeminiKey(apiKey.trim());
                if (model != null && !model.trim().isEmpty()) prefs.setGeminiModel(model.trim());
            }
        } catch (Exception ignored) {}
    }

    public static boolean hasAnyRemoteProvider(StudioPrefs prefs) {
        if (prefs == null) return false;
        String active = prefs.getActiveAiProvider();
        if ("pollinations".equals(active) || prefs.isAiFallbackEnabled()) return true;
        if (!prefs.getGeminiKeyPool().isEmpty()) return true;
        try {
            JSONObject all = new JSONObject(prefs.getAiProvidersJson());
            for (ProviderPreset p : PRESETS) {
                JSONObject cfg = all.optJSONObject(p.id);
                if (cfg != null && (!cfg.optString("apiKey", "").trim().isEmpty()
                    || ("custom".equals(p.id) && !cfg.optString("baseUrl", "").trim().isEmpty()))) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static ChatResult generateChatReply(
        Context ctx,
        StudioPrefs prefs,
        String systemPrompt,
        List<JSONObject> geminiHistory,
        String userMsg,
        byte[] optionalJpeg
    ) {
        List<byte[]> imgs = (optionalJpeg != null && optionalJpeg.length > 0)
            ? Collections.singletonList(optionalJpeg)
            : Collections.emptyList();
        return generateChatReplyWithImages(ctx, prefs, systemPrompt, geminiHistory, userMsg, imgs);
    }

    public static ChatResult generateChatReplyWithImages(
        Context ctx,
        StudioPrefs prefs,
        String systemPrompt,
        List<JSONObject> geminiHistory,
        String userMsg,
        List<byte[]> optionalJpegs
    ) {
        List<String> order = buildAttemptOrder(prefs);
        StringBuilder errs = new StringBuilder();

        for (String pid : order) {
            if ("jarvis_core_local".equals(pid)) {
                ChatResult jc = tryJarvisCoreChat(prefs, userMsg);
                if (jc.ok) return jc;
                continue;
            }
            JSONObject cfg = getProviderConfig(prefs, pid);
            ProviderPreset preset = findPreset(pid);
            String baseUrl = cfg.optString("baseUrl", preset.defaultBaseUrl).trim();
            String model = cfg.optString("model", preset.defaultModel).trim();
            String key = cfg.optString("apiKey", "").trim();

            if ("gemini".equals(pid)) {
                List<String> pool = prefs.getReadyGeminiKeyPool();
                if (pool.isEmpty() && !key.isEmpty()) pool = Collections.singletonList(key);
                if (pool.isEmpty()) continue;
                ChatResult gr = invokeGeminiWithPool(prefs, pool, model, systemPrompt, geminiHistory, userMsg, optionalJpegs, 15000);
                if (gr.ok) return gr;
                if (errs.length() > 0) errs.append(" | ");
                errs.append("gemini: ").append(gr.error);
                continue;
            }

            if (preset.requiresKey && key.isEmpty()) continue;
            if (baseUrl.isEmpty()) continue;
            if ("ollama".equals(pid) && !pid.equals(prefs.getActiveAiProvider())) {
                // Only hit Ollama automatically if user selected Ollama or customized its URL explicitly
                continue;
            }

            ChatResult or = invokeOpenAiCompat(pid, baseUrl, key, model, systemPrompt, geminiHistory, userMsg, optionalJpegs, 16000);
            if (or.ok) return or;
            if (errs.length() > 0) errs.append(" | ");
            errs.append(pid).append(": ").append(or.error);
        }

        ChatResult fail = new ChatResult();
        fail.ok = false;
        fail.error = errs.length() > 0 ? errs.toString() : "No AI provider configured";
        return fail;
    }

    public static String generateTextSimple(StudioPrefs prefs, String prompt, int timeoutMs) {
        ChatResult cr = generateChatReply(null, prefs, "Follow formatting instructions strictly.", Collections.emptyList(), prompt, null);
        return cr.ok ? cr.text : null;
    }

    private static List<String> buildAttemptOrder(StudioPrefs prefs) {
        List<String> order = new ArrayList<>();
        String active = prefs.getActiveAiProvider();
        order.add(active);
        if (!prefs.isAiFallbackEnabled()) {
            return order;
        }
        String[] fallbacks = {
            "gemini", "groq", "openrouter", "cerebras", "nvidia",
            "mistral", "huggingface", "together", "deepseek", "openai", "custom",
            "jarvis_core_local", "pollinations"
        };
        for (String f : fallbacks) {
            if (!order.contains(f)) order.add(f);
        }
        return order;
    }

    private static ChatResult tryJarvisCoreChat(StudioPrefs prefs, String userMsg) {
        ChatResult out = new ChatResult();
        out.providerId = "jarvis_core";
        out.model = "core-router";
        try {
            HttpJson.Resp cr = HttpJson.postJson(
                prefs.getTermuxHttpUrl() + "/api/chat",
                null,
                new JSONObject().put("prompt", userMsg).toString(),
                22000
            );
            if (cr.ok && cr.body != null) {
                JSONObject cj = new JSONObject(cr.body);
                String ans = cj.optString("answer", "").trim();
                if (cj.optBoolean("success", false) && !ans.isEmpty()) {
                    out.ok = true;
                    out.text = ans;
                    return out;
                }
            }
            out.error = cr.error != null ? cr.error : "jarvis-core offline";
        } catch (Exception e) {
            out.error = e.getMessage();
        }
        return out;
    }

    private static ChatResult invokeGeminiWithPool(
        StudioPrefs prefs,
        List<String> keyPool,
        String model,
        String sys,
        List<JSONObject> geminiHistory,
        String userMsg,
        List<byte[]> optionalJpegs,
        int timeoutMs
    ) {
        ChatResult out = new ChatResult();
        out.providerId = "gemini";
        String requested = (model == null || model.trim().isEmpty()
            || "gemini-3.8-flash".equals(model.trim()) || "gemini-3.5-flash-lite".equals(model.trim()))
            ? "gemini-2.5-flash" : model.trim();
        out.model = requested;
        try {
            JSONObject body = new JSONObject();
            if (sys != null && !sys.isEmpty()) {
                body.put("systemInstruction", new JSONObject().put("parts", new JSONArray()
                    .put(new JSONObject().put("text", sys))));
            }
            JSONArray contents = new JSONArray();
            if (geminiHistory != null) {
                for (JSONObject h : geminiHistory) contents.put(h);
            }
            JSONArray userParts = new JSONArray().put(new JSONObject().put("text", userMsg));
            if (optionalJpegs != null) {
                int count = 0;
                for (byte[] jpg : optionalJpegs) {
                    if (jpg != null && jpg.length > 0 && count < 4) {
                        userParts.put(new JSONObject().put("inlineData", new JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", Base64.encodeToString(jpg, Base64.NO_WRAP))));
                        count++;
                    }
                }
            }
            contents.put(new JSONObject().put("role", "user").put("parts", userParts));
            body.put("contents", contents);

            // Order valid AI Studio keys (AIza...) ahead of OAuth tokens (AQ...) which aren't API keys
            List<String> orderedKeys = new ArrayList<>();
            for (String k : keyPool) {
                if (k != null && !k.trim().isEmpty() && !k.trim().startsWith("AQ.")) orderedKeys.add(k.trim());
            }
            for (String k : keyPool) {
                if (k != null && !k.trim().isEmpty() && k.trim().startsWith("AQ.")) orderedKeys.add(k.trim());
            }
            List<String> modelCandidates = new ArrayList<>();
            for (String cand : new String[]{requested, "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash"}) {
                if (cand != null && !cand.isEmpty() && !modelCandidates.contains(cand)) modelCandidates.add(cand);
            }

            String payload = body.toString();
            for (int ki = 0; ki < orderedKeys.size(); ki++) {
                String k = orderedKeys.get(ki);
                for (String curModel : modelCandidates) {
                    String url = "https://generativelanguage.googleapis.com/v1beta/models/" + curModel + ":generateContent?key=" + URLEncoder.encode(k, "UTF-8");
                    HttpJson.Resp r = HttpJson.postJson(url, null, payload, timeoutMs);
                    if (r.ok && r.body != null) {
                        out.model = curModel;
                        if (prefs != null && ki > 0) {
                            prefs.switchJarvisAccount(k);
                        }
                        JSONObject root = new JSONObject(r.body);
                        String txt = root.getJSONArray("candidates")
                            .getJSONObject(0)
                            .getJSONObject("content")
                            .getJSONArray("parts")
                            .getJSONObject(0)
                            .getString("text");
                        out.ok = true;
                        out.text = txt;
                        return out;
                    }
                    out.error = r.error != null ? r.error : ("HTTP " + r.code);
                    if (r.code == 400 && k.startsWith("AQ.")) {
                        break; // OAuth token invalid for ?key= AI Studio API; skip remaining models on this token
                    }
                    if (prefs != null && (r.code == 401 || r.code == 403 || r.code == 429)) {
                        prefs.markGeminiKeyCooldown(k, (r.code == 401 || r.code == 403) ? 180000L : 60000L);
                        break; // Try next key in pool
                    }
                    if (r.code != 404 && r.code != 0 && r.code < 500) {
                        return out;
                    }
                }
            }
        } catch (Exception e) {
            out.error = e.getMessage();
        }
        return out;
    }

    private static ChatResult invokeOpenAiCompat(
        String pid,
        String rawBaseUrl,
        String apiKey,
        String model,
        String sys,
        List<JSONObject> geminiHistory,
        String userMsg,
        List<byte[]> optionalJpegs,
        int timeoutMs
    ) {
        ChatResult out = new ChatResult();
        out.providerId = pid;
        out.model = model;
        try {
            String base = rawBaseUrl.replaceAll("/+$", "");
            String endpoint = ("pollinations".equals(pid) && !base.endsWith("/openai"))
                ? (base + "/openai")
                : (base + "/chat/completions");

            JSONArray msgs = new JSONArray();
            if (sys != null && !sys.isEmpty()) {
                msgs.put(new JSONObject().put("role", "system").put("content", sys));
            }
            if (geminiHistory != null) {
                for (JSONObject h : geminiHistory) {
                    String role = "model".equals(h.optString("role")) ? "assistant" : "user";
                    JSONArray parts = h.optJSONArray("parts");
                    String txt = (parts != null && parts.length() > 0) ? parts.optJSONObject(0).optString("text", "") : "";
                    if (!txt.isEmpty()) msgs.put(new JSONObject().put("role", role).put("content", txt));
                }
            }
            boolean hasImgs = optionalJpegs != null && !optionalJpegs.isEmpty() && !"pollinations".equals(pid);
            if (hasImgs) {
                JSONArray contentArr = new JSONArray();
                int count = 0;
                for (byte[] jpg : optionalJpegs) {
                    if (jpg != null && jpg.length > 0 && count < 4) {
                        String dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(jpg, Base64.NO_WRAP);
                        contentArr.put(new JSONObject().put("type", "image_url").put("image_url", new JSONObject().put("url", dataUrl)));
                        count++;
                    }
                }
                contentArr.put(new JSONObject().put("type", "text").put("text", userMsg));
                msgs.put(new JSONObject().put("role", "user").put("content", contentArr));
            } else {
                msgs.put(new JSONObject().put("role", "user").put("content", userMsg));
            }

            JSONObject body = new JSONObject()
                .put("model", (model == null || model.isEmpty()) ? "openai" : model)
                .put("messages", msgs)
                .put("temperature", 0.7)
                .put("max_tokens", 1600);

            Map<String, String> headers = new HashMap<>();
            if (apiKey != null && !apiKey.isEmpty()) {
                headers.put("Authorization", "Bearer " + apiKey);
            }
            if ("openrouter".equals(pid)) {
                headers.put("HTTP-Referer", "https://jarvis.auto2d.local");
                headers.put("X-Title", "JARVIS Auto2D");
            }

            HttpJson.Resp r = HttpJson.postJson(endpoint, headers, body.toString(), timeoutMs);
            if (!r.ok || r.body == null) {
                out.error = r.error != null ? r.error : ("HTTP " + r.code);
                return out;
            }
            JSONObject root = new JSONObject(r.body);
            JSONArray choices = root.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                String txt = choices.getJSONObject(0).getJSONObject("message").optString("content", "");
                if (!txt.isEmpty()) {
                    out.ok = true;
                    out.text = txt;
                    return out;
                }
            }
            out.error = "Empty provider response";
        } catch (Exception e) {
            out.error = e.getMessage();
        }
        return out;
    }

    public static JSONObject testProvider(StudioPrefs prefs, String providerId, String baseUrlOverride, String apiKeyOverride, String modelOverride) {
        JSONObject res = new JSONObject();
        long t0 = System.currentTimeMillis();
        try {
            ProviderPreset preset = findPreset(providerId);
            JSONObject saved = getProviderConfig(prefs, preset.id);
            String baseUrl = (baseUrlOverride != null && !baseUrlOverride.trim().isEmpty()) ? baseUrlOverride.trim() : saved.optString("baseUrl", preset.defaultBaseUrl);
            String apiKey = (apiKeyOverride != null && !apiKeyOverride.trim().isEmpty()) ? apiKeyOverride.trim() : saved.optString("apiKey", "");
            String model = (modelOverride != null && !modelOverride.trim().isEmpty()) ? modelOverride.trim() : saved.optString("model", preset.defaultModel);

            ChatResult cr;
            if ("gemini".equals(preset.id)) {
                List<String> keys = new ArrayList<>();
                if (!apiKey.isEmpty()) {
                    for (String p : apiKey.split("[,\\n\\r;\\s]+")) if (!p.trim().isEmpty()) keys.add(p.trim());
                } else {
                    keys = prefs.getReadyGeminiKeyPool();
                }
                if (keys.isEmpty()) {
                    return res.put("success", false).put("error", "Gemini API Key खाली है");
                }
                cr = invokeGeminiWithPool(null, keys, model, "", Collections.emptyList(), "Reply only: OK", Collections.emptyList(), 15000);
            } else {
                if (preset.requiresKey && apiKey.isEmpty()) {
                    return res.put("success", false).put("error", preset.id + " API Key खाली है");
                }
                cr = invokeOpenAiCompat(preset.id, baseUrl, apiKey, model, "", Collections.emptyList(), "Reply only: OK", Collections.emptyList(), 15000);
            }
            res.put("success", cr.ok);
            res.put("provider", preset.id);
            res.put("model", cr.model);
            res.put("latencyMs", System.currentTimeMillis() - t0);
            if (cr.ok) res.put("message", "✅ Connected (" + cr.providerId + " / " + cr.model + "): " + cr.text.trim());
            else res.put("error", cr.error);
        } catch (Exception e) {
            try { res.put("success", false).put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return res;
    }

    public static JSONArray fetchModels(StudioPrefs prefs, String providerId, String baseUrlOverride, String apiKeyOverride) {
        JSONArray out = new JSONArray();
        try {
            ProviderPreset preset = findPreset(providerId);
            JSONObject saved = getProviderConfig(prefs, preset.id);
            String baseUrl = (baseUrlOverride != null && !baseUrlOverride.trim().isEmpty()) ? baseUrlOverride.trim() : saved.optString("baseUrl", preset.defaultBaseUrl);
            String apiKey = (apiKeyOverride != null && !apiKeyOverride.trim().isEmpty()) ? apiKeyOverride.trim() : saved.optString("apiKey", "");

            if ("gemini".equals(preset.id)) {
                String k = apiKey;
                if (k.isEmpty()) {
                    List<String> pool = prefs.getGeminiKeyPool();
                    if (!pool.isEmpty()) k = pool.get(0);
                } else if (k.contains(",")) {
                    k = k.split(",")[0].trim();
                }
                if (k.isEmpty()) return out;
                HttpJson.Resp r = HttpJson.get("https://generativelanguage.googleapis.com/v1beta/models?key=" + URLEncoder.encode(k, "UTF-8"), null, 15000);
                if (r.ok && r.body != null) {
                    JSONArray models = new JSONObject(r.body).optJSONArray("models");
                    if (models != null) {
                        for (int i = 0; i < models.length(); i++) {
                            JSONObject m = models.getJSONObject(i);
                            if (String.valueOf(m.optJSONArray("supportedGenerationMethods")).contains("generateContent")) {
                                String id = m.optString("name", "").replace("models/", "");
                                if (!id.isEmpty()) out.put(id);
                            }
                        }
                    }
                }
                return out;
            }

            if ("pollinations".equals(preset.id)) {
                out.put("openai");
                out.put("openai-large");
                out.put("mistral");
                out.put("searchgpt");
                return out;
            }

            String cleanBase = baseUrl.replaceAll("/+$", "");
            if (cleanBase.isEmpty()) return out;
            Map<String, String> h = new HashMap<>();
            if (!apiKey.isEmpty()) h.put("Authorization", "Bearer " + apiKey);
            HttpJson.Resp r = HttpJson.get(cleanBase + "/models", h, 15000);
            if (r.ok && r.body != null) {
                JSONObject obj = new JSONObject(r.body);
                JSONArray data = obj.optJSONArray("data");
                if (data != null) {
                    List<String> list = new ArrayList<>();
                    for (int i = 0; i < data.length() && i < 120; i++) {
                        String id = data.getJSONObject(i).optString("id", "");
                        if (!id.isEmpty()) list.add(id);
                    }
                    if ("openrouter".equals(preset.id)) {
                        list.sort((a, b) -> Boolean.compare(b.endsWith(":free"), a.endsWith(":free")));
                    }
                    for (String s : list) out.put(s);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }
}
