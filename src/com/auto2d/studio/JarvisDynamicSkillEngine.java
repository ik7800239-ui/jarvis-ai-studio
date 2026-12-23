package com.auto2d.studio;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Hot-extensible In-App Dynamic Skill & Plugin Engine for Jarvis (Zero APK Rebuild!).
 * Stores user-added capabilities, GitHub SKILL.md playbooks, HTTP API webhooks, and multi-step
 * UI/System routines in filesDir/jarvis_skills.json and activates them immediately across
 * Gemini Live, Tab 2 AI Chat, Voice Commands, and Floating HUD.
 */
public class JarvisDynamicSkillEngine {

    private static final String FILE_NAME = "jarvis_skills.json";
    private static final Object LOCK = new Object();

    private static File getStoreFile(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    private static File getExternalVaultSkillFile() {
        try {
            File ext = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "JarvisVault");
            if (!ext.exists()) ext.mkdirs();
            if (ext.exists() && ext.canWrite()) return new File(ext, FILE_NAME);
        } catch (Throwable ignored) {}
        return null;
    }

    public static JSONArray loadAll(Context ctx) {
        synchronized (LOCK) {
            File f = getStoreFile(ctx);
            if (!f.exists()) {
                File extF = getExternalVaultSkillFile();
                if (extF != null && extF.exists()) {
                    f = extF;
                } else {
                    return new JSONArray();
                }
            }
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] data = new byte[(int) Math.min(2 * 1024 * 1024, f.length())];
                int n = fis.read(data);
                String raw = n > 0 ? new String(data, 0, n, StandardCharsets.UTF_8) : "[]";
                return new JSONArray(raw);
            } catch (Exception e) {
                return new JSONArray();
            }
        }
    }

    private static void saveAll(Context ctx, JSONArray arr) {
        synchronized (LOCK) {
            String raw = arr.toString();
            try (FileOutputStream fos = new FileOutputStream(getStoreFile(ctx))) {
                fos.write(arr.toString(2).getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
            try {
                File extF = getExternalVaultSkillFile();
                if (extF != null) {
                    try (FileOutputStream efos = new FileOutputStream(extF)) {
                        efos.write(raw.getBytes(StandardCharsets.UTF_8));
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    public static JSONObject addOrUpdateSkill(Context ctx, JSONObject spec) {
        JSONObject out = new JSONObject();
        try {
            String rawName = spec.optString("name", spec.optString("id", "")).trim();
            if (rawName.isEmpty()) return err("Skill name is required.");

            String id = slugify(spec.optString("id", rawName));
            JSONArray triggers = parseTriggers(spec);
            String desc = spec.optString("description", "").trim();
            String inst = spec.optString("instructions", "").trim();
            JSONArray steps = parseSteps(spec);
            String source = spec.optString("source", "user");

            JSONObject entry = new JSONObject()
                    .put("id", id)
                    .put("name", rawName)
                    .put("triggers", triggers)
                    .put("description", desc.isEmpty() ? ("Dynamic skill: " + rawName) : desc)
                    .put("instructions", inst)
                    .put("steps", steps)
                    .put("enabled", spec.optBoolean("enabled", true))
                    .put("source", source)
                    .put("updatedAt", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()));

            JSONArray arr = loadAll(ctx);
            JSONArray next = new JSONArray();
            boolean replaced = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (id.equalsIgnoreCase(o.optString("id", "")) || rawName.equalsIgnoreCase(o.optString("name", ""))) {
                    next.put(entry);
                    replaced = true;
                } else {
                    next.put(o);
                }
            }
            if (!replaced) next.put(entry);
            saveAll(ctx, next);

            return out.put("success", true)
                    .put("skill", entry)
                    .put("totalSkills", next.length())
                    .put("message", "✅ स्किल \"" + rawName + "\" ऐप के अंदर बिना APK रीबिल्ड तुरंत जुड़ गई! (" + triggers.length() + " triggers, " + steps.length() + " steps)");
        } catch (Exception e) {
            return err("Add skill failed: " + e.getMessage());
        }
    }

    public static JSONObject removeSkill(Context ctx, String idOrName) {
        if (idOrName == null || idOrName.trim().isEmpty()) return err("Skill id/name required");
        String q = idOrName.trim().toLowerCase(Locale.US);
        JSONArray arr = loadAll(ctx);
        JSONArray next = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (o.optString("id", "").toLowerCase(Locale.US).equals(q)
                    || o.optString("name", "").toLowerCase(Locale.US).equals(q)) {
                removed = true;
            } else {
                next.put(o);
            }
        }
        if (removed) saveAll(ctx, next);
        try {
            return new JSONObject().put("success", removed)
                    .put(removed ? "message" : "error", removed ? ("हटाई गई: " + idOrName) : ("स्किल नहीं मिली: " + idOrName));
        } catch (Exception e) {
            return err(e.getMessage());
        }
    }

    public static JSONObject findSkill(Context ctx, String query) {
        if (query == null || query.trim().isEmpty()) return null;
        String q = query.trim().toLowerCase(Locale.US);
        JSONArray arr = loadAll(ctx);
        JSONObject partial = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject s = arr.optJSONObject(i);
            if (s == null || !s.optBoolean("enabled", true)) continue;
            String id = s.optString("id", "").toLowerCase(Locale.US);
            String nm = s.optString("name", "").toLowerCase(Locale.US);
            if (id.equals(q) || nm.equals(q)) return s;
            if (partial == null && (nm.contains(q) || id.contains(q))) partial = s;
        }
        return partial;
    }

    public static JSONObject matchSkillByTrigger(Context ctx, String prompt) {
        if (prompt == null || prompt.trim().isEmpty()) return null;
        String low = prompt.trim().toLowerCase(Locale.US);
        JSONArray arr = loadAll(ctx);
        JSONObject best = null;
        int bestLen = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject s = arr.optJSONObject(i);
            if (s == null || !s.optBoolean("enabled", true)) continue;
            JSONArray tr = s.optJSONArray("triggers");
            if (tr == null) continue;
            for (int j = 0; j < tr.length(); j++) {
                String t = tr.optString(j, "").trim().toLowerCase(Locale.US);
                if (t.length() >= 3 && low.contains(t) && t.length() > bestLen) {
                    best = s;
                    bestLen = t.length();
                }
            }
        }
        return best;
    }

    public static boolean looksLikeTeachingPrompt(String prompt) {
        if (prompt == null) return false;
        String low = prompt.trim().toLowerCase(Locale.US);
        if (low.length() < 12) return false;
        if (low.contains("?") || low.contains("kya tum") || low.contains("batao")) {
            if (!low.contains("skill") && !low.contains("seekh") && !low.contains("sikho")) return false;
        }
        return low.contains("seekh lo") || low.contains("sikh lo") || low.contains("sikho") || low.contains("seekho")
                || low.contains("skill ke taur") || low.contains("skill ke tor") || low.contains("skills k tor")
                || low.contains("skill bana") || low.contains("skills me save") || low.contains("skill me save")
                || low.contains("save as skill") || low.contains("learn this") || low.contains("remember how to")
                || low.contains("सीख लो") || low.contains("सीखो") || low.contains("स्किल के तौर")
                || low.contains("स्किल में सेव") || low.contains("स्किल बना")
                || ((low.contains("jab bhi main") || low.contains("jab bhi mai") || low.contains("जब भी मैं")
                    || low.contains("aaj se jab") || low.contains("whenever i"))
                    && (low.contains("toh") || low.contains("to ") || low.contains("tab ") || low.contains("karna") || low.contains("करना") || low.contains("then ")))
                || low.contains("ye tarika") || low.contains("yeh tarika") || low.contains("ise aise") || low.contains("यह तरीका");
    }

    public static JSONObject autoLearnSkillFromTeaching(Context ctx, String taughtPrompt) {
        try {
            String raw = taughtPrompt == null ? "" : taughtPrompt.trim();
            if (raw.isEmpty()) return err("Empty teaching prompt");
            String low = raw.toLowerCase(Locale.US);

            // Try to extract condition phrase as trigger (e.g. "jab bhi main X bolun toh Y karo")
            String trigger = "";
            String actionBody = raw;
            java.util.regex.Matcher jm = java.util.regex.Pattern.compile(
                    "(?i)(?:jab\\s*bhi\\s*(?:main|mai|मैं)|aaj\\s*se\\s*(?:jab)?|whenever\\s+i\\s*(?:say)?|जब\\s*भी\\s*मैं)\\s+(.+?)\\s+(?:bolu[n]?|kahu[n]?|say|likhu[n]?|कहूँ|बोलूँ)?\\s*(?:toh|to|tab|then|तो|तब)\\s+(.+)$"
            ).matcher(raw);
            if (jm.find()) {
                trigger = jm.group(1).replaceAll("(?i)(main|mai|bolun|kahun|kholun|dekhu)", "").trim();
                actionBody = jm.group(2).trim();
            } else {
                String cleaned = raw.replaceAll("(?i)(bhai|bro|jarvis|जार्विस|seekh\\s*lo|sikh\\s*lo|sikho|seekho|ye\\s*tarika|skill\\s*(?:ke\\s*taur|ke\\s*tor|k\\s*tor|me|mein|par)?\\s*(?:save|banao|kar\\s*lo|add|karo)?|सीख\\s*लो|स्किल\\s*के\\s*तौर\\s*पर)", " ")
                        .replaceAll("\\s+", " ").trim();
                actionBody = cleaned.isEmpty() ? raw : cleaned;
                String[] ws = actionBody.split("\\s+");
                StringBuilder tb = new StringBuilder();
                for (int i = 0; i < Math.min(4, ws.length); i++) {
                    if (tb.length() > 0) tb.append(" ");
                    tb.append(ws[i]);
                }
                trigger = tb.toString().trim();
            }

            String dateStr = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            String shortTitle = (trigger.length() >= 4 ? trigger : actionBody);
            if (shortTitle.length() > 42) shortTitle = shortTitle.substring(0, 42).trim();
            if (shortTitle.isEmpty()) shortTitle = "Learned Skill " + dateStr;
            final String finalTitle = shortTitle;

            String fullInst = "[Learned on " + dateStr + "] User taught rule: " + raw + " (When triggered -> " + actionBody + ")";
            JSONObject spec = new JSONObject()
                    .put("name", finalTitle)
                    .put("triggers", trigger)
                    .put("description", "User-taught permanent skill (" + dateStr + "): " + actionBody)
                    .put("instructions", fullInst)
                    .put("source", "user-taught");

            JSONObject res = addOrUpdateSkill(ctx, spec);
            if (res.optBoolean("success", false)) {
                new StudioPrefs(ctx).saveMemoryEntry("facts", "Learned Skill [" + finalTitle + "]", raw);
                final String payload = res.optJSONObject("skill") != null ? res.optJSONObject("skill").toString() : spec.toString();
                final String termuxUrl = new StudioPrefs(ctx).getTermuxHttpUrl();
                new Thread(() -> {
                    try {
                        HttpJson.postJson(termuxUrl + "/api/skills/hot-install", null, payload, 4000);
                        HttpJson.postJson(termuxUrl + "/api/open-door/memory", null,
                                new JSONObject().put("action", "save").put("category", "facts")
                                        .put("key", "Learned Skill: " + finalTitle).put("value", raw).toString(), 4000);
                    } catch (Exception ignored) {}
                }).start();
                res.put("message", "🎓 सीख लिया और हमेशा के लिए Skill के तौर पर सेव कर दिया: \"" + finalTitle + "\"");
            }
            return res;
        } catch (Exception e) {
            return err("Auto-learn skill error: " + e.getMessage());
        }
    }

    private static final String BUILTIN_GITHUB_INTELLIGENCE_PACK =
        "\nPRE-INSTALLED EXPERT AGENT SKILLS (Distilled from obra/superpowers, OpenMontageInc/OpenMontage, remotion-skills, SkillsLLM/awesome-system-prompts & droidrun — active automatically without teaching):\n"
        + "- [obra/superpowers • Plan-Execute-Verify]: Never guess or skip steps. Read screen/context/URL first, chain all tools to finish multi-step flows completely, and verify the real outcome before replying.\n"
        + "- [OpenMontage + remotion-skills • Viral Video Director]: Never make repetitive flat slides. For any video/link copy request, write a 4-beat arc (Pattern-Interrupt Hook -> Core Twist -> Proof/Detail -> Payoff CTA) with rich English camera visual prompts per scene.\n"
        + "- [droidrun • Resilient Android Screen Operator]: On external apps (Instagram/YouTube/Settings), observe UI hierarchy (`readScreen`), inspect scrollable lists/drawers, pick exact clickable nodes or coordinates, wait briefly for transitions, and verify state changes across turns.\n"
        + "- [SkillsLLM + addyosmani • Link/Site/File Reverse Architect]: When given ANY YouTube link, webpage, short clip, or file snippet, dissect palette/typography/sections/transcript/story beats and clone or synthesize a superior working version.\n";

    public static String buildActiveSkillPromptSection(Context ctx) {
        JSONArray arr = loadAll(ctx);
        StringBuilder sb = new StringBuilder(BUILTIN_GITHUB_INTELLIGENCE_PACK);
        if (arr.length() == 0) return sb.toString();
        sb.append("\nLEARNED & HOT-INSTALLED USER SKILLS (Follow permanently across restarts & years):\n");
        int count = 0;
        for (int i = arr.length() - 1; i >= 0 && count < 40; i--) {
            JSONObject s = arr.optJSONObject(i);
            if (s == null || !s.optBoolean("enabled", true)) continue;
            sb.append("- ").append(s.optString("name", s.optString("id")))
              .append(" (id=").append(s.optString("id")).append(")");
            JSONArray steps = s.optJSONArray("steps");
            if (steps != null && steps.length() > 0) {
                sb.append(" [").append(steps.length()).append(" auto-steps -> call manage_dynamic_skill(action='run', id='")
                  .append(s.optString("id")).append("')]");
            }
            String inst = s.optString("instructions", "").trim();
            if (!inst.isEmpty()) {
                sb.append(": ").append(inst.length() > 340 ? inst.substring(0, 340) + "..." : inst);
            }
            sb.append("\n");
            count++;
        }
        return sb.toString();
    }

    public static JSONObject executeSkill(Context ctx, JSONObject skill) {
        JSONObject out = new JSONObject();
        try {
            String name = skill.optString("name", skill.optString("id", "Skill"));
            JSONArray steps = skill.optJSONArray("steps");
            String inst = skill.optString("instructions", "").trim();
            if (steps == null || steps.length() == 0) {
                return out.put("success", true)
                        .put("name", name)
                        .put("instructions", inst)
                        .put("message", "⚡ स्किल \"" + name + "\" लोड है: " + (inst.isEmpty() ? skill.optString("description", "") : inst));
            }
            StringBuilder report = new StringBuilder();
            int okSteps = 0;
            int total = Math.min(15, steps.length());
            for (int i = 0; i < total; i++) {
                JSONObject st = steps.optJSONObject(i);
                if (st == null) continue;
                String tool = st.optString("tool", "").trim();
                JSONObject args = st.optJSONObject("args");
                if (args == null) args = st;
                if ("wait".equals(tool)) {
                    try { Thread.sleep(Math.max(100, Math.min(4000, args.optInt("ms", 500)))); } catch (InterruptedException ignored) {}
                    okSteps++;
                    continue;
                }
                if ("speak".equals(tool)) {
                    report.append(args.optString("text", "")).append(" ");
                    okSteps++;
                    continue;
                }
                if (tool.isEmpty()) continue;
                JSONObject r = JarvisForegroundService.executeAssistantDeviceCmd(ctx, tool, args);
                if (r.optBoolean("success", false)) okSteps++;
                String m = r.optString("message", r.optString("summary", r.optString("error", "")));
                if (!m.isEmpty()) report.append(m).append(" ");
            }
            String msg = report.toString().trim();
            return out.put("success", okSteps > 0)
                    .put("stepsRan", okSteps)
                    .put("instructions", inst)
                    .put("message", msg.isEmpty() ? ("✅ स्किल \"" + name + "\" (" + okSteps + "/" + total + " steps) चलाई गई।") : msg);
        } catch (Exception e) {
            return err("Skill execution error: " + e.getMessage());
        }
    }

    public static JSONObject installFromGitHubCatalog(Context ctx, String termuxHttpUrl, String queryOrName) {
        try {
            if (queryOrName == null || queryOrName.trim().isEmpty()) {
                return err("Which skill should I install? Pass skill name/keyword.");
            }
            String q = queryOrName.trim();
            // 1. Search Termux GitHub skills catalog (4,553 skills across 12 repos)
            HttpJson.Resp sr = HttpJson.get(termuxHttpUrl + "/api/skills?limit=5&q=" + Uri.encode(q), null, 6000);
            if (!sr.ok || sr.body == null) {
                return err("Termux Skill Store (" + termuxHttpUrl + ") अभी ऑफलाइन है। कृपया 'AntiGravity ऑन करो' कहें या सीधे कस्टम स्किल लिखकर जोड़ें।");
            }
            JSONObject sj = new JSONObject(sr.body);
            JSONArray skills = sj.optJSONArray("skills");
            if (skills == null || skills.length() == 0) {
                return err("\"" + q + "\" से मिलती कोई GitHub स्किल नहीं मिली—लेकिन आप इसे कस्टम स्किल के रूप में जोड़ सकते हैं!");
            }
            JSONObject top = skills.getJSONObject(0);
            String skillId = top.optString("id", top.optString("name", q));
            String skillName = top.optString("name", skillId);
            String desc = top.optString("description", "");

            // 2. Load full SKILL.md instructions from /api/skills/load
            String fullInst = desc;
            HttpJson.Resp lr = HttpJson.get(termuxHttpUrl + "/api/skills/load?name=" + Uri.encode(skillId) + "&files=false", null, 6000);
            if (lr.ok && lr.body != null) {
                JSONObject lj = new JSONObject(lr.body);
                String instr = lj.optString("instructions", "").trim();
                if (!instr.isEmpty()) {
                    fullInst = instr.length() > 1400 ? instr.substring(0, 1400) : instr;
                }
            }

            JSONObject spec = new JSONObject()
                    .put("id", skillId)
                    .put("name", skillName)
                    .put("description", desc)
                    .put("instructions", fullInst)
                    .put("triggers", new JSONArray().put(skillId).put(skillName.toLowerCase(Locale.US)))
                    .put("source", "github:" + top.optString("source", "catalog"));
            return addOrUpdateSkill(ctx, spec);
        } catch (Exception e) {
            return err("GitHub skill install error: " + e.getMessage());
        }
    }

    public static JSONObject performHttpRequest(JSONObject args) {
        try {
            String url = args.optString("url", "").trim();
            if (url.isEmpty()) return err("URL is required for http_request");
            if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
            String method = args.optString("method", "GET").trim().toUpperCase(Locale.US);
            String body = args.optString("body", "");

            Map<String, String> headers = new HashMap<>();
            String hdrJson = args.optString("headers_json", "").trim();
            if (!hdrJson.isEmpty() && hdrJson.startsWith("{")) {
                JSONObject hj = new JSONObject(hdrJson);
                Iterator<String> it = hj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    headers.put(k, hj.optString(k, ""));
                }
            } else if (args.optJSONObject("headers") != null) {
                JSONObject hj = args.optJSONObject("headers");
                Iterator<String> it = hj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    headers.put(k, hj.optString(k, ""));
                }
            }

            byte[] payload = ("GET".equals(method) || "HEAD".equals(method)) && body.isEmpty()
                    ? null : body.getBytes(StandardCharsets.UTF_8);
            HttpJson.Resp r = HttpJson.request(method, url, headers, "application/json; charset=UTF-8", payload, 15000);
            String preview = r.body != null ? (r.body.length() > 1200 ? r.body.substring(0, 1200) : r.body) : "";
            return new JSONObject()
                    .put("success", r.ok)
                    .put("code", r.code)
                    .put("response", preview)
                    .put("message", r.ok ? ("🌐 API (" + r.code + "): " + preview) : ("HTTP " + r.code + ": " + r.error));
        } catch (Exception e) {
            return err("http_request failed: " + e.getMessage());
        }
    }

    private static JSONArray parseTriggers(JSONObject spec) {
        JSONArray out = new JSONArray();
        Object t = spec.opt("triggers");
        if (t instanceof JSONArray) {
            JSONArray a = (JSONArray) t;
            for (int i = 0; i < a.length(); i++) {
                String s = a.optString(i, "").trim();
                if (!s.isEmpty()) out.put(s);
            }
        } else if (t instanceof String) {
            for (String s : ((String) t).split(",")) {
                if (!s.trim().isEmpty()) out.put(s.trim());
            }
        }
        return out;
    }

    private static JSONArray parseSteps(JSONObject spec) {
        Object st = spec.opt("steps");
        if (st instanceof JSONArray) return (JSONArray) st;
        String sj = spec.optString("steps_json", "").trim();
        if (sj.startsWith("[")) {
            try { return new JSONArray(sj); } catch (Exception ignored) {}
        }
        return new JSONArray();
    }

    private static String slugify(String raw) {
        String s = raw == null ? "skill" : raw.toLowerCase(Locale.US).replaceAll("[^a-z0-9_\\-]+", "_").replaceAll("^_+|_+$", "");
        return s.isEmpty() ? ("skill_" + System.currentTimeMillis()) : s;
    }

    private static JSONObject err(String msg) {
        JSONObject o = new JSONObject();
        try { o.put("success", false).put("error", msg); } catch (Exception ignored) {}
        return o;
    }
}
