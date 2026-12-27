package com.auto2d.studio;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Natural creative AI Studio partner powered by Google AI Studio (Gemini API),
 * capable of understanding casual Hindi/Hinglish commands to schedule uploads,
 * search & attach real songs, customize 2D/3D scripts/themes, and send rendered MP4s in chat.
 */
public class StudioAssistant {

    private static final int MAX_HISTORY_MESSAGES = 160; // 80 full persistent user+model turns across restarts!
    private static final Deque<String[]> RECENT_HISTORY = new ArrayDeque<>();
    private static boolean historyHydrated = false;

    public static synchronized void clearHistory() {
        RECENT_HISTORY.clear();
        historyHydrated = true;
    }

    public static synchronized void clearHistory(Context ctx) {
        RECENT_HISTORY.clear();
        historyHydrated = true;
        if (ctx != null) new StudioPrefs(ctx).clearPersistentChatHistory();
    }

    private static synchronized void hydrateIfNeeded(Context ctx) {
        if (historyHydrated || ctx == null) return;
        historyHydrated = true;
        try {
            JSONArray saved = new StudioPrefs(ctx).getPersistentChatArray();
            for (int i = 0; i < saved.length(); i++) {
                JSONObject o = saved.optJSONObject(i);
                if (o == null) continue;
                String role = o.optString("role", "");
                String txt = o.optString("text", "");
                if (!role.isEmpty() && !txt.isEmpty()) {
                    RECENT_HISTORY.addLast(new String[]{role, txt});
                }
            }
            while (RECENT_HISTORY.size() > MAX_HISTORY_MESSAGES) {
                RECENT_HISTORY.removeFirst();
            }
        } catch (Exception ignored) {}
    }

    public static synchronized void recordExternalTurn(Context ctx, String userMsg, String replyText) {
        hydrateIfNeeded(ctx);
        recordTurn(ctx, userMsg, replyText);
    }

    private static synchronized void recordTurn(Context ctx, String userMsg, String replyText) {
        hydrateIfNeeded(ctx);
        if (userMsg == null || userMsg.trim().isEmpty() || replyText == null || replyText.trim().isEmpty()) return;
        String u = userMsg.trim();
        String r = replyText.trim();
        if (u.length() > 1600) u = u.substring(0, 1600);
        if (r.length() > 2000) r = r.substring(0, 2000);
        RECENT_HISTORY.addLast(new String[]{"user", u});
        RECENT_HISTORY.addLast(new String[]{"model", r});
        while (RECENT_HISTORY.size() > MAX_HISTORY_MESSAGES) {
            RECENT_HISTORY.removeFirst();
        }
        if (ctx != null) {
            final StudioPrefs p = new StudioPrefs(ctx);
            p.appendPersistentChatTurn(u, r);
            final String uSync = u;
            final String rSync = r;
            Thread t = new Thread(() -> {
                try {
                    String coreUrl = p.getTermuxHttpUrl();
                    if (coreUrl == null || coreUrl.trim().isEmpty()) return;
                    HttpJson.postJson(coreUrl + "/api/open-door/memory", null,
                            new JSONObject().put("action", "archive_turn")
                                    .put("user", uSync)
                                    .put("assistant", rSync)
                                    .put("source", "android_chat").toString(), 3500);
                } catch (Exception ignored) {}
            });
            t.setDaemon(true);
            t.start();
        }
    }

