package com.auto2d.studio;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * In-App Command Line & Agent Operator Engine.
 * Executes both structured JSON <studio_cmd>[...]</studio_cmd> batches from Gemini
 * and direct CLI slash commands (e.g. /campaign, /plan, /queue, /vault, /status, /run).
 */
public class StudioCommandEngine {

    public static class CommandOutcome {
        public StringBuilder report = new StringBuilder();
        public boolean edited = false;
        public boolean triggerRender = false;
        public boolean triggerAutoPilotNow = false;
        public boolean directHandled = false;
    }

    public static CommandOutcome executeCmdArray(Context ctx, StudioPrefs prefs, StoryScript cur, JSONArray cmds) {
        CommandOutcome out = new CommandOutcome();
        if (cmds == null) return out;
        for (int i = 0; i < cmds.length(); i++) {
            try {
                JSONObject c = cmds.getJSONObject(i);
                executeSingle(ctx, prefs, cur, c, out);
            } catch (Exception e) {
                out.report.append("⚠️ Command #").append(i + 1).append(" error: ").append(e.getMessage()).append("\n");
            }
        }
        return out;
    }

    public static void executeSingle(Context ctx, StudioPrefs prefs, StoryScript cur, JSONObject c, CommandOutcome out) throws Exception {
        String cmd = c.optString("cmd", "").trim().toLowerCase(Locale.US);
        switch (cmd) {
            case "set_config": {
                if (c.has("durationSec")) prefs.setDurationSec(c.getInt("durationSec"));
                if (c.has("theme")) prefs.setTheme(c.getInt("theme"));
                if (c.has("aspect")) prefs.setAspect(c.getInt("aspect"));
                if (c.has("bgm")) prefs.setBgm(c.getInt("bgm"));
                if (c.has("lang")) prefs.setLang(c.getString("lang"));
                if (c.has("autoTrend")) prefs.setAutoTrendMode(c.getBoolean("autoTrend"));
                if (c.has("ytAuto")) prefs.setYtAutoUpload(c.getBoolean("ytAuto"));
                if (c.has("igAuto")) prefs.setIgAutoUpload(c.getBoolean("igAuto"));
                if (c.has("fbAuto")) prefs.setFbAutoUpload(c.getBoolean("fbAuto"));
                if (c.has("voicePersona")) {
                    String vp = c.optString("voicePersona", "").toLowerCase(java.util.Locale.US);
                    if (vp.contains("bunty")) { prefs.setElevenLabsVoiceId("7b9mYhmnp0y2qSH1FnBL"); prefs.setTtsProvider("auto_neural"); }
                    else if (vp.contains("viraj")) { prefs.setElevenLabsVoiceId("K24eC7JpUgk8zMtQYrpV"); prefs.setTtsProvider("auto_neural"); }
                    else if (vp.contains("laksh")) { prefs.setElevenLabsVoiceId("nwuvEDGFwpyogO4zlBHp"); prefs.setTtsProvider("auto_neural"); }
                    else if (vp.contains("kokoro_alpha")) { prefs.setTtsProvider("sherpa_kokoro_alpha"); }
                    else if (vp.contains("kokoro")) { prefs.setTtsProvider("sherpa_kokoro_omega"); }
                    else if (vp.contains("priyamvada")) { prefs.setTtsProvider("sherpa_piper_priyamvada"); }
                    else if (vp.contains("rohan") || vp.contains("piper")) { prefs.setTtsProvider("sherpa_piper_rohan"); }
                }
                if (c.has("videoEngine")) {
                    String ve = c.optString("videoEngine", "").trim().toLowerCase(java.util.Locale.US);
                    if (!ve.isEmpty()) prefs.setVideoProvider(ve);
                }
                if (c.has("trendTopic")) {
                    String tp = c.optString("trendTopic", "").trim();
                    if (!tp.isEmpty()) TrendRadar.buildScriptForTrend(prefs, tp, c.optInt("theme", -1));
                }
                if (c.has("scenes") || c.has("title")) {
                    StoryScript next = new StoryScript();
                    next.title = c.optString("title", cur.title);
                    next.language = prefs.getLang();
                    next.theme = prefs.getTheme();
                    next.aspectMode = prefs.getAspect();
                    next.bgmMood = prefs.getBgm();
                    next.durationSec = prefs.getDurationSec();
                    JSONArray arr = c.optJSONArray("scenes");
                    if (arr != null && arr.length() > 0) {
                        for (int i = 0; i < Math.min(10, arr.length()); i++) {
                            JSONObject sc = arr.getJSONObject(i);
                            String narr = sc.optString("narration", "");
                            float dw = (float) sc.optDouble("duration_weight", 1.0);
                            next.scenes.add(new StoryScript.Scene(
                                sc.optString("badge", "SHOT " + (i + 1)),
                                narr,
                                sc.optString("subtitle", narr),
                                sc.optString("visual", ""),
                                i,
                                dw,
                                sc.optString("recipe", "")));
                        }
                    } else {
                        next.scenes.addAll(cur.scenes);
                    }
                    prefs.setCustomScriptJson(next.toJson());
                }
                out.edited = true;
                out.report.append("⚙️ सेटिंग्स/स्क्रिप्ट अपडेट हुई।\n");
                break;
            }
            case "search_song": {
                String q = c.optString("query", "").trim();
                if (!q.isEmpty()) {
                    List<MusicCatalog.SongTrack> tracks = MusicCatalog.searchSongs(q);
                    if (!tracks.isEmpty()) {
                        MusicCatalog.SongTrack t = tracks.get(0);
                        String disp = t.title + (t.artist.isEmpty() ? "" : " - " + t.artist);
                        prefs.setSelectedSong(disp, t.streamUrl);
                        out.edited = true;
                        out.report.append("🎵 गाना जुड़ा: ").append(disp).append(" (").append(t.source).append(")\n");
                    } else {
                        out.report.append("⚠️ \"").append(q).append("\" ऑनलाइन नहीं मिला — फ़ोन MP3 चुन सकते हैं।\n");
                    }
                }
                break;
            }
            case "clear_song": {
                prefs.clearSelectedSong();
                out.edited = true;
                out.report.append("🎵 कस्टम गाना हटाया। डिफ़ॉल्ट म्यूज़िक लागू।\n");
                break;
            }
            case "set_schedule": {
                boolean en = c.optBoolean("enabled", true);
                prefs.setScheduleEnabled(en);
                if (c.has("hour") || c.has("minute")) {
                    prefs.setScheduleTime(
                        c.optInt("hour", prefs.getScheduleHour()),
                        c.optInt("minute", prefs.getScheduleMinute()));
                }
                DailyScheduler.applySchedule(ctx, prefs);
                out.edited = true;
                out.report.append(en
                    ? String.format(Locale.US, "⏰ रोज़ाना शेड्यूल सेट: %02d:%02d बजे\n", prefs.getScheduleHour(), prefs.getScheduleMinute())
                    : "⏰ रोज़ाना शेड्यूल बंद किया।\n");
                break;
            }
            case "start_campaign": {
                int days = Math.max(1, c.optInt("days", 10));
                if (c.has("hour") || c.has("minute")) {
                    prefs.setScheduleTime(c.optInt("hour", prefs.getScheduleHour()), c.optInt("minute", prefs.getScheduleMinute()));
                }
                if (c.has("durationSec")) prefs.setDurationSec(c.getInt("durationSec"));
                if (c.has("aspect")) prefs.setAspect(c.getInt("aspect"));
                int campTheme = c.optInt("theme", -1);
                if (campTheme >= 0) prefs.setTheme(campTheme);

                String songName = prefs.getSelectedSongName();
                String songSrc = prefs.getSelectedSongSource();
                String sq = c.optString("songQuery", "").trim();
                if (!sq.isEmpty()) {
                    List<MusicCatalog.SongTrack> tracks = MusicCatalog.searchSongs(sq);
                    if (!tracks.isEmpty()) {
                        MusicCatalog.SongTrack t = tracks.get(0);
                        songName = t.title + (t.artist.isEmpty() ? "" : " - " + t.artist);
                        songSrc = t.streamUrl;
                        prefs.setSelectedSong(songName, songSrc);
                    }
                }
                String topic = c.optString("topic", "").trim();
                prefs.startCampaign(days, topic, campTheme, songName, songSrc);
                DailyScheduler.applySchedule(ctx, prefs);
                out.edited = true;
                out.report.append(String.format(Locale.US,
                    "📆 %d-दिन का ऑटो-अपलोड कैंपेन शुरू! (%02d:%02d बजे%s)\n",
                    days, prefs.getScheduleHour(), prefs.getScheduleMinute(),
                    topic.isEmpty() ? "" : ", विषय: " + topic));
                break;
            }
            case "stop_campaign": {
                prefs.clearCampaign();
                prefs.setScheduleEnabled(false);
                DailyScheduler.applySchedule(ctx, prefs);
                out.edited = true;
                out.report.append("🛑 मल्टी-डे कैंपेन और डेली शेड्यूल बंद कर दिया।\n");
                break;
            }
            case "plan_day": {
                CampaignQueue.PlannedPost p = new CampaignQueue.PlannedPost();
                p.date = CampaignQueue.resolveDate(c.optString("date", ""), c.optInt("offsetDays", 1));
                p.hour = c.optInt("hour", -1);
                p.minute = c.optInt("minute", 0);
                p.vaultFile = c.optString("vaultFile", "").trim();
                p.topic = c.optString("topic", "").trim();
                p.title = c.optString("title", "").trim();
                JSONArray sc = c.optJSONArray("scenes");
                if (sc != null) p.scenesJson = sc.toString();
                p.theme = c.optInt("theme", -1);
                p.durationSec = c.optInt("durationSec", 0);
                p.aspect = c.optInt("aspect", -1);

                String sq = c.optString("songQuery", "").trim();
                if (!sq.isEmpty()) {
                    List<MusicCatalog.SongTrack> tracks = MusicCatalog.searchSongs(sq);
                    if (!tracks.isEmpty()) {
                        MusicCatalog.SongTrack t = tracks.get(0);
                        p.songName = t.title + (t.artist.isEmpty() ? "" : " - " + t.artist);
                        p.songSource = t.streamUrl;
                    } else {
                        out.report.append("⚠️ गाना \"").append(sq).append("\" ऑनलाइन नहीं मिला — बिना कस्टम गाने के क्यू जोड़ी गई।\n");
                    }
                }
                CampaignQueue.PlannedPost saved = CampaignQueue.enqueue(prefs, p);
                DailyScheduler.applySchedule(ctx, prefs);
                out.edited = true;
                String label = !saved.vaultFile.isEmpty()
                    ? ("Vault: " + saved.vaultFile)
                    : (!saved.title.isEmpty() ? saved.title : (!saved.topic.isEmpty() ? saved.topic : "Auto Story"));
                out.report.append("📅 क्यू में जुड़ा [").append(saved.id).append("]: ")
                    .append(saved.date)
                    .append(saved.hour >= 0 ? String.format(Locale.US, " %02d:%02d", saved.hour, saved.minute) : "")
                    .append(" → ").append(label)
                    .append(saved.songName.isEmpty() ? "" : " (🎵 " + saved.songName + ")")
                    .append("\n");
                break;
            }
            case "remove_plan": {
                String k = c.optString("id", c.optString("date", "")).trim();
                boolean ok = CampaignQueue.removeByIdOrDate(prefs, k);
                DailyScheduler.applySchedule(ctx, prefs);
                out.edited = true;
                out.report.append(ok ? ("🗑 प्लान [" + k + "] हटा दिया।\n") : ("❓ [" + k + "] नाम/तारीख़ का कोई प्लान नहीं मिला।\n"));
                break;
            }
            case "clear_queue": {
                CampaignQueue.clearAll(prefs);
                DailyScheduler.applySchedule(ctx, prefs);
                out.edited = true;
                out.report.append("🗑 पूरी डेट-वाइज़ क्यू साफ़ कर दी।\n");
                break;
            }
            case "render_chat": {
                out.triggerRender = true;
                break;
            }
            case "run_autopilot": {
                out.triggerAutoPilotNow = true;
                out.report.append("🚀 Auto-Pilot तुरंत चलाया जा रहा है...\n");
                break;
            }
            case "status":
            case "list_queue": {
                out.report.append(CampaignQueue.formatSummary(prefs)).append("\n");
                break;
            }
            case "list_vault": {
                out.report.append(formatVaultList(ctx)).append("\n");
                break;
            }
            default:
                break;
        }
        prefs.addLog("Cmd [" + cmd + "] executed.");
    }

    public static CommandOutcome tryDirectCli(Context ctx, StudioPrefs prefs, StoryScript cur, String msg) {
        String s = msg == null ? "" : msg.trim();
        String low = s.toLowerCase(Locale.US);
        boolean isCli = s.startsWith("/") || low.startsWith("cmd:");
        if (!isCli) return null;

        CommandOutcome out = new CommandOutcome();
        out.directHandled = true;
        if (low.startsWith("cmd:")) s = "/" + s.substring(4).trim();
        String[] parts = s.split("\\s+", 2);
        String verb = parts[0].substring(1).toLowerCase(Locale.US);
        String arg = parts.length > 1 ? parts[1].trim() : "";

        try {
            switch (verb) {
                case "help":
                case "h":
                    out.report.append(
                        "⌨️ **Auto2D कमांड लाइन गाइड:**\n"
                        + "• `/status` या `/queue` — कैंपेन के बाकी दिन व पूरा प्लान देखें\n"
                        + "• `/vault` — बने हुए MP4 वीडियो की लिस्ट व नाम देखें\n"
                        + "• `/campaign 10 19:30 motivation` — 10 दिन तक रोज़ 19:30 पर चलाएँ\n"
                        + "• `/plan kal AI Tips` या `/plan 2026-12-06 18:00 vault=LATEST` — खास दिन वीडियो सेट करें\n"
                        + "• `/song kesariya` या `/clearsong` — गाना सर्च कर लगाएँ / हटाएँ\n"
                        + "• `/remove <ID या yyyy-MM-dd>` या `/clearqueue` — प्लान हटाएँ\n"
                        + "• `/stopcampaign` — मल्टी-डे कैंपेन बंद करें\n"
                        + "• `/render` या `/run` — चैट में रेंडर करें / अभी अपलोड चलाएँ\n"
                        + "*(आप यही बातें सीधे आम हिंदी/हिंग्लिश में भी लिख सकते हो!)*");
                    break;
                case "status":
                case "queue":
                    out.report.append(CampaignQueue.formatSummary(prefs));
                    if (!prefs.getSelectedSongSource().isEmpty()) {
                        out.report.append("\n🎶 एक्टिव गाना: ").append(prefs.getSelectedSongName());
                    }
                    break;
                case "vault":
                    out.report.append(formatVaultList(ctx));
                    break;
                case "campaign": {
                    String[] tk = arg.split("\\s+");
                    int days = (tk.length >= 1 && tk[0].matches("\\d+")) ? Integer.parseInt(tk[0]) : 10;
                    int hh = prefs.getScheduleHour(), mm = prefs.getScheduleMinute();
                    StringBuilder topic = new StringBuilder();
                    for (int i = 0; i < tk.length; i++) {
                        if (i == 0 && tk[i].matches("\\d+")) continue;
                        if (tk[i].matches("\\d{1,2}:\\d{2}")) {
                            String[] hm = tk[i].split(":");
                            hh = Integer.parseInt(hm[0]);
                            mm = Integer.parseInt(hm[1]);
                            continue;
                        }
                        if (topic.length() > 0) topic.append(" ");
                        topic.append(tk[i]);
                    }
                    JSONObject c = new JSONObject()
                        .put("cmd", "start_campaign")
                        .put("days", days)
                        .put("hour", hh)
                        .put("minute", mm)
                        .put("topic", topic.toString());
                    executeSingle(ctx, prefs, cur, c, out);
                    break;
                }
                case "plan": {
                    if (arg.isEmpty()) {
                        out.report.append("इस्तेमाल: `/plan kal [HH:mm] [topic या vault=LATEST]`");
                        break;
                    }
                    String[] tk = arg.split("\\s+");
                    String date = CampaignQueue.resolveDate(tk[0], 1);
                    int hh = -1, mm = 0;
                    String vault = "";
                    StringBuilder topic = new StringBuilder();
                    for (int i = 1; i < tk.length; i++) {
                        if (tk[i].matches("\\d{1,2}:\\d{2}")) {
                            String[] hm = tk[i].split(":");
                            hh = Integer.parseInt(hm[0]);
                            mm = Integer.parseInt(hm[1]);
                        } else if (tk[i].toLowerCase(Locale.US).startsWith("vault=")) {
                            vault = tk[i].substring(6).trim();
                        } else {
                            if (topic.length() > 0) topic.append(" ");
                            topic.append(tk[i]);
                        }
                    }
                    JSONObject c = new JSONObject()
                        .put("cmd", "plan_day")
                        .put("date", date)
                        .put("hour", hh)
                        .put("minute", mm)
                        .put("vaultFile", vault)
                        .put("topic", topic.toString());
                    executeSingle(ctx, prefs, cur, c, out);
                    break;
                }
                case "song":
                    executeSingle(ctx, prefs, cur, new JSONObject().put("cmd", "search_song").put("query", arg), out);
                    break;
                case "clearsong":
                    executeSingle(ctx, prefs, cur, new JSONObject().put("cmd", "clear_song"), out);
                    break;
                case "remove":
                    executeSingle(ctx, prefs, cur, new JSONObject().put("cmd", "remove_plan").put("id", arg), out);
                    break;
                case "clearqueue":
                    executeSingle(ctx, prefs, cur, new JSONObject().put("cmd", "clear_queue"), out);
                    break;
                case "stopcampaign":
                    executeSingle(ctx, prefs, cur, new JSONObject().put("cmd", "stop_campaign"), out);
                    break;
                case "render":
                    out.triggerRender = true;
                    out.report.append("🎬 चैट में वीडियो रेंडर शुरू हो रहा है...");
                    break;
                case "run":
                    out.triggerAutoPilotNow = true;
                    out.report.append("🚀 Auto-Pilot तुरंत शुरू कर दिया गया!");
                    break;
                default:
                    out.report.append("अज्ञात कमांड `/").append(verb).append("` — सभी कमांड देखने के लिए `/help` लिखें।");
                    break;
            }
        } catch (Exception e) {
            out.report.append("कमांड त्रुटि: ").append(e.getMessage());
        }
        return out;
    }

    public static String formatVaultList(Context ctx) {
        File dir = VideoRenderer2D.getVaultDir(ctx);
        File[] mp4s = dir.listFiles((d, n) -> n.endsWith(".mp4"));
        if (mp4s == null || mp4s.length == 0) {
            return "🎞 Vault खाली है — अभी कोई MP4 नहीं बना।";
        }
        Arrays.sort(mp4s, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        StringBuilder sb = new StringBuilder("🎞 Vault के ताज़ा वीडियो (" + mp4s.length + "):\n");
        for (int i = 0; i < Math.min(8, mp4s.length); i++) {
            sb.append("• ").append(mp4s[i].getName()).append(" (").append(mp4s[i].length() / 1024L).append(" KB)\n");
        }
        return sb.toString().trim();
    }
}