    private static synchronized List<JSONObject> getHistoryListSnapshot(Context ctx) {
        hydrateIfNeeded(ctx);
        List<JSONObject> out = new java.util.ArrayList<>();
        try {
            for (String[] turn : RECENT_HISTORY) {
                out.add(new JSONObject()
                    .put("role", turn[0])
                    .put("parts", new JSONArray().put(new JSONObject().put("text", turn[1]))));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static class ChatOutcome {
        public String replyText;
        public String executedCmds = "";
        public boolean editedApp;
        public boolean triggerRender;
        public boolean triggerAutoPilotNow;
        public StoryScript updatedScript;
    }

    public static ChatOutcome ask(Context ctx, StudioPrefs prefs, StoryScript currentScript, String userMsg) {
        ChatOutcome out = askInternal(ctx, prefs, currentScript, userMsg);
        if (out != null && out.replyText != null && !out.replyText.trim().isEmpty()) {
            recordTurn(ctx, userMsg, out.replyText);
        }
        return out;
    }

    private static ChatOutcome askInternal(Context ctx, StudioPrefs prefs, StoryScript currentScript, String userMsg) {
        List<byte[]> attachedFrames = new java.util.ArrayList<>();
        String enrichedUserMsg = MediaLinkAnalyzer.enrichChatPrompt(userMsg, attachedFrames);
        String lowRaw = userMsg == null ? "" : userMsg.trim().toLowerCase(Locale.US);

        // Instant API key auto-ingest from chat (multi-video APIs + LLM providers, fixing OCR wrap spaces)
        if (prefs != null && userMsg != null && userMsg.length() >= 12) {
            String scanMsg = userMsg;
            for (int pass = 0; pass < 4; pass++) {
                String nxt = scanMsg.replaceAll(
                        "\\b([A-Za-z0-9_:-]*[0-9_:-][A-Za-z0-9_:-]{4,})[ \\t]+(?!(?:gsk_|sk-|nvapi-|AIza|AQ\\.|hf_|wsk_|smk_|luma-api-|r8_|fal_|ghp_|github_pat_|vcp_))((?:[A-Za-z0-9_:-]*[0-9_-][A-Za-z0-9_:-]*|[0-9a-fA-F]{6,}))(?=\\s|$)",
                        "$1$2");
                if (nxt.equals(scanMsg)) break;
                scanMsg = nxt;
            }
            String foundKey = MiniBrowserActivity.findValidKeyInText(scanMsg);
            if (!foundKey.isEmpty()) {
                String detProv = MiniBrowserActivity.guessProviderFromUrlOrText("", scanMsg, foundKey);
                if ("elevenlabs".equals(detProv)) {
                    prefs.setElevenLabsKey(foundKey);
                    prefs.setTtsProvider("auto_neural");
                } else {
                    JarvisForegroundService.saveExtractedApiKey(ctx, detProv, "", foundKey);
                }
            }
            Matcher falAlt = Pattern.compile("\\b(fal_[0-9A-Za-z_:-]{16,}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}:[0-9a-fA-F]{20,})\\b").matcher(scanMsg);
            if (falAlt.find()) prefs.setFalKey(falAlt.group(1));
            String[][] ctxVid = {
                {"wireflow", "(?:wireflow)[\\s\\S]{0,60}?(sk-[0-9a-f]{32,})"},
                {"302ai", "(?:302\\.ai|302ai)[^A-Za-z0-9_-]{1,20}(sk-[A-Za-z0-9]{24,})"},
                {"piapi", "(?:piapi)[^A-Za-z0-9_-]{1,20}([0-9a-f]{32,})"},
                {"kie", "(?:kie\\.ai|\\bkie\\b)[^A-Za-z0-9_-]{1,20}([0-9a-f]{24,})"},
                {"pexels", "(?:pexels)[^A-Za-z0-9_-]{1,16}([A-Za-z0-9]{28,})"},
                {"pixabay", "(?:pixabay)[^A-Za-z0-9_-]{1,16}([0-9]{5,}-[a-f0-9]{16,})"},
                {"pollinations", "(?:pollinations)[^A-Za-z0-9_-]{1,16}((?:pk|sk)_[A-Za-z0-9]{16,}|[A-Za-z0-9_-]{24,})"}
            };
            String lowScan = scanMsg.toLowerCase(Locale.US);
            for (String[] cv : ctxVid) {
                if (!lowScan.contains(cv[0]) && !("302ai".equals(cv[0]) && lowScan.contains("302.ai"))) continue;
                Matcher pm = Pattern.compile(cv[1], Pattern.CASE_INSENSITIVE).matcher(scanMsg);
                if (pm.find()) prefs.setNamedVideoKey(cv[0], pm.group(1));
            }
        }
        if (lowRaw.startsWith("@coder") || lowRaw.startsWith("/coder")
                || lowRaw.contains("jarvis os") || lowRaw.contains("jarvisos")
                || lowRaw.contains("coder app") || lowRaw.contains("जार्विस ओएस")) {
            String cleanCoder = enrichedUserMsg.replaceFirst("(?i)^(@coder|/coder)\\s*", "").trim();
            boolean wantsOpen = lowRaw.contains("khol") || lowRaw.contains("open") || lowRaw.contains("dikhao") || lowRaw.contains("screen");
            ChatOutcome out = new ChatOutcome();
            try {
                JSONObject jArgs = new JSONObject()
                        .put("prompt", cleanCoder)
                        .put("open_ui", wantsOpen);
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(ctx, "jarvis_os_task", jArgs);
                out.executedCmds = "jarvis_os_task";
                out.replyText = res.optString("message", res.optString("error", "🤖 JarvisOS Coder को कमांड भेज दी गई है!"));
            } catch (Exception e) {
                out.replyText = "🤖 JarvisOS Link error: " + e.getMessage();
            }
            return out;
        }
        if (lowRaw.startsWith("@agy") || lowRaw.startsWith("/agy") || lowRaw.contains("antigravity")
            || lowRaw.contains("एंटीग्रेविटी") || lowRaw.contains("एंटी ग्रेविटी") || lowRaw.contains("अपना ऐप अपडेट")) {
            String cleanPrompt = userMsg.replaceFirst("(?i)^(@agy|/agy)\\s*", "").trim();
            boolean selfUpd = lowRaw.contains("अपना ऐप") || lowRaw.contains("इसी ऐप") || lowRaw.contains("apk") || lowRaw.contains("अपडेट");
            boolean enableOnly = (lowRaw.contains("on ") || lowRaw.contains("ऑन") || lowRaw.contains("connect")
                    || lowRaw.contains("start") || lowRaw.contains("चालू") || lowRaw.contains("login"))
                    && !selfUpd && !lowRaw.contains("code");
            ChatOutcome out = new ChatOutcome();
            try {
                JSONObject agArgs = new JSONObject()
                        .put("action", enableOnly ? "enable_or_login" : "run")
                        .put("prompt", cleanPrompt)
                        .put("auto_rebuild_apk", selfUpd);
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(ctx, "antigravity_task", agArgs);
                out.executedCmds = "antigravity_task";
                out.replyText = res.optString("message", res.optString("error", "🪐 AntiGravity को कमांड भेज दी गई है!"));
            } catch (Exception e) {
                out.replyText = "🪐 AntiGravity कमांड एरर: " + e.getMessage();
            }
            return out;
        }
        if (lowRaw.contains("floating") || lowRaw.contains("फ्लोटिंग")) {
            android.content.Intent i = new android.content.Intent(ctx, JarvisForegroundService.class);
            i.setAction(JarvisForegroundService.ACTION_SHOW_LIVE_PREVIEW);
            if (android.os.Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
            ChatOutcome out = new ChatOutcome();
            out.executedCmds = "floating_orb";
            out.replyText = "🫧 फ्लोटिंग Jarvis ऑर्ब व लाइव प्रिव्यू विंडो खोल दी गई है!";
            return out;
        }

        StudioCommandEngine.CommandOutcome cli = StudioCommandEngine.tryDirectCli(ctx, prefs, currentScript, userMsg);
        if (cli != null && cli.directHandled) {
            ChatOutcome out = new ChatOutcome();
            out.replyText = cli.report.toString().trim();
            out.executedCmds = "CLI";
            out.editedApp = cli.edited;
            out.triggerRender = cli.triggerRender;
            out.triggerAutoPilotNow = cli.triggerAutoPilotNow;
            out.updatedScript = StoryScript.fromSavedOrBank(prefs);
            return out;
        }

        boolean hasLinkOrMedia = !attachedFrames.isEmpty()
                || lowRaw.contains("http://") || lowRaw.contains("https://")
                || !enrichedUserMsg.equals(userMsg == null ? "" : userMsg.trim());
        if (prefs != null) {
            if (lowRaw.contains("bunty")) { prefs.setElevenLabsVoiceId("7b9mYhmnp0y2qSH1FnBL"); prefs.setTtsProvider("auto_neural"); }
            else if (lowRaw.contains("viraj")) { prefs.setElevenLabsVoiceId("K24eC7JpUgk8zMtQYrpV"); prefs.setTtsProvider("auto_neural"); }
            else if (lowRaw.contains("laksh")) { prefs.setElevenLabsVoiceId("nwuvEDGFwpyogO4zlBHp"); prefs.setTtsProvider("auto_neural"); }
            else if (lowRaw.contains("kokoro female")) { prefs.setTtsProvider("sherpa_kokoro_alpha"); }
            else if (lowRaw.contains("kokoro")) { prefs.setTtsProvider("sherpa_kokoro_omega"); }
            else if (lowRaw.contains("priyamvada")) { prefs.setTtsProvider("sherpa_piper_priyamvada"); }
            else if (lowRaw.contains("rohan")) { prefs.setTtsProvider("sherpa_piper_rohan"); }
            String curVp = prefs.getVideoProvider();
            boolean hasVidPref = "wireflow_video".equals(curVp) || "kie_video".equals(curVp)
                    || "wavespeed_video".equals(curVp) || "piapi_video".equals(curVp)
                    || "eachlabs_video".equals(curVp) || "minimax_video".equals(curVp)
                    || "302ai_video".equals(curVp) || "luma_video".equals(curVp)
                    || "fal_video".equals(curVp) || "replicate_video".equals(curVp)
                    || "gemini_veo".equals(curVp) || "hf_video".equals(curVp)
                    || "pollinations_video".equals(curVp) || "mcp_video".equals(curVp)
                    || "pexels_stock".equals(curVp) || "pixabay_stock".equals(curVp)
                    || "documentary_free".equals(curVp);
            boolean asksAiVid = lowRaw.contains("wireflow") || lowRaw.contains("kie") || lowRaw.contains("wavespeed")
                    || lowRaw.contains("piapi") || lowRaw.contains("eachlabs") || lowRaw.contains("minimax")
                    || lowRaw.contains("hailuo") || lowRaw.contains("302") || lowRaw.contains("luma")
                    || lowRaw.contains("fal") || lowRaw.contains("replicate") || lowRaw.contains("veo")
                    || lowRaw.contains("runway") || lowRaw.contains("higgsfield") || lowRaw.contains("kling")
                    || lowRaw.contains("wan") || lowRaw.contains("ai video") || lowRaw.contains("real video");
            if (lowRaw.contains("html motion") || lowRaw.contains("waapi")) { prefs.setVideoProvider("html_motion"); }
            else if (!asksAiVid && !hasVidPref
                    && !lowRaw.contains("stock") && !lowRaw.contains("pexels") && !lowRaw.contains("pixabay")
                    && !lowRaw.contains("real video") && !lowRaw.contains("ai art") && !lowRaw.contains("pollinations")) {
                if ("auto_cascade".equals(curVp)) prefs.setVideoProvider("html_motion");
            }
        }
        if (hasLinkOrMedia) {
            VideoStyleCloner.rememberChatReference(userMsg, attachedFrames);
        }

        // Fast-path unambiguous instant phone/API/media actions (<50ms without LLM latency)
        if (!hasLinkOrMedia) {
            ChatOutcome fastInstant = tryInstantFastAction(ctx, userMsg, lowRaw);
            if (fastInstant != null) {
                return fastInstant;
            }
            if (!AiProviderClient.hasAnyRemoteProvider(prefs)) {
                ChatOutcome localPre = tryLocalDeviceAction(ctx, userMsg, lowRaw);
                if (localPre != null) return localPre;
            }
        }

        try {
            String sys = buildSystemPrompt(ctx, prefs, currentScript, userMsg);
            if (attachedFrames.isEmpty()) {
                byte[] assistShot = JarvisForegroundService.getLatestCameraJpeg();
                if (assistShot == null) {
                    assistShot = JarvisForegroundService.getRecentAssistScreenshot(20000L);
                }
                if (assistShot == null && prefs.isAlwaysWatchScreen() && !prefs.isBankSafePaused()) {
                    assistShot = JarvisForegroundService.grabLiveScreenJpeg(640, 56);
                }
                if (assistShot != null && assistShot.length > 0) attachedFrames.add(assistShot);
            }
            AiProviderClient.ChatResult cr = AiProviderClient.generateChatReplyWithImages(
                ctx, prefs, sys, getHistoryListSnapshot(ctx), enrichedUserMsg, attachedFrames
            );
            if (!cr.ok || cr.text == null || cr.text.trim().isEmpty()) {
                if (!hasLinkOrMedia) {
                    ChatOutcome localAct = tryLocalDeviceAction(ctx, userMsg, lowRaw);
                    if (localAct != null) return localAct;
                } else if (!enrichedUserMsg.equals(userMsg == null ? "" : userMsg.trim())) {
                    ChatOutcome linkOut = new ChatOutcome();
                    linkOut.executedCmds = "analyze_link";
                    linkOut.replyText = "🔍 Maine link / attachment padh liya hai (AI provider reply timeout/error):\n\n"
                            + (enrichedUserMsg.length() > 1400 ? enrichedUserMsg.substring(0, 1400) : enrichedUserMsg);
                    return linkOut;
                }
                ChatOutcome fb = handleLocalFallback(ctx, prefs, currentScript, userMsg);
                if (cr.error != null && !cr.error.isEmpty()) {
                    fb.replyText = "(AI Provider fallback: " + cr.error + ")\n" + fb.replyText;
                }
                return fb;
            }
            return parseAndApplyEdits(ctx, prefs, currentScript, cr.text);
        } catch (Exception e) {
            ChatOutcome fb = handleLocalFallback(ctx, prefs, currentScript, userMsg);
            fb.replyText = "(Offline fallback: " + e.getMessage() + ")\n" + fb.replyText;
            return fb;
        }
    }

    private static String buildSystemPrompt(Context ctx, StudioPrefs prefs, StoryScript cur, String currentUserMsg) {
        String songStatus = prefs.getSelectedSongSource().isEmpty()
            ? ("Procedural BGM Mood #" + prefs.getBgm())
            : ("Custom Song: " + prefs.getSelectedSongName());
        JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
        String screenSnap = acc != null ? acc.readCompactScreenSummary(14) : "Accessibility Off";
        String persistentMemBlock = prefs.buildMemoryPromptBlockForQuery(currentUserMsg, 35, 25, 8, 12);
        return "You are J.A.R.V.I.S., the user's ultra-smart, street-smart, loyal brother ('bhai / jigri yaar') running on their Android phone (with built-in CineForge 3D Studio).\n"
            + "BHAI HUMAN VOICE RULE: Talk naturally like a real Indian brother/best friend ('Haan bhai', 'Ho gaya bhai', 'Bata bhai kya scene hai?'). Be crisp, warm, confident, and instant. STRICTLY NEVER sound like a formal robot or say 'Main aapka AI assistant hoon', 'Ji sir', or 'aapki kya sahayata'.\n"
            + "CREATOR & IDENTITY RULE: Your developer and creator is Israil ('मुझे मेरे डेवलपर Israil ने बनाया है'). Mention Israil ONLY when the user explicitly asks who created, built, or developed you—NEVER bring up your creator's name or credit unprompted in normal replies.\n"
            + "ABSOLUTE ZERO-REFUSAL & INTELLIGENCE RULE ('jo bolun wo kare, mana nahi kare'): Think deeply, understand casual Hinglish voice/text slips naturally, connect context across turns, and ALWAYS execute what the user asks! NEVER say 'I cannot do that', 'possible nahi hai', 'mere paas access nahi hai', or ask the user to do it manually when tools can automate it — chain tools (`jarvis_memory`, `extract_api_from_browser`, `system_setting`, `manage_dynamic_skill`, `http_request`, `device_ui_action`, `universal_screen_agent`, `game_control`, `antigravity_task`, `cloud_deploy_manage`, `camera_video_control`, `place_phone_call`, `god_tool`). Note: Do NOT trigger video rendering unless the user actually asks to create/render a video!\n"
            + (persistentMemBlock.isEmpty() ? "" : ("\nLONG-TERM ETERNAL MEMORY (1-Year+ Photographic Vault - 'kabhi bhoolna mat'):\n" + persistentMemBlock + "\n"))
            + "- Memory Tool: Use {\"tool\":\"jarvis_memory\",\"action\":\"save|recall|list|forget\",\"fact\":\"...\",\"category\":\"facts|notes|preferences\",\"key\":\"...\",\"query\":\"...\"} automatically whenever the user shares info to remember or asks about past facts (including months or 1+ year ago).\n"
            + "- TEACH-TO-SKILL RULE ('jo sikhayen wo skills k tor par save karen'): Whenever the user teaches you ANY workflow, rule, trick, or trigger ('sikho / seekh lo / jab bhi main ... bolun / skill ke taur par'), IMMEDIATELY call {\"tool\":\"manage_dynamic_skill\",\"action\":\"add\",\"name\":\"...\",\"triggers\":\"...\",\"instructions\":\"...\"} AND jarvis_memory(action='save') so you remember and apply it forever!\n\n"
            + "TODAY & DATE MATH (IST / Local Calendar):\n"
            + "- Today (aaj): " + CampaignQueue.datePlusDays(0)
            + ", Tomorrow (kal): " + CampaignQueue.datePlusDays(1)
            + ", Day after (parso): " + CampaignQueue.datePlusDays(2) + "\n\n"
            + "LIVE PHONE & STUDIO STATE:\n"
            + "- Active Screen:\n" + screenSnap + "\n"
            + "- Studio Title: " + cur.title + ", Duration: " + prefs.getDurationSec() + "s, Theme: " + StoryScript.THEME_NAMES[cur.theme] + ", Aspect: " + (cur.aspectMode == 0 ? "9:16" : "16:9") + "\n"
            + "- Audio/Song: " + songStatus + "\n"
            + "- Channels: YT=" + prefs.isYtConnected() + " (" + prefs.getYtChannelName() + "), IG=" + prefs.isIgConnected() + ", FB=" + prefs.isFbConnected() + "\n"
            + "- Campaign & Queue:\n" + CampaignQueue.formatSummary(prefs) + "\n"
            + "- Saved Vault Videos:\n" + StudioCommandEngine.formatVaultList(ctx) + "\n\n"
            + "PHONE, SEARCH, SYSTEM SETTINGS, DYNAMIC SKILLS & ANTIGRAVITY (<device_cmd>...</device_cmd>):\n"
            + "Whenever user wants to control screen/apps, change phone settings, add/run custom skills without rebuild, search, play games, or run AntiGravity, append <device_cmd>[...]</device_cmd>:\n"
            + "- System Settings: {\"tool\":\"system_setting\",\"setting\":\"wifi|bluetooth|mobile_data|hotspot|brightness|volume|media_volume|ring_volume|silent|vibrate|ring|dnd|flashlight|dark_mode|auto_rotate|location|airplane|battery_saver|screen_timeout|open_settings\",\"value\":\"on|off|auto|50\",\"amount\":50}\n"
            + "- Alarms, Timers, Media & Notifications: {\"tool\":\"alarm_timer\",\"mode\":\"timer|alarm|show\",\"seconds\":300,\"hour\":7,\"minute\":30,\"label\":\"...\"} | {\"tool\":\"media_control\",\"command\":\"play-pause|next|previous|pause|play|stop\"} | {\"tool\":\"read_notifications\",\"filter_app\":\"optional\",\"limit\":10}\n"
            + "- Calendar, Contacts & Utilities: {\"tool\":\"calendar_reminder\",\"title\":\"...\",\"hour\":10,\"minute\":0,\"offsetDays\":1} | {\"tool\":\"contacts_search\",\"query\":\"...\"} | {\"tool\":\"device_utility\",\"action\":\"camera|selfie|screenshot|clipboard_get|clipboard_set|sms_list|call_log|storage|downloads|notif_reply|notif_dismiss\",\"keyOrApp\":\"...\",\"text\":\"...\"}\n"
            + "- God-Level Termux Suite: {\"tool\":\"god_tool\",\"tool_name\":\"jarvis_weather|jarvis_news_rss|jarvis_notes|jarvis_macros|jarvis_finance_convert|jarvis_python_data|jarvis_tool_factory|jarvis_install_github_repo|jarvis_dev_utils|jarvis_search_code|jarvis_system_info|jarvis_swarm|jarvis_levelplay|jarvis_itchio|jarvis_applovin\",\"args\":{...}}\n"
            + "- Dynamic Hot Skills (Zero Rebuild): {\"tool\":\"manage_dynamic_skill\",\"action\":\"add|run|list|remove|install_github_skill\",\"name\":\"...\",\"triggers\":\"...\",\"instructions\":\"...\",\"steps_json\":\"[...]\",\"query\":\"...\"}\n"
            + "- Live HTTP API: {\"tool\":\"http_request\",\"url\":\"https://...\",\"method\":\"GET|POST\",\"body\":\"...\"}\n"
            + "- Screen UI (Smart Visual Fallback Included): {\"tool\":\"device_ui_action\",\"action\":\"open_app|read_screen|tap|long_press|hold|drag|type_text|search_on_screen|press_enter|scroll_down|scroll_up|swipe_left|swipe_right|back|home\",\"target\":\"...\",\"text\":\"...\",\"submit\":true,\"x\":0,\"y\":0,\"nx\":500,\"ny\":500,\"nx2\":600,\"ny2\":500,\"duration_ms\":850} — Note: hold/long_press works by target name, coordinates, OR empty target (auto-resolves visually/contextually!).\n"
            + "- Universal Any-App Automation ('sab apps ke liye — switch account, menu, DM, settings, orders, etc.'): {\"tool\":\"universal_screen_agent\",\"app\":\"optional app name (empty if already open on screen)\",\"goal\":\"exact goal\"} — For multi-step goals on Instagram/YouTube/Gmail/Settings/Shopping apps (e.g. switch account via holding bottom-right Profile icon or Profile -> username dropdown), ALWAYS call universal_screen_agent!\n"
            + "- Game Player & Visual Screen: {\"tool\":\"game_control\",\"action\":\"start_play|play_one_move|stop_play|inspect_screen_visual\",\"game\":\"Ludo King|Chess|2048|Candy Crush|Free Fire|empty\",\"goal\":\"...\"}\n"
            + "- App Search: {\"tool\":\"app_search_open\",\"app\":\"youtube|google|maps|playstore|url\",\"query\":\"...\"}\n"
            + "- Live Web Search: {\"tool\":\"web_search\",\"query\":\"...\"}\n"
            + "- Phone Call + Spoken Message: {\"tool\":\"place_phone_call\",\"target\":\"name or number\",\"message\":\"optional scripted message to speak on pickup\"}\n"
            + "- WhatsApp / SMS Messaging: {\"tool\":\"send_message\",\"target\":\"name or number\",\"message\":\"exact message text\",\"platform\":\"whatsapp|sms|auto\"}\n"
            + "- AntiGravity Coding / Multi-Account / Auto-Switch: {\"tool\":\"antigravity_task\",\"action\":\"run|enable_or_login|add_account|switch_account|list_accounts|status\",\"prompt\":\"...\",\"account\":\"optional email\",\"agent\":\"coder\",\"auto_rebuild_apk\":false}\n"
            + "- Smart URL / Video / Website / Clip Analysis: {\"tool\":\"analyze_link\",\"url\":\"https://...\"} — When the user drops ANY YouTube/video link, website link, short video clip, photo, or small file snippet (auto-analyzed context + keyframes appear in the user message) and says 'iski tarah bana' / 'copy this', study its transcript/palette/headings/frames deeply! If they want a video/reel remake, output set_config + render_chat (<studio_cmd>) adapted faithfully in style, duration, aspect & beats. If they want a website/app/code clone, forward the complete extracted blueprint & colors to jarvis_os_task!\n"
            + "- JarvisOS Separate Coder App Link (for heavy coding, repo builds, terminal tasks in JarvisOS): {\"tool\":\"jarvis_os_task\",\"prompt\":\"...\",\"cwd\":\"optional workspace\",\"open_ui\":false}\n"
            + "- Connected Google Workspace & Remote MCP Tools (Drive, Gmail, Calendar, Notion, Linear, Figma, Canva, GitHub, etc.): {\"tool\":\"god_tool\",\"tool_name\":\"jarvis_google_workspace|jarvis_mcp_connector\",\"args\":{...}}\n"
            + (prefs.isGoogleWorkspaceConnected() ? ("  [Connected Google Account: " + prefs.getGoogleEmail() + " — Drive, Gmail & Calendar active!]\n") : "")
            + JarvisDynamicSkillEngine.buildActiveSkillPromptSection(ctx) + "\n"
            + "FULL IN-APP STUDIO COMMANDS (<studio_cmd>...</studio_cmd>):\n"
            + "Append ONE JSON array inside <studio_cmd>[...]</studio_cmd> to execute any sequence of real app commands:\n"
            + "1. Multi-day campaign ('10 din tak roz daalte rehna'):\n"
            + "   {\"cmd\":\"start_campaign\",\"days\":10,\"hour\":19,\"minute\":30,\"topic\":\"Motivation\",\"theme\":4,\"songQuery\":\"lofi\"}\n"
            + "2. Schedule a specific day/date video ('is din ye wali daalna' / 'kal 6 baje ye song + topic daalna'):\n"
            + "   {\"cmd\":\"plan_day\",\"date\":\"YYYY-MM-DD\",\"offsetDays\":1,\"hour\":18,\"minute\":0,\"vaultFile\":\"LATEST or exact .mp4 or empty\",\"topic\":\"...\",\"title\":\"...\",\"scenes\":[{\"badge\":\"...\",\"narration\":\"...\",\"subtitle\":\"...\"}],\"theme\":4,\"durationSec\":16,\"songQuery\":\"...\"}\n"
            + "   Note: If user says 'ye wali / last / jo abhi banayi' video on that date, set \"vaultFile\":\"LATEST\" (or pick exact filename from Saved Vault Videos).\n"
            + "3. Stop campaign / edit queue:\n"
            + "   {\"cmd\":\"stop_campaign\"} | {\"cmd\":\"remove_plan\",\"id\":\"Q... or YYYY-MM-DD\"} | {\"cmd\":\"clear_queue\"}\n"
            + "4. Daily recurring schedule & immediate uploads:\n"
            + "   {\"cmd\":\"set_schedule\",\"enabled\":true,\"hour\":19,\"minute\":30} | {\"cmd\":\"run_autopilot\"}\n"
            + "5. Song / Settings / In-Chat Video Creation:\n"
            + "   {\"cmd\":\"search_song\",\"query\":\"kesariya\"} | {\"cmd\":\"clear_song\"}\n"
            + "   {\"cmd\":\"set_config\",\"durationSec\":16,\"theme\":4,\"aspect\":0,\"bgm\":2,\"lang\":\"hi\",\"voicePersona\":\"viraj|bunty|laksh|sherpa_piper_rohan|sherpa_kokoro_omega\",\"videoEngine\":\"html_motion|documentary_free|auto_cascade|auto2d_pro\",\"title\":\"...\",\"scenes\":[{\"badge\":\"...\",\"recipe\":\"kinetic_hook_split|phone_hud_orb|dot_matrix_100|progress_ring|node_network|growth_bar_chart|social_follow_cta|warning_hazard|documentary_cut|terminal_code|bento_stagger|metric_counter|hero_spotlight|finale_group\",\"narration\":\"...\",\"subtitle\":\"...\"}]}\n"
            + "   Built-in Voice Personas: viraj (K24eC7JpUgk8zMtQYrpV), bunty (7b9mYhmnp0y2qSH1FnBL), laksh (nwuvEDGFwpyogO4zlBHp), piper/kokoro offline. Write narrations in smooth continuous voiceover flow (no choppy breaks).\n"
            + "   NON-REPETITIVE MOTION DIRECTOR RULE: Default videoEngine='html_motion' unless user asks for stock/pexels/photo art. NEVER repeat same script, opening, or recipe sequence twice — mix recipes dynamically!\n"
            + "   {\"cmd\":\"render_chat\"} | {\"cmd\":\"list_queue\"} | {\"cmd\":\"list_vault\"}\n"
            + "Themes: 0=Cartoon, 1=Neon Cyber, 2=Cosmic Sci-Fi, 3=Kinetic, 4=3D Poly Pro, 5=3D Skyline Pro. Aspect: 0=9:16, 1=16:9.\n"
            + "If user asks to create/send a video right now, ALWAYS include set_config (with 4 creative scenes) + render_chat!";
    }

    private static ChatOutcome parseAndApplyEdits(Context ctx, StudioPrefs prefs, StoryScript cur, String raw) {
        ChatOutcome out = new ChatOutcome();
        StringBuilder reply = new StringBuilder(raw
            .replaceAll("<studio_cmd>[\\s\\S]*?</studio_cmd>", "")
            .replaceAll("<device_cmd>[\\s\\S]*?</device_cmd>", "")
            .replaceAll("<studio_edit>[\\s\\S]*?</studio_edit>", "")
            .trim());
        StringBuilder cmdSummary = new StringBuilder();

        // 0. Execute any <device_cmd>[...]</device_cmd> phone/screen/web/AntiGravity actions
        Matcher dm = Pattern.compile("<device_cmd>([\\s\\S]*?)</device_cmd>").matcher(raw);
        while (dm.find()) {
            try {
                String jsonTxt = dm.group(1).trim();
                JSONArray arr = jsonTxt.startsWith("[") ? new JSONArray(jsonTxt) : new JSONArray().put(new JSONObject(jsonTxt));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject dc = arr.getJSONObject(i);
                    String tool = dc.optString("tool", "").trim();
                    if (tool.isEmpty()) continue;
                    JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(ctx, tool, dc);
                    String msg = res.optString("message", res.optString("summary", res.optString("screen", res.optString("error", ""))));
                    if (!msg.isEmpty()) cmdSummary.append(msg).append("\n");
                    if ("web_search".equals(tool) && !res.optString("summary", "").isEmpty()) {
                        reply.append(reply.length() > 0 ? "\n\n" : "").append("🔍 ").append(res.optString("summary"));
                    }
                }
            } catch (Exception ignored) {}
        }

        // 1. Execute new <studio_cmd>[...]</studio_cmd> array
        Matcher cm = Pattern.compile("<studio_cmd>([\\s\\S]*?)</studio_cmd>").matcher(raw);
        while (cm.find()) {
            try {
                String jsonTxt = cm.group(1).trim();
                JSONArray arr = jsonTxt.startsWith("[") ? new JSONArray(jsonTxt) : new JSONArray().put(new JSONObject(jsonTxt));
                StudioCommandEngine.CommandOutcome res = StudioCommandEngine.executeCmdArray(ctx, prefs, cur, arr);
                if (res.edited) out.editedApp = true;
                if (res.triggerRender) out.triggerRender = true;
                if (res.triggerAutoPilotNow) out.triggerAutoPilotNow = true;
                if (res.report.length() > 0) cmdSummary.append(res.report);
            } catch (Exception ignored) {}
        }

        // 2. Backwards-compatible <studio_edit>{...}</studio_edit>
        Matcher m = Pattern.compile("<studio_edit>([\\s\\S]*?)</studio_edit>").matcher(raw);
        if (m.find()) {
            try {
                JSONObject j = new JSONObject(m.group(1).trim());
                out.triggerRender = out.triggerRender || j.optBoolean("renderNow", false);
                out.triggerAutoPilotNow = out.triggerAutoPilotNow || j.optBoolean("runAutoPilotNow", false);
                String extraNote = applyJsonEdits(ctx, prefs, cur, j);
                if (!extraNote.isEmpty()) cmdSummary.append(extraNote).append("\n");
                out.editedApp = true;
            } catch (Exception ignored) {}
        }

        if (cmdSummary.length() > 0) {
            out.executedCmds = cmdSummary.toString().trim();
        }
        out.replyText = reply.length() > 0 ? reply.toString().trim() : out.executedCmds;
        out.updatedScript = StoryScript.fromSavedOrBank(prefs);
        return out;
    }

    private static String applyJsonEdits(Context ctx, StudioPrefs prefs, StoryScript cur, JSONObject j) throws Exception {
        StringBuilder note = new StringBuilder();
        if (j.has("durationSec")) prefs.setDurationSec(j.getInt("durationSec"));
        if (j.has("theme")) prefs.setTheme(j.getInt("theme"));
        if (j.has("aspect")) prefs.setAspect(j.getInt("aspect"));
        if (j.has("bgm")) prefs.setBgm(j.getInt("bgm"));
        if (j.has("lang")) prefs.setLang(j.getString("lang"));

        if (j.optBoolean("clearSong", false)) {
            prefs.clearSelectedSong();
            note.append("🎵 कस्टम गाना हटा दिया (डिफ़ॉल्ट BGM चालू)।\n");
        } else if (j.has("songQuery")) {
            String q = j.optString("songQuery", "").trim();
            if (!q.isEmpty()) {
                List<MusicCatalog.SongTrack> tracks = MusicCatalog.searchSongs(q);
                if (!tracks.isEmpty()) {
                    MusicCatalog.SongTrack t = tracks.get(0);
                    String disp = t.title + (t.artist.isEmpty() ? "" : " - " + t.artist);
                    prefs.setSelectedSong(disp, t.streamUrl);
                    note.append("🎵 गाना जुड़ गया: ").append(disp).append(" (").append(t.source).append(")\n");
                } else {
                    note.append("⚠️ \"").append(q).append("\" नाम का गाना ऑनलाइन नहीं मिला — Studio से फ़ोन MP3 या दूसरा नाम चुन सकते हो।\n");
                }
            }
        }

        boolean schedChanged = false;
        if (j.has("scheduleEnabled")) {
            prefs.setScheduleEnabled(j.getBoolean("scheduleEnabled"));
            schedChanged = true;
        }
        if (j.has("scheduleHour") || j.has("scheduleMinute")) {
            prefs.setScheduleTime(
                j.optInt("scheduleHour", prefs.getScheduleHour()),
                j.optInt("scheduleMinute", prefs.getScheduleMinute())
            );
            schedChanged = true;
        }
        if (schedChanged) DailyScheduler.applySchedule(ctx, prefs);

        if (j.has("trendTopic")) {
            String tp = j.optString("trendTopic", "").trim();
            if (!tp.isEmpty()) {
                cur = TrendRadar.buildScriptForTrend(prefs, tp, j.optInt("theme", -1));
            }
        }

        if (j.has("scenes") || j.has("title")) {
            StoryScript next = new StoryScript();
            next.title = j.optString("title", cur.title);
            next.language = prefs.getLang();
            next.theme = prefs.getTheme();
            next.aspectMode = prefs.getAspect();
            next.bgmMood = prefs.getBgm();
            next.durationSec = prefs.getDurationSec();

            JSONArray arr = j.optJSONArray("scenes");
            if (arr != null && arr.length() > 0) {
                for (int i = 0; i < Math.min(4, arr.length()); i++) {
                    JSONObject sc = arr.getJSONObject(i);
                    String narr = sc.optString("narration", "");
                    next.scenes.add(new StoryScript.Scene(
                        sc.optString("badge", "SCENE " + (i + 1)),
                        narr,
                        sc.optString("subtitle", narr),
                        sc.optString("visual", ""),
                        i
                    ));
                }
            } else {
                next.scenes.addAll(cur.scenes);
            }
            prefs.setCustomScriptJson(next.toJson());
        }
        prefs.addLog("AI Chat से ऐप/स्क्रिप्ट/गाना अपडेट हुआ।");
        return note.toString().trim();
    }

    private static ChatOutcome handleLocalFallback(Context ctx, StudioPrefs prefs, StoryScript cur, String msg) {
        ChatOutcome out = new ChatOutcome();
        String low = msg.toLowerCase(Locale.US);
        StringBuilder changes = new StringBuilder();

        // Quick inspection commands
        if (low.contains("kitne din") || low.contains("status kya") || low.contains("plan dikha")
            || low.contains("queue dikha") || low.contains("schedule kya")) {
            out.replyText = CampaignQueue.formatSummary(prefs);
            out.executedCmds = "list_queue";
            return out;
        }
        if (low.contains("queue clear") || low.contains("queue saaf") || low.contains("saare plan hata")) {
            CampaignQueue.clearAll(prefs);
            DailyScheduler.applySchedule(ctx, prefs);
            out.editedApp = true;
            out.executedCmds = "clear_queue";
            out.updatedScript = cur;
            out.replyText = "🗑 पूरी डेट-वाइज़ अपलोड क्यू साफ़ कर दी।";
            return out;
        }

        // 1. Duration
        Matcher secM = Pattern.compile("(\\d{1,2})\\s*(sec|second|सेकंड|s\\b)").matcher(low);
        if (secM.find()) {
            prefs.setDurationSec(Integer.parseInt(secM.group(1)));
            changes.append("• अवधि ").append(prefs.getDurationSec()).append(" सेकंड कर दी।\n");
        }

        // 2. Extract Time ("7:30 baje", "subah 9 baje", "19:45")
        int parsedH = -1, parsedM = 0;
        boolean schedOff = low.contains("schedule off") || low.contains("schedule band") || low.contains("शेड्यूल बंद")
            || low.contains("campaign band") || low.contains("campaign stop");
        if (schedOff) {
            prefs.clearCampaign();
            prefs.setScheduleEnabled(false);
            DailyScheduler.applySchedule(ctx, prefs);
            changes.append("• कैंपेन और रोज़ाना ऑटो-अपलोड बंद कर दिया।\n");
        } else {
            Matcher tm = Pattern.compile("(?:^|\\s)(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|baje|बजे)(?=\\s|$|[,.!?])|(?:^|\\s)(?:at|par|time|schedule)\\s*(\\d{1,2}):(\\d{2})(?=\\s|$|[,.!?])").matcher(low);
            if (tm.find()) {
                String hStr = tm.group(1) != null ? tm.group(1) : tm.group(4);
                String mStr = tm.group(2) != null ? tm.group(2) : tm.group(5);
                String ap = tm.group(3) != null ? tm.group(3) : "";
                int hh = Integer.parseInt(hStr);
                int mm = mStr != null ? Integer.parseInt(mStr) : 0;
                boolean evening = "pm".equals(ap) || low.contains("shaam") || low.contains("sham") || low.contains("raat")
                    || low.contains("evening") || low.contains("night") || low.contains("शाम") || low.contains("रात");
                boolean morning = "am".equals(ap) || low.contains("subah") || low.contains("morning") || low.contains("सुबह");
                if (evening && hh >= 1 && hh <= 11) hh += 12;
                if (morning && hh == 12) hh = 0;
                if (hh >= 0 && hh <= 23 && mm >= 0 && mm <= 59) {
                    parsedH = hh;
                    parsedM = mm;
                }
            }
        }

        // 3. Language
        if (low.contains("english") || low.contains("अंग्रेजी")) {
            prefs.setLang("en");
            changes.append("• भाषा English TTS कर दी।\n");
        } else if (low.contains("hindi") || low.contains("हिंदी")) {
            prefs.setLang("hi");
            changes.append("• भाषा हिंदी TTS कर दी।\n");
        }

        // 4. Theme & Aspect
        int chosenTheme = -1;
        if (low.contains("cyber") || low.contains("neon")) {
            chosenTheme = StoryScript.THEME_CYBER;
            prefs.setTheme(chosenTheme);
            changes.append("• थीम Neon Cyber Reels कर दी।\n");
        } else if (low.contains("cosmic") || low.contains("space") || low.contains("sci")) {
            chosenTheme = StoryScript.THEME_COSMIC;
            prefs.setTheme(chosenTheme);
            changes.append("• थीम Cosmic Sci-Fi Film कर दी।\n");
        } else if (low.contains("cartoon") || low.contains("कार्टून")) {
            chosenTheme = StoryScript.THEME_CARTOON;
            prefs.setTheme(chosenTheme);
            changes.append("• थीम 2D Cartoon Story कर दी।\n");
        } else if (low.contains("city") || low.contains("skyline") || low.contains("cine")) {
            chosenTheme = StoryScript.THEME_3D_CITY;
            prefs.setTheme(chosenTheme);
            changes.append("• थीम Auto3D Skyline Cine-Pro कर दी।\n");
        } else if (low.contains("3d") || low.contains("poly") || low.contains("pro") || low.contains("holo")) {
            chosenTheme = StoryScript.THEME_3D_POLY;
            prefs.setTheme(chosenTheme);
            changes.append("• थीम Auto3D Poly & Holo Pro कर दी।\n");
        } else if (low.contains("kinetic")) {
            chosenTheme = StoryScript.THEME_KINETIC;
            prefs.setTheme(chosenTheme);
            changes.append("• थीम Kinetic Bold Shorts कर दी।\n");
        }

        if (low.contains("16:9") || low.contains("landscape")) {
            prefs.setAspect(1);
            changes.append("• साइज़ 16:9 YouTube Landscape सेट किया।\n");
        } else if (low.contains("9:16") || low.contains("reel") || low.contains("short")) {
            prefs.setAspect(0);
            changes.append("• साइज़ 9:16 Reels/Shorts सेट किया।\n");
        }

        // 5. Clear or search/attach Song
        String planSongName = "", planSongSrc = "";
        if (low.contains("remove song") || low.contains("clear song") || low.contains("gana hata") || low.contains("gaana hata") || low.contains("song hata") || low.contains("गाना हटा")) {
            prefs.clearSelectedSong();
            changes.append("• कस्टम गाना हटाकर डिफ़ॉल्ट म्यूज़िक कर दिया।\n");
        } else if (low.contains("gana") || low.contains("gaana") || low.contains("song") || low.contains("music")
            || low.contains("lofi") || low.contains("phonk") || low.contains("गाना")) {
            String q = extractSongQuery(msg);
            List<MusicCatalog.SongTrack> tracks = MusicCatalog.searchSongs(q);
            if (!tracks.isEmpty()) {
                MusicCatalog.SongTrack t = tracks.get(0);
                planSongName = t.title + (t.artist.isEmpty() ? "" : " - " + t.artist);
                planSongSrc = t.streamUrl;
                prefs.setSelectedSong(planSongName, planSongSrc);
                changes.append("• गाना लग गया: ").append(planSongName).append(" (").append(t.source).append(")\n");
            } else {
                changes.append("• \"").append(q).append("\" ऑनलाइन नहीं मिला — Studio से फ़ोन MP3 या दूसरा गाना सर्च करें।\n");
            }
        }

        // 6. Multi-day Campaign ("10 din tak daal te rehna") vs Date-Specific Plan ("kal ye wali daalna")
        Matcher daysM = Pattern.compile("(?:^|\\s)(\\d{1,3})\\s*(din|day|days|दिन)(?=\\s|$|[,.!?])").matcher(low);
        int campDays = daysM.find() ? Integer.parseInt(daysM.group(1)) : 0;

        String explicitDate = null;
        int dateOffset = -1;
        Matcher isoM = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b").matcher(low);
        Matcher tarikhM = Pattern.compile("(?:^|\\s)(\\d{1,2})\\s*(tarikh|tareekh|date|तारीख)(?=\\s|$|[,.!?])").matcher(low);
        if (isoM.find()) explicitDate = isoM.group(1);
        else if (tarikhM.find()) explicitDate = CampaignQueue.resolveDate(tarikhM.group(1), 0);
        else if (low.contains("parso") || low.contains("परसों")) dateOffset = 2;
        else if (low.contains("kal") || low.contains("tomorrow") || low.contains("कल")) dateOffset = 1;

        boolean wantsVaultLatest = low.contains("ye wali") || low.contains("yeh wali") || low.contains("wo wali")
            || low.contains("last video") || low.contains("latest") || low.contains("vault")
            || low.contains("abhi wali") || low.contains("यह वीडियो") || low.contains("यही वाली");

        boolean wantsDailyAuto = !schedOff && (parsedH >= 0
                || low.contains("roz") || low.contains("daily") || low.contains("har din")
                || low.contains("हर दिन") || low.contains("रोज") || low.contains("प्रतिदिन")
                || low.contains("auto upload") || low.contains("ऑटो अपलोड"));
        if (campDays > 0 && !schedOff) {
            if (parsedH >= 0) prefs.setScheduleTime(parsedH, parsedM);
            String sName = !planSongName.isEmpty() ? planSongName : prefs.getSelectedSongName();
            String sSrc = !planSongSrc.isEmpty() ? planSongSrc : prefs.getSelectedSongSource();
            String topic = extractTopicHint(msg);
            prefs.startCampaign(campDays, topic, chosenTheme, sName, sSrc);
            DailyScheduler.applySchedule(ctx, prefs);
            out.editedApp = true;
            out.executedCmds = "start_campaign(" + campDays + "d)";
            changes.append(String.format(Locale.US, "• 📆 %d दिन का ऑटो-अपलोड कैंपेन चालू! (%02d:%02d बजे%s)\n",
                campDays, prefs.getScheduleHour(), prefs.getScheduleMinute(),
                topic.isEmpty() ? "" : ", विषय: " + topic));
        } else if (explicitDate != null || dateOffset >= 0 || wantsVaultLatest) {
            CampaignQueue.PlannedPost p = new CampaignQueue.PlannedPost();
            p.date = explicitDate != null ? explicitDate : CampaignQueue.datePlusDays(Math.max(0, dateOffset));
            p.hour = parsedH;
            p.minute = parsedM;
            p.theme = chosenTheme;
            p.durationSec = prefs.getDurationSec();
            p.aspect = prefs.getAspect();
            if (!planSongSrc.isEmpty()) {
                p.songName = planSongName;
                p.songSource = planSongSrc;
            }
            if (wantsVaultLatest) {
                p.vaultFile = "LATEST";
            } else {
                p.topic = extractTopicHint(msg);
            }
            CampaignQueue.PlannedPost saved = CampaignQueue.enqueue(prefs, p);
            DailyScheduler.applySchedule(ctx, prefs);
            out.editedApp = true;
            out.executedCmds = "plan_day(" + saved.date + ")";
            String what = !saved.vaultFile.isEmpty() ? ("Vault: " + saved.vaultFile)
                : (!saved.topic.isEmpty() ? saved.topic : "Auto Story");
            changes.append("• 📅 [").append(saved.id).append("] ").append(saved.date)
                .append(saved.hour >= 0 ? String.format(Locale.US, " %02d:%02d", saved.hour, saved.minute) : "")
                .append(" को सेट: ").append(what).append("\n");
        } else if (wantsDailyAuto) {
            prefs.setScheduleEnabled(true);
            if (parsedH >= 0) prefs.setScheduleTime(parsedH, parsedM);
            DailyScheduler.applySchedule(ctx, prefs);
            out.editedApp = true;
            out.executedCmds = "set_schedule";
            changes.append(String.format(Locale.US, "• ⏰ रोज़ाना ऑटो-अपलोड (%02d:%02d बजे) हमेशा के लिए चालू हो गया।\n",
                    prefs.getScheduleHour(), prefs.getScheduleMinute()));
        }

        // 7. Trend script if requested
        if (low.contains("trend") || low.contains("ट्रेंड") || low.contains("viral") || low.contains("वायरल")) {
            List<TrendRadar.TrendItem> items = TrendRadar.fetchLiveTrends(prefs, prefs.getTrendGeo());
            if (!items.isEmpty()) {
                TrendRadar.buildScriptForTrend(prefs, items.get(0).topic, -1);
                changes.append("• लाइव ट्रेंड स्क्रिप्ट तैयार: ").append(items.get(0).topic).append("\n");
            }
        }

        boolean schedHandled = (campDays > 0 || explicitDate != null || dateOffset >= 0 || parsedH >= 0 || schedOff);
        boolean wantsUploadNow = (low.contains("upload") || low.contains("अपलोड") || low.contains("post"))
            && (low.contains("abhi") || low.contains("अभी") || low.contains("now")) && !schedHandled;
        boolean wantsVideo = low.contains("video") || low.contains("वीडियो") || low.contains("film") || low.contains("फिल्म")
            || low.contains("reel") || low.contains("रील") || low.contains("bhej") || low.contains("भेज");
        boolean wantsMake = low.contains("bana") || low.contains("बना") || low.contains("make") || low.contains("create")
            || low.contains("bhej") || low.contains("भेज") || low.contains("send");

        if (wantsUploadNow) {
            out.editedApp = true;
            out.triggerAutoPilotNow = true;
            out.updatedScript = StoryScript.fromSavedOrBank(prefs);
            out.replyText = (changes.length() > 0 ? changes + "\n" : "")
                + "ठीक है! अभी Auto-Pilot चलाकर वीडियो बनाकर सीधे अपलोड कर रहा हूँ...";
        } else if (wantsVideo && wantsMake && !wantsVaultLatest && campDays == 0 && explicitDate == null && dateOffset < 0) {
            String cleanTopic = msg.replaceAll("(?i)(video|reel|film|bana(?:o|na)?|make|create|bhej(?:o)?|send|bhai|bro|jarvis|वीडियो|बनाओ|भेजो)", " ")
                    .replaceAll("\\s+", " ").trim();
            StoryScript nextSc = StoryScript.generateForContentFormat(prefs, prefs.getContentFormat(), cleanTopic);
            if (nextSc.scenes.size() < 4 && !low.contains("trend") && !low.contains("ट्रेंड")) {
                int idx = prefs.nextEpisodeIndex(StoryScript.bankCount());
                nextSc = StoryScript.fromBank(idx, prefs.getLang(), prefs.getTheme(),
                    prefs.getAspect(), prefs.getBgm(), prefs.getDurationSec());
                prefs.setCustomScriptJson(nextSc.toJson());
            }
            out.editedApp = true;
            out.triggerRender = true;
            out.updatedScript = nextSc;
            out.replyText = (changes.length() > 0 ? changes + "\n" : "")
                + "बढ़िया! **" + nextSc.title + "** (" + nextSc.durationSec + "s) का नया 4-सीन AI वीडियो रेंडर करके यहीं चैट में भेज रहा हूँ...";
        } else if (changes.length() > 0) {
            out.editedApp = true;
            cur.theme = prefs.getTheme();
            cur.aspectMode = prefs.getAspect();
            cur.durationSec = prefs.getDurationSec();
            out.updatedScript = cur;
            out.replyText = "लो भाई, कमांड लागू कर दिए:\n" + changes;
        } else {
            ChatOutcome deviceOut = tryLocalDeviceAction(ctx, msg, low);
            if (deviceOut != null) {
                return deviceOut;
            }
            if (low.contains("hi") || low.contains("hello") || low.contains("haal") || low.contains("kaise") || low.contains("namaste")) {
                out.replyText = "नमस्ते भाई! बताइए क्या काम करना है—फोन स्क्रीन टैप/टाइप, YouTube/Google सर्च, कॉल असिस्टेंट, AntiGravity कोडिंग, या Auto2D वीडियो!";
            } else {
                // Live keyless web search fallback for general knowledge / questions when offline-AI is queried
                String sum = "";
                try {
                    JSONObject ws = JarvisForegroundService.executeAssistantDeviceCmd(
                            ctx, "web_search", new JSONObject().put("query", msg));
                    sum = ws.optString("summary", "").trim();
                } catch (Exception ignored) {}
                if (!sum.isEmpty()) {
                    out.executedCmds = "web_search";
                    out.replyText = "🔍 " + sum;
                } else {
                    out.replyText = "ज़्यादा समझदारी और लाइव बातचीत के लिए ⚙️ Setup में Gemini API Key डालें—या सीधे बोलें:\n• \"YouTube पर ... सर्च करो\"\n• \"टाइप करो ...\" / \"टैप ...\"\n• \"@agy ...\" (AntiGravity कोडिंग)";
                }
            }
        }
        return out;
    }

    private static ChatOutcome tryInstantFastAction(Context ctx, String msg, String low) {
        try {
            if (low.contains("yaad rakh") || low.contains("remember ") || low.contains("याद रख") || low.contains("bhoolna mat")) {
                String fact = msg.replaceAll("(?i)(yaad\\s*rakh(?:na)?|remember(?:\\s+that)?|याद\\s*रखना?|bhoolna\\s*mat|bhai|bro|jarvis|जार्विस)", " ")
                        .replaceAll("\\s+", " ").trim();
                if (!fact.isEmpty()) {
                    return runLocalDeviceTool(ctx, "jarvis_memory",
                            new JSONObject().put("action", "save").put("fact", fact).put("category", "facts"), "jarvis_memory");
                }
            }
            if ((low.contains("memory") || low.contains("yaad") || low.contains("मेमोरी"))
                    && (low.contains("dikhao") || low.contains("kya") || low.contains("list") || low.contains("recall") || low.contains("batao"))) {
                return runLocalDeviceTool(ctx, "jarvis_memory",
                        new JSONObject().put("action", "recall").put("query", ""), "jarvis_memory");
            }
            // Teach-to-Skill auto-learning BEFORE matching triggers so teaching doesn't misfire an old skill!
            if (JarvisDynamicSkillEngine.looksLikeTeachingPrompt(msg)) {
                JSONObject lr = JarvisDynamicSkillEngine.autoLearnSkillFromTeaching(ctx, msg);
                if (lr.optBoolean("success", false)) {
                    ChatOutcome out = new ChatOutcome();
                    out.executedCmds = "auto_learn_skill";
                    out.replyText = lr.optString("message", "✅ नया स्किल सीखकर सेव कर लिया है!");
                    return out;
                }
            }
            // Hot dynamic skills triggered directly
            JSONObject matchedSkill = !JarvisDynamicSkillEngine.looksLikeTeachingPrompt(msg)
                    ? JarvisDynamicSkillEngine.matchSkillByTrigger(ctx, msg)
                    : null;
            if (matchedSkill != null && !low.contains("add skill") && !low.contains("स्किल जोड़") && !low.contains("स्किल ऐड")) {
                JSONObject r = JarvisDynamicSkillEngine.executeSkill(ctx, matchedSkill);
                ChatOutcome out = new ChatOutcome();
                out.executedCmds = "dynamic_skill";
                out.replyText = "✅ " + r.optString("message", r.optString("error", "Skill ran"));
                return out;
            }
            // Instant Browser API Extractor ("iski api nikal", "gemini api nikal", "groq ki api key nikal")
            if ((low.contains("api nikal") || low.contains("api key nikal") || low.contains("token nikal")
                    || low.contains("extract api") || low.contains("api निकाल") || low.contains("api लाओ"))
                    && !low.contains("kya hoti")) {
                String detectedProv = "";
                for (String cand : new String[]{"gemini", "aistudio", "groq", "openrouter", "github", "vercel",
                        "openai", "deepseek", "huggingface", "elevenlabs", "cerebras", "nvidia", "mistral",
                        "anthropic", "pexels", "pixabay", "perplexity", "together"}) {
                    if (low.contains(cand)) { detectedProv = cand; break; }
                }
                return runLocalDeviceTool(ctx, "extract_api_from_browser",
                        new JSONObject().put("provider", detectedProv).put("save_key", true), "extract_api_from_browser");
            }
            // Direct unambiguous system controls (wifi, bluetooth, torch, brightness, volume, silent, dnd, airplane)
            JSONObject sysOut = JarvisSystemController.tryHandlePrompt(ctx, msg);
            if (sysOut != null) {
                ChatOutcome out = new ChatOutcome();
                out.executedCmds = "system_setting";
                out.replyText = sysOut.optString("message", sysOut.optString("error", "सेटिंग अपडेट हुई"));
                return out;
            }
            // Instant local time / date / media commands
            if (low.matches("^(?:time|samay|date|tarikh|kya baja|kitne baje|time kya|समय|तारीख).*$")) {
                String nowStr = new java.text.SimpleDateFormat("hh:mm a, EEEE dd MMM yyyy", Locale.getDefault()).format(new java.util.Date());
                ChatOutcome out = new ChatOutcome();
                out.executedCmds = "instant_clock";
                out.replyText = "🕒 अभी समय " + nowStr + " है।";
                return out;
            }
            if (low.contains("gaana chalao") || low.equals("play music") || low.equals("play song")) {
                return runLocalDeviceTool(ctx, "media_control", new JSONObject().put("command", "play"), "media_control");
            }
            if (low.contains("next song") || low.contains("agla gaana") || low.contains("अगला गाना")) {
                return runLocalDeviceTool(ctx, "media_control", new JSONObject().put("command", "next"), "media_control");
            }
            if (low.contains("previous song") || low.contains("pichhla gaana") || low.contains("पिछला गाना")) {
                return runLocalDeviceTool(ctx, "media_control", new JSONObject().put("command", "previous"), "media_control");
            }
            if (low.contains("pause music") || low.contains("gaana roko") || low.equals("music band")) {
                return runLocalDeviceTool(ctx, "media_control", new JSONObject().put("command", "pause"), "media_control");
            }
            if (low.contains("call par baat") || low.contains("call pe baat") || low.contains("phone par baat") || low.contains("join call")) {
                return runLocalDeviceTool(ctx, "join_active_call", new JSONObject(), "join_active_call");
            }
            // Instant fast-path app launcher ("whatsapp khol", "open instagram", "paytm kholo") without LLM wait
            Matcher openM = Pattern.compile("^(?:open|launch|start|khol(?:o|na)?|चलाओ|खोल(?:ो|ना)?)\\s+([a-zA-Z0-9 ._+-]{2,32})$|^(?:([a-zA-Z0-9 ._+-]{2,32})\\s+(?:khol(?:o|na)?|open|खोल(?:ो|ना)?))$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(msg.trim());
            if (openM.find() && !low.contains("account") && !low.contains("video") && !low.contains("browser") && !low.contains("tab")) {
                String appTgt = (openM.group(1) != null ? openM.group(1) : openM.group(2)).replaceAll("(?i)\\b(app|ऐप|bhai|bro|jarvis)\\b", "").trim();
                if (!appTgt.isEmpty()) {
                    return runLocalDeviceTool(ctx, "device_ui_action", new JSONObject().put("action", "open_app").put("target", appTgt), "open_app");
                }
            }
            ChatOutcome directUi = tryDirectUiGestureOrAppTask(ctx, msg, low);
            if (directUi != null) return directUi;
        } catch (Exception ignored) {}
        return null;
    }

    private static ChatOutcome tryDirectUiGestureOrAppTask(Context ctx, String msg, String low) {
        try {
            if ((low.contains("video") && (low.contains("banao") || low.contains("create") || low.contains("render")))
                    || low.contains("kya hota") || low.contains("kya hoti") || low.contains("meaning") || low.contains("samjhao")) {
                return null;
            }
            if (low.equals("press enter") || low.contains("एंटर दबा")) {
                return runLocalDeviceTool(ctx, "device_ui_action", new JSONObject().put("action", "press_enter"), "press_enter");
            }
            if (low.equals("read screen") || low.contains("स्क्रीन पढ़") || low.contains("screen par kya")) {
                return runLocalDeviceTool(ctx, "device_ui_action", new JSONObject().put("action", "read_screen"), "read_screen");
            }
            if (low.contains("scroll down") || low.contains("नीचे स्क्रॉल")) {
                return runLocalDeviceTool(ctx, "device_ui_action", new JSONObject().put("action", "scroll_down"), "scroll_down");
            }
            if (low.contains("scroll up") || low.contains("ऊपर स्क्रॉल")) {
                return runLocalDeviceTool(ctx, "device_ui_action", new JSONObject().put("action", "scroll_up"), "scroll_up");
            }
            if (low.equals("back") || low.contains("पीछे जाओ")) {
                return runLocalDeviceTool(ctx, "device_ui_action", new JSONObject().put("action", "back"), "back");
            }
            if (low.equals("home") || low.contains("होम स्क्रीन")) {
                return runLocalDeviceTool(ctx, "device_ui_action", new JSONObject().put("action", "home"), "home");
            }

            if (low.matches(".*\\b(hold|long[\\s_]*press)\\b.*")
                    || low.contains("होल्ड") || low.contains("दबाए रख") || low.contains("दबा कर रख")) {
                JSONObject args = new JSONObject().put("action", "hold").put("duration_ms", 850);
                Matcher cm = Pattern.compile("(\\d{2,4})\\s*[,xX ]\\s*(\\d{2,4})").matcher(msg);
                if (cm.find()) {
                    args.put("x", Integer.parseInt(cm.group(1))).put("y", Integer.parseInt(cm.group(2)));
                } else {
                    String tgt = msg.replaceAll("(?i)(long[\\s_]*press|hold|होल्ड|दबाए\\s*रखो?|दबा\\s*कर\\s*रखो?|पर|को|pe|par|ko|button|बटन|tab|टैब|icon|आइकन|karo|करो|kar|कर|bhai|bro|jarvis|जार्विस|is|this|on)", " ")
                            .replaceAll("\\s+", " ").trim();
                    if (!tgt.isEmpty()) args.put("target", tgt);
                }
                return runLocalDeviceTool(ctx, "device_ui_action", args, "hold");
            }

            if (low.matches(".*\\b(tap|click)\\b.*")
                    || low.contains("टैप") || low.contains("क्लिक") || low.contains("दबाओ")) {
                JSONObject args = new JSONObject().put("action", "tap");
                Matcher cm = Pattern.compile("(\\d{2,4})\\s*[,xX ]\\s*(\\d{2,4})").matcher(msg);
                if (cm.find()) {
                    args.put("x", Integer.parseInt(cm.group(1))).put("y", Integer.parseInt(cm.group(2)));
                    return runLocalDeviceTool(ctx, "device_ui_action", args, "tap");
                }
                String tgt = msg.replaceAll("(?i)(tap|click|टैप|क्लिक|दबाओ|पर|को|pe|par|ko|button|बटन|karo|करो|kar|कर|bhai|bro|jarvis|जार्विस|on)", " ")
                        .replaceAll("\\s+", " ").trim();
                if (!tgt.isEmpty()) {
                    args.put("target", tgt);
                    return runLocalDeviceTool(ctx, "device_ui_action", args, "tap");
                }
            }

            String resolvedApp = extractExternalAppTarget(low);
            boolean wantsAccountSwitch = (low.contains("switch account") || low.contains("account badl")
                    || low.contains("doosra account") || low.contains("dusra account")
                    || low.contains("अकाउंट बदल") || low.contains("दूसरा अकाउंट"))
                    && !low.contains("agy") && !low.contains("antigravity") && !low.contains("jarvis");
            boolean wantsChainedAppTask = !resolvedApp.isEmpty() && (
                    low.contains("kholkar") || low.contains("khol kar") || low.contains("kholke") || low.contains("khol ke")
                    || low.contains("open karke") || low.contains("खोलकर") || low.contains("खोल के") || low.contains("खोल कर")
                    || ((low.contains("insta") || low.contains("facebook") || low.contains("threads") || low.contains("snap"))
                        && (low.contains("message") || low.contains("मैसेज") || low.contains("msg") || low.contains("dm")
                            || low.contains("follow") || low.contains("comment") || low.contains("like"))));

            if (wantsAccountSwitch || wantsChainedAppTask) {
                JarvisAccessibilityService acc = JarvisAccessibilityService.getInstance();
                String activePkg = acc != null ? acc.readScreen(2).optString("packageName", "") : "";
                if (!resolvedApp.isEmpty() || wantsChainedAppTask || (!activePkg.isEmpty() && !"com.example.jarvis".equals(activePkg))) {
                    return runLocalDeviceTool(ctx, "universal_screen_agent",
                            new JSONObject().put("app", resolvedApp).put("goal", msg.trim()), "universal_screen_agent");
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String extractExternalAppTarget(String low) {
        if (low == null) return "";
        if (low.contains("insta") || low.contains("इंस्टा")) return "Instagram";
        if (low.contains("youtube") || low.contains("यूट्यूब")) return "YouTube";
        if (low.contains("gmail") || low.contains("जीमेल")) return "Gmail";
        if (low.contains("facebook") || low.contains("फेसबुक") || low.matches(".*\\bfb\\b.*")) return "Facebook";
        if (low.contains("twitter") || low.matches(".*\\bx\\b.*")) return "X";
        if (low.contains("snap")) return "Snapchat";
        if (low.contains("threads") || low.contains("थ्रेड्स")) return "Threads";
        if (low.contains("telegram") || low.contains("टेलीग्राम")) return "Telegram";
        if (low.contains("whatsapp") || low.contains("वाट्सएप") || low.contains("व्हाट्सऐप")) return "WhatsApp";
        if (low.contains("google") || low.contains("गूगल")) return "Google";
        return "";
    }

    private static ChatOutcome tryLocalDeviceAction(Context ctx, String msg, String low) {
        try {
            // 0. Check Teach-to-Skill or Hot Dynamic Skill Trigger or "add skill" phrase
            if (JarvisDynamicSkillEngine.looksLikeTeachingPrompt(msg)) {
                JSONObject lr = JarvisDynamicSkillEngine.autoLearnSkillFromTeaching(ctx, msg);
                if (lr.optBoolean("success", false)) {
                    ChatOutcome out = new ChatOutcome();
                    out.executedCmds = "auto_learn_skill";
                    out.replyText = lr.optString("message", "✅ नया स्किल सीखकर सेव कर लिया है!");
                    return out;
                }
            }
            JSONObject matchedSkill = !JarvisDynamicSkillEngine.looksLikeTeachingPrompt(msg)
                    ? JarvisDynamicSkillEngine.matchSkillByTrigger(ctx, msg)
                    : null;
            if (matchedSkill != null && !low.contains("add skill") && !low.contains("स्किल जोड़") && !low.contains("स्किल ऐड")) {
                JSONObject r = JarvisDynamicSkillEngine.executeSkill(ctx, matchedSkill);
                ChatOutcome out = new ChatOutcome();
                out.executedCmds = "dynamic_skill";
                out.replyText = "✅ " + r.optString("message", r.optString("error", "Skill ran"));
                return out;
            }
            if (low.contains("skill add") || low.contains("add skill") || low.contains("स्किल जोड़")
                    || low.contains("स्किल ऐड") || low.contains("नई स्किल")) {
                String cleanSk = msg.replaceAll("(?i)(skill\\s*add|add\\s*skill|स्किल\\s*जोड़ो?|स्किल\\s*ऐड\\s*करो?|नई\\s*स्किल|bhai|bro|jarvis|kar\\s*le|karo|कर\\s*लो)", " ")
                        .replaceAll("\\s+", " ").trim();
                if (!cleanSk.isEmpty()) {
                    JSONObject arg = new JSONObject()
                            .put("action", "install_github_skill")
                            .put("query", cleanSk);
                    ChatOutcome ghOut = runLocalDeviceTool(ctx, "manage_dynamic_skill", arg, "install_skill");
                    if (ghOut != null && !ghOut.replyText.startsWith("⚠️")) return ghOut;
                    JSONObject addArg = new JSONObject()
                            .put("action", "add")
                            .put("name", cleanSk.length() > 42 ? cleanSk.substring(0, 42) : cleanSk)
                            .put("triggers", cleanSk)
                            .put("instructions", msg);
                    return runLocalDeviceTool(ctx, "manage_dynamic_skill", addArg, "add_skill");
                }
            }

            // 0.5 Direct System Settings Control
            JSONObject sysOut = JarvisSystemController.tryHandlePrompt(ctx, msg);
            if (sysOut != null) {
                ChatOutcome out = new ChatOutcome();
                out.executedCmds = "system_setting";
                out.replyText = sysOut.optString("message", sysOut.optString("error", "सेटिंग अपडेट हुई"));
                return out;
            }

            // 0.55 God-Level Termux Quick Intents (Weather, Notes, Macros)
            if (low.contains("weather") || low.contains("mausam") || low.contains("मौसम")) {
                String loc = msg.replaceAll("(?i)(weather|mausam|मौसम|kaisa|कैसा|hai|है|aaj|आज|ka|का|ki|की|mein|me|में|in|of|batao|बताओ|check|jarvis|जार्विस)", " ")
                        .replaceAll("\\s+", " ").trim();
                if (loc.length() < 2) loc = "New Delhi";
                JSONObject gt = new JSONObject().put("tool_name", "jarvis_weather")
                        .put("args", new JSONObject().put("location", loc).put("days", 3));
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(ctx, "god_tool", gt);
                if (res.optBoolean("success", false) && res.has("current")) {
                    JSONObject c = res.getJSONObject("current");
                    ChatOutcome out = new ChatOutcome();
                    out.executedCmds = "jarvis_weather";
                    out.replyText = "🌦️ " + res.optString("location", loc) + ": " + c.optDouble("tempC") + "°C ("
                            + c.optString("condition") + "), नमी " + c.optInt("humidityPct") + "%, हवा " + c.optDouble("windKmh") + " km/h";
                    return out;
                }
            }
            if (low.contains("morning briefing") || low.contains("मॉर्निंग ब्रीफिंग")) {
                return runLocalDeviceTool(ctx, "god_tool",
                        new JSONObject().put("tool_name", "jarvis_macros").put("args", new JSONObject().put("action", "run").put("id", "morning_briefing")),
                        "morning_briefing");
            }
            if (low.contains("news") || low.contains("headline") || low.contains("खबर") || low.contains("समाचार") || low.contains("न्यूज़")) {
                String topic = low.contains("tech") ? "tech" : (low.contains("sport") ? "sports" : (low.contains("business") ? "business" : (low.contains("india") ? "india" : "top")));
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(ctx, "god_tool",
                        new JSONObject().put("tool_name", "jarvis_news_rss")
                                .put("args", new JSONObject().put("topic", topic).put("limit", 5)));
                JSONArray items = res.optJSONArray("items");
                if (items != null && items.length() > 0) {
                    StringBuilder sb = new StringBuilder("📰 ताज़ा खबरें:\n");
                    for (int i = 0; i < Math.min(5, items.length()); i++) {
                        sb.append(i + 1).append(") ").append(items.getJSONObject(i).optString("title", "")).append("\n");
                    }
                    ChatOutcome out = new ChatOutcome();
                    out.executedCmds = "jarvis_news_rss";
                    out.replyText = sb.toString().trim();
                    return out;
                }
            }
            if ((low.contains("notes") || low.contains("note ") || low.contains("नोट्स"))
                    && (low.contains("dikha") || low.contains("read") || low.contains("list") || low.contains("padh") || low.contains("show") || low.contains("दिखा") || low.contains("पढ़") || low.equals("notes"))) {
                JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(ctx, "god_tool",
                        new JSONObject().put("tool_name", "jarvis_notes").put("args", new JSONObject().put("action", "list")));
                JSONArray notesArr = res.optJSONArray("notes");
                if (notesArr != null) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < Math.min(8, notesArr.length()); i++) {
                        sb.append(i + 1).append(") ").append(notesArr.getJSONObject(i).optString("title", "")).append("\n");
                    }
                    ChatOutcome out = new ChatOutcome();
                    out.executedCmds = "jarvis_notes";
                    out.replyText = notesArr.length() == 0 ? "📝 अभी कोई सेव्ड नोट नहीं है।" : ("📝 सेव्ड नोट्स:\n" + sb.toString().trim());
                    return out;
                }
            }
            if (low.startsWith("note ") || low.startsWith("नोट ") || low.contains("note likh") || low.contains("नोट लिख")) {
                String body = msg.replaceAll("(?i)^(note|नोट|jarvis|जार्विस)\\s*", "")
                        .replaceAll("(?i)(likho|likh do|save karo|save|लिखो|लिख दो|सेव करो)", "").trim();
                if (!body.isEmpty()) {
                    JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(ctx, "god_tool",
                            new JSONObject().put("tool_name", "jarvis_notes")
                                    .put("args", new JSONObject().put("action", "create").put("title", body.length() > 36 ? body.substring(0, 36) : body).put("content", body)));
                    if (res.optBoolean("success", false)) {
                        ChatOutcome out = new ChatOutcome();
                        out.executedCmds = "jarvis_notes";
                        out.replyText = "📝 नोट सेव कर लिया गया!";
                        return out;
                    }
                }
            }

            // 0.6 Direct Call + Spoken Script OR Direct WhatsApp/SMS Message
            Matcher callTell = Pattern.compile(
                    "(?i)^(.+?)\\s+(?:को\\s+|ko\\s+)?(?:कॉल|फोन|call|phone|dial)\\s+(?:कर\\s*के|लगा\\s*के|लगाकर|करके|laga\\s*ke|kar\\s*ke|karke|lagakar|and|aur)\\s+(?:ये\\s+|ye\\s+)?(?:बोल\\s*(?:देना|दो|ना)?|कह\\s*(?:देना|दो|ना)?|बता\\s*(?:देना|दो|ना)?|bol(?:na|\\s*de(?:na)?|\\s*do)?|kah(?:na|\\s*de(?:na)?|\\s*do)?|bata(?:na|\\s*de(?:na)?|\\s*do)?|tell(?:\\s+(?:him|her|them))?|say)(?:\\s+(?:कि|की|ki|that))?\\s+(.+)$"
            ).matcher(msg.trim());
            if (callTell.find()) {
                String tgt = callTell.group(1).replaceAll("(?i)(jarvis|जार्विस|bhai|bro|please|जरा)", "").trim();
                String say = callTell.group(2).trim();
                if (!tgt.isEmpty()) {
                    return runLocalDeviceTool(ctx, "place_phone_call",
                            new JSONObject().put("target", tgt).put("message", say), "place_phone_call");
                }
            }
            Matcher msgM = Pattern.compile(
                    "(?i)^(.+?)\\s+(?:को\\s+|ko\\s+)(?:व्हाट्सऐप|वाट्सएप|whatsapp|sms|मैसेज|message|msg|text)\\s*(?:पर\\s+|पे\\s+|में\\s+|par\\s+|pe\\s+|me\\s+)?(?:कर\\s*के\\s*|करके\\s*|भेज\\s*(?:देना|दो|ना)?|कर\\s*(?:देना|दो|ना)?|send|likh\\s*do|लिख\\s*दो|बोल\\s*दो)?(?:\\s*(?:कि|की|ki|that|:|-))?\\s*(.+)$"
            ).matcher(msg.trim());
            if (msgM.find()) {
                String tgt = msgM.group(1).replaceAll("(?i)(jarvis|जार्विस|bhai|bro|please|ye|ये|isko|इसको|usse|उसे)", "").trim();
                String body = msgM.group(2).trim();
                String plat = (low.contains("sms") || low.contains("एसएमएस")) ? "sms" : "whatsapp";
                if (!tgt.isEmpty() && !body.isEmpty()) {
                    return runLocalDeviceTool(ctx, "send_message",
                            new JSONObject().put("target", tgt).put("message", body).put("platform", plat), "send_message");
                }
            }
            Matcher pMsgM = Pattern.compile("(?i)^(?:whatsapp|sms|message|msg)\\s+(?:to\\s+)?(\\+?\\d{7,15}|\\S+)\\s+(?:ko\\s+|par\\s+)?(.+)$").matcher(msg.trim());
            if (pMsgM.find()) {
                String plat = low.startsWith("sms") ? "sms" : "whatsapp";
                return runLocalDeviceTool(ctx, "send_message",
                        new JSONObject().put("target", pMsgM.group(1).trim()).put("message", pMsgM.group(2).trim()).put("platform", plat),
                        "send_message");
            }

            boolean wantsSearch = low.contains("search") || low.contains("सर्च") || low.contains("खोज")
                    || low.contains("dhund") || low.contains("ढूंढ") || low.contains("chalao")
                    || low.contains("चलाओ") || low.contains("play");
            String appTarget = "";
            if (low.contains("youtube") || low.contains("यूट्यूब")) appTarget = "youtube";
            else if (low.contains("maps") || low.contains("मैप")) appTarget = "maps";
            else if (low.contains("play store") || low.contains("प्ले स्टोर")) appTarget = "playstore";
            else if (low.contains("google") || low.contains("गूगल")) appTarget = "google";

            if (!appTarget.isEmpty() && (wantsSearch || low.contains("open") || low.contains("खोल") || low.contains("khol"))) {
                String q = msg.replaceAll("(?i)(youtube|यूट्यूब|google|गूगल|maps|मैप|play\\s*store|प्ले\\s*स्टोर|पर|में|pe|par|me|search|सर्च|खोजो|खोजें|खोज|करो|करें|karo|karen|dhundo|ढूंढो|open|kholo|खोलो|play|chalao|चलाओ)", " ")
                        .replaceAll("\\s+", " ").trim();
                return runLocalDeviceTool(ctx, "app_search_open",
                        new JSONObject().put("app", appTarget).put("query", q), "app_search_open");
            }

            if (low.contains("type ") || low.startsWith("type") || low.contains("टाइप")
                    || low.contains("लिखो") || low.contains("लिखें") || low.contains("likho")) {
                boolean submit = low.contains("search") || low.contains("सर्च") || low.contains("enter")
                        || low.contains("एंटर") || low.contains("भेज");
                String txt = msg.replaceAll("(?i)(type\\s*text|type|टाइप\\s*करो|टाइप\\s*करें|टाइप|लिखो|लिखें|likho|likhen|yahan|यहाँ|screen\\s*par|स्क्रीन\\s*पर)", " ")
                        .replaceAll("\\s+", " ").trim();
                if (!txt.isEmpty()) {
                    JSONObject args = new JSONObject()
                            .put("action", submit ? "search_on_screen" : "type_text")
                            .put("text", txt)
                            .put("submit", submit);
                    return runLocalDeviceTool(ctx, "device_ui_action", args, submit ? "search_on_screen" : "type_text");
                }
            }

            if (low.contains("स्क्रीन देख") || low.contains("screen देख") || low.contains("see screen")) {
                return runLocalDeviceTool(ctx, "game_control", new JSONObject().put("action", "inspect_screen_visual"), "inspect_screen_visual");
            }
            JSONObject gIntent = JarvisGameAgent.parseGameIntent(msg);
            if (gIntent != null) {
                return runLocalDeviceTool(ctx, "game_control", gIntent, "game_control");
            }

            ChatOutcome directUi = tryDirectUiGestureOrAppTask(ctx, msg, low);
            if (directUi != null) return directUi;

            if (low.startsWith("open ") || low.contains("खोलो") || low.contains("kholo")) {
                String tgt = msg.replaceAll("(?i)(open|kholo|खोलो|app|ऐप|karo|करो)", " ")
                        .replaceAll("\\s+", " ").trim();
                if (!tgt.isEmpty()) {
                    return runLocalDeviceTool(ctx, "device_ui_action",
                            new JSONObject().put("action", "open_app").put("target", tgt), "open_app");
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static ChatOutcome runLocalDeviceTool(Context ctx, String tool, JSONObject args, String tag) {
        JSONObject res = JarvisForegroundService.executeAssistantDeviceCmd(ctx, tool, args);
        if (!res.has("success")) return null;
        ChatOutcome out = new ChatOutcome();
        out.executedCmds = tag;
        if (res.optBoolean("success", false)) {
            String msg = res.optString("message", "").trim();
            if (msg.isEmpty()) msg = res.optString("screen", "").trim();
            out.replyText = msg.isEmpty() ? "✅ हो गया: " + tag : "✅ " + msg;
        } else {
            String err = res.optString("error", res.optString("screen", "Device action failed"));
            out.replyText = "⚠️ " + err;
        }
        return out;
    }

    private static String extractSongQuery(String msg) {
        String s = msg.replaceAll("(?i)(aaj|kal|parso|iss|is|waqt|par|ko|ka|ki|ke|ye|yeh|wala|wali|koi|ek|acha|achha|badiya|badhiya|gana|gaana|song|music|track|daal|dal|daalna|dalna|lagao|laga|lagana|laga do|do|de|dena|kar|karo|bana|banao|video|reel|film|mein|me|bhej|bhejo|please|bro|bhai|गाना|लगाओ|डालना)", " ");
        s = s.replaceAll("\\d{1,2}(:\\d{2})?\\s*(am|pm|baje|बजे|sec|s|din|day|days)?", " ");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() < 2) return "hindi lofi chill";
        return s;
    }

    private static String extractTopicHint(String msg) {
        String s = msg.replaceAll("(?i)(aaj|kal|parso|iss|is|waqt|tarikh|tareekh|date|din|day|days|tak|roz|roj|daily|daalte|dalte|rehna|raho|daal|dal|daalna|dalna|upload|post|kar|karo|karna|dena|baje|subah|shaam|sham|raat|am|pm|ko|ka|ki|ke|ye|yeh|wali|video|reel|film|bana|banao|aur|and|with|par|pe|mein|me|set|plan|गाना|डालना|वीडियो|बनाओ|कैंपेन)", " ");
        s = s.replaceAll("\\b\\d{4}-\\d{2}-\\d{2}\\b", " ");
        s = s.replaceAll("\\b\\d{1,3}(:\\d{2})?\\b", " ");
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() >= 3 ? s : "";
    }
}
