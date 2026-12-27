package com.auto2d.studio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Universal Preview Video Visual Style Cloner for CineForge / JARVIS AI.
 * Samples up to 10 keyframes, measures cut speed, transitions, and color grade.
 * STRICT RULE: Clones ONLY editing style, pacing, transitions, and colors — NEVER clones preview speaker voice!
 */
public class VideoStyleCloner {

    public static class StyleBlueprint {
        public String styleArchetype = "viral_kinetic";
        public String captionStyle = "center_pop";
        public String transitionStyle = "zoom_punch";
        public boolean showTopHeader = false;
        public boolean showEqualizer = false;
        public boolean showParticles = true;
        public boolean darkMode = true;
        public boolean visualCloneOnly = true;
        public float cutCadenceSec = 2.0f;
        public String motionStyle = "fast_cut";
        public int colorBgTop = Color.parseColor("#0B1020");
        public int colorBgBottom = Color.parseColor("#1E1B4B");
        public int colorAccent = Color.parseColor("#22D3EE");
        public int colorText = Color.WHITE;
        public int suggestedTheme = StoryScript.THEME_3D_CITY;
        public int suggestedFormat = StoryScript.FORMAT_STORY;
        public int suggestedBgm = 2;
        public float cutEnergy = 0.16f;
        public String summaryContext = "";
        public final List<byte[]> referenceFrames = new ArrayList<>();
    }

    public static class CloneResult {
        public StyleBlueprint blueprint = new StyleBlueprint();
        public StoryScript script;
    }

    public static CloneResult cloneAndBuildScript(
            Context ctx, StudioPrefs prefs, String topicPrompt, String referenceUrl, String localVideoPath, List<byte[]> extraFrames) {
        CloneResult out = new CloneResult();
        StyleBlueprint bp = new StyleBlueprint();
        bp.suggestedTheme = prefs != null ? prefs.getTheme() : StoryScript.THEME_3D_CITY;
        bp.suggestedFormat = prefs != null ? prefs.getContentFormat() : StoryScript.FORMAT_STORY;
        bp.suggestedBgm = prefs != null ? prefs.getBgm() : 2;
        bp.visualCloneOnly = true;
        out.blueprint = bp;

        RememberedRef rem = consumeRememberedReferenceIfRelevant(topicPrompt, referenceUrl);
        if ((referenceUrl == null || referenceUrl.trim().isEmpty()) && rem != null && !rem.url.isEmpty()) {
            referenceUrl = rem.url;
        }
        if ((extraFrames == null || extraFrames.isEmpty()) && rem != null && !rem.frames.isEmpty()) {
            extraFrames = rem.frames;
        }

        String cleanTopic = topicPrompt == null ? "" : topicPrompt.trim();
        String refUrl = referenceUrl == null ? "" : referenceUrl.trim();
        StringBuilder refContext = new StringBuilder();
        String refTitle = "";

        if (extraFrames != null) {
            for (int i = 0; i < Math.min(10, extraFrames.size()); i++) {
                byte[] f = extraFrames.get(i);
                if (f != null && f.length > 0) bp.referenceFrames.add(f);
            }
        }
        if (localVideoPath != null && !localVideoPath.trim().isEmpty()) {
            File lf = new File(localVideoPath.trim());
            if (lf.isFile()) inspectVideoFileIntoBlueprint(lf, bp, refContext);
        }
        if (!refUrl.isEmpty() && refUrl.startsWith("http")) {
            try {
                JSONObject linkInfo = MediaLinkAnalyzer.analyzeUrlSmart(refUrl, 12000);
                if (linkInfo != null && linkInfo.optBoolean("success", false)) {
                    refTitle = linkInfo.optString("title", "");
                    String summ = linkInfo.optString("summary", "");
                    if (!summ.isEmpty()) refContext.append(summ).append("\n");
                    String ogVid = linkInfo.optString("ogVideoUrl", "");
                    if (!ogVid.isEmpty() && ctx != null && bp.referenceFrames.isEmpty()) {
                        File tmp = new File(ctx.getCacheDir(), "ref_clip_" + System.currentTimeMillis() + ".mp4");
                        try {
                            Map<String, String> wh = new HashMap<>();
                            wh.put("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36");
                            if (HttpJson.downloadToFile(ogVid, wh, tmp, 18000) && tmp.length() > 4096 && tmp.length() < 20_000_000L) {
                                inspectVideoFileIntoBlueprint(tmp, bp, refContext);
                            }
                        } finally {
                            try { if (tmp.exists()) tmp.delete(); } catch (Exception ignored) {}
                        }
                    }
                    String thumbUrl = linkInfo.optString("thumbnailUrl", "");
                    if (!thumbUrl.isEmpty() && bp.referenceFrames.isEmpty()) {
                        byte[] jpg = HttpJson.downloadBytes(thumbUrl, null, 9000, 3_000_000);
                        if (jpg != null && jpg.length > 512) bp.referenceFrames.add(jpg);
                    }
                }
            } catch (Exception ignored) {}
        }

        analyzeFramePixelsAndMotion(bp);
        bp.summaryContext = refContext.toString();

        int durSec = prefs != null ? prefs.getDurationSec() : 16;
        int sceneCount = Math.max(6, Math.min(8, Math.round(durSec / Math.max(1.6f, bp.cutCadenceSec))));
        String langName = (prefs != null && "en".equalsIgnoreCase(prefs.getLang())) ? "English" : "Hindi / natural conversational Hinglish";
        String userGoal = cleanTopic.isEmpty()
                ? (refTitle.isEmpty() ? "Create a high-retention studio promo reel mirroring the visual editing cadence, transitions, and color grade of the preview" : refTitle)
                : cleanTopic;

        if (prefs != null && AiProviderClient.hasAnyRemoteProvider(prefs)) {
            try {
                String prompt = "You are CineForge Master Film Editor & Visual Style Cloner.\n"
                        + "Inspect the attached preview video frames and metadata ONLY for EDITING STYLE, SHOT CADENCE (" + String.format(java.util.Locale.US, "%.1fs", bp.cutCadenceSec) + " cuts), COLOR GRADING, and TYPOGRAPHY PLACEMENT.\n"
                        + "CRITICAL: NEVER clone speaker voice from reference. Write fresh original voiceover lines for Jarvis Studio Voiceover in " + langName + ".\n"
                        + "Target Duration: ~" + durSec + "s across " + sceneCount + " fast brisk shots.\n"
                        + "Goal: " + userGoal + "\n"
                        + (cleanTopic.isEmpty() ? "" : "STRICT TOPIC RULE: Script narration & subtitles MUST focus 100% on Goal above — NEVER copy unrelated product/story names from Reference Metadata!\n")
                        + (refContext.length() > 0 ? ("\nReference Visual Metadata (style only, DO NOT copy story):\n" + trimStr(refContext.toString(), 1800) + "\n") : "")
                        + "\nReturn STRICT JSON ONLY:\n"
                        + "{\"title\":\"short catchy title\",\"style_archetype\":\"app_promo|viral_kinetic|dark_suspense|desi_banter|warm_story|clean_cinematic\",\"caption_style\":\"center_pop|lower_third|top_hook|minimal\",\"transition_style\":\"diagonal_wipe|circle_iris|whip_left|zoom_punch\",\"show_top_header\":false,\"show_equalizer\":false,\"motion_style\":\"fast_cut|ken_burns|pulse_beat\",\"cut_cadence_sec\":2.0,\"bgm_mood\":2,\"theme\":5,\"contentFormat\":0,\"bg_hex_top\":\"#0B1020\",\"bg_hex_bottom\":\"#1E1B4B\",\"accent_hex\":\"#22D3EE\",\"scenes\":[{\"badge\":\"HOOK\",\"recipe\":\"kinetic_hook_split|phone_hud_orb|dot_matrix_100|progress_ring|node_network|growth_bar_chart|social_follow_cta|warning_hazard|documentary_cut|bento_stagger|metric_counter|terminal_code|hero_spotlight|finale_group\",\"duration_weight\":0.16,\"narration\":\"smooth continuous spoken line\",\"subtitle\":\"3-4 bold words\",\"visual\":\"vivid English photoreal/3D scene prompt matching reference mood, zero text\"}]}\n"
                        + "Return 6 to 8 fast visual cuts (~1.2s to ~2.5s each).";

                AiProviderClient.ChatResult cr = AiProviderClient.generateChatReplyWithImages(
                        ctx, prefs, "Return STRICT JSON ONLY.", new ArrayList<>(), prompt, bp.referenceFrames);
                String raw = cr != null && cr.ok ? cr.text : "";
                if (!raw.trim().isEmpty()) {
                    String cln = raw.replace("```json", "").replace("```", "").trim();
                    int a = cln.indexOf('{');
                    int b = cln.lastIndexOf('}');
                    if (a >= 0 && b > a) {
                        JSONObject j = new JSONObject(cln.substring(a, b + 1));
                        parseBlueprintJson(j, bp);
                        StoryScript sc = StoryScript.parseJson(j.toString(), prefs);
                        if (sc != null && !sc.scenes.isEmpty()) {
                            sc.blueprint = bp;
                            sc.theme = bp.suggestedTheme;
                            sc.bgmMood = bp.suggestedBgm;
                            prefs.setCustomScriptJson(sc.toJson());
                            out.script = sc;
                            return out;
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        StoryScript fallback = null;
        if (prefs != null && AiProviderClient.hasAnyRemoteProvider(prefs)) {
            fallback = StoryScript.generateWithGeminiTopic(prefs, userGoal + (refTitle.isEmpty() ? "" : (" (" + refTitle + ")")), bp.suggestedTheme);
        }
        if (fallback == null && prefs != null) {
            fallback = StoryScript.generateForContentFormat(prefs, prefs.getContentFormat(), userGoal);
        }
        if (fallback != null) fallback.blueprint = bp;
        out.script = fallback;
        return out;
    }

    private static void inspectVideoFileIntoBlueprint(File f, StyleBlueprint bp, StringBuilder ctxSb) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(f.getAbsolutePath());
            String durS = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long durMs = durS != null ? Long.parseLong(durS) : 8000L;
            ctxSb.append("Preview Video Clip: ").append(f.getName()).append(" (").append(Math.max(1, durMs / 1000)).append("s)\n");
            long durUs = Math.max(1_000_000L, durMs * 1000L);
            double[] pcts = {0.05, 0.15, 0.25, 0.35, 0.45, 0.55, 0.65, 0.75, 0.85, 0.94};
            for (double p : pcts) {
                if (bp.referenceFrames.size() >= 10) break;
                Bitmap b = mmr.getFrameAtTime((long) (durUs * p), MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (b != null) {
                    byte[] jpg = compressFrame(b, 512, 74);
                    b.recycle();
                    if (jpg != null) bp.referenceFrames.add(jpg);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }
    }

    private static void analyzeFramePixelsAndMotion(StyleBlueprint bp) {
        if (bp.referenceFrames.isEmpty()) return;
        try {
            List<int[]> frameThumbs = new ArrayList<>();
            long topR = 0, topG = 0, topB = 0, topN = 0, botR = 0, botG = 0, botB = 0, botN = 0, lumaSum = 0, lumaN = 0;
            int bestAccent = Color.parseColor("#22D3EE");
            float bestSatScore = -1f;
            for (byte[] jpg : bp.referenceFrames) {
                Bitmap raw = BitmapFactory.decodeByteArray(jpg, 0, jpg.length);
                if (raw == null) continue;
                Bitmap tiny = Bitmap.createScaledBitmap(raw, 24, 24, true);
                if (tiny != raw) raw.recycle();
                int[] px = new int[24 * 24];
                tiny.getPixels(px, 0, 24, 0, 0, 24, 24);
                tiny.recycle();
                frameThumbs.add(px);
                float[] hsv = new float[3];
                for (int y = 0; y < 24; y++) {
                    for (int x = 0; x < 24; x++) {
                        int c = px[y * 24 + x];
                        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                        lumaSum += (r * 30 + g * 59 + b * 11) / 100; lumaN++;
                        if (y < 8) { topR += r; topG += g; topB += b; topN++; }
                        else if (y >= 16) { botR += r; botG += g; botB += b; botN++; }
                        Color.colorToHSV(c, hsv);
                        float score = hsv[1] * (0.4f + hsv[2] * 0.6f);
                        if (score > bestSatScore && hsv[2] > 0.25f) { bestSatScore = score; bestAccent = c; }
                    }
                }
            }
            if (lumaN > 0) bp.darkMode = (lumaSum / lumaN) < 120;
            if (topN > 0 && botN > 0) {
                bp.colorBgTop = Color.rgb((int) Math.min(220, (topR / topN) * 0.72), (int) Math.min(220, (topG / topN) * 0.72), (int) Math.min(220, (topB / topN) * 0.72));
                bp.colorBgBottom = Color.rgb((int) Math.min(210, (botR / botN) * 0.68), (int) Math.min(210, (botG / botN) * 0.68), (int) Math.min(210, (botB / botN) * 0.68));
                if (bestSatScore > 0.22f) bp.colorAccent = bestAccent;
            }
            if (frameThumbs.size() >= 2) {
                double diffSum = 0;
                int sharpCuts = 0;
                for (int i = 1; i < frameThumbs.size(); i++) {
                    int[] a = frameThumbs.get(i - 1), b = frameThumbs.get(i);
                    long d = 0;
                    for (int k = 0; k < a.length; k++) {
                        d += Math.abs(Color.red(a[k]) - Color.red(b[k])) + Math.abs(Color.green(a[k]) - Color.green(b[k])) + Math.abs(Color.blue(a[k]) - Color.blue(b[k]));
                    }
                    double fd = d / (a.length * 765.0);
                    diffSum += fd;
                    if (fd > 0.21) sharpCuts++;
                }
                bp.cutEnergy = (float) (diffSum / (frameThumbs.size() - 1));
                if (sharpCuts >= 3 || bp.cutEnergy > 0.20f) {
                    bp.motionStyle = "fast_cut"; bp.transitionStyle = "whip_left"; bp.cutCadenceSec = 1.6f; bp.captionStyle = "center_pop"; bp.showTopHeader = false;
                } else if (bp.cutEnergy > 0.12f) {
                    bp.motionStyle = "pulse_beat"; bp.transitionStyle = "zoom_punch"; bp.cutCadenceSec = 2.0f; bp.captionStyle = "center_pop";
                } else {
                    bp.motionStyle = "ken_burns"; bp.transitionStyle = "cross_dissolve"; bp.cutCadenceSec = 2.4f;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void parseBlueprintJson(JSONObject j, StyleBlueprint bp) {
        if (j == null || bp == null) return;
        bp.styleArchetype = j.optString("style_archetype", bp.styleArchetype);
        bp.captionStyle = j.optString("caption_style", bp.captionStyle);
        bp.transitionStyle = j.optString("transition_style", bp.transitionStyle);
        if (j.has("cut_cadence_sec")) bp.cutCadenceSec = Math.max(1.0f, Math.min(3.5f, (float) j.optDouble("cut_cadence_sec", bp.cutCadenceSec)));
        if (j.has("show_top_header")) bp.showTopHeader = j.optBoolean("show_top_header", bp.showTopHeader);
        if (j.has("show_equalizer")) bp.showEqualizer = j.optBoolean("show_equalizer", bp.showEqualizer);
        if (j.has("show_particles")) bp.showParticles = j.optBoolean("show_particles", bp.showParticles);
        bp.motionStyle = j.optString("motion_style", bp.motionStyle);
        if (j.has("bgm_mood")) bp.suggestedBgm = Math.max(0, Math.min(3, j.optInt("bgm_mood", bp.suggestedBgm)));
        if (j.has("theme")) bp.suggestedTheme = Math.max(0, Math.min(5, j.optInt("theme", bp.suggestedTheme)));
        if (j.has("contentFormat")) bp.suggestedFormat = Math.max(0, Math.min(5, j.optInt("contentFormat", bp.suggestedFormat)));
        applyHexPalette(bp, j.optString("bg_hex_top", ""), j.optString("bg_hex_bottom", ""), j.optString("accent_hex", ""));
    }

    private static void applyHexPalette(StyleBlueprint bp, String topHex, String botHex, String accHex) {
        try { if (topHex != null && topHex.startsWith("#")) bp.colorBgTop = Color.parseColor(topHex.trim()); } catch (Exception ignored) {}
        try { if (botHex != null && botHex.startsWith("#")) bp.colorBgBottom = Color.parseColor(botHex.trim()); } catch (Exception ignored) {}
        try { if (accHex != null && accHex.startsWith("#")) bp.colorAccent = Color.parseColor(accHex.trim()); } catch (Exception ignored) {}
    }

    private static byte[] compressFrame(Bitmap bmp, int maxDim, int quality) {
        try {
            int w = bmp.getWidth(), h = bmp.getHeight();
            if (w <= 0 || h <= 0) return null;
            Bitmap target = bmp;
            if (Math.max(w, h) > maxDim) {
                float sc = maxDim / (float) Math.max(w, h);
                target = Bitmap.createScaledBitmap(bmp, Math.max(1, Math.round(w * sc)), Math.max(1, Math.round(h * sc)), true);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            target.compress(Bitmap.CompressFormat.JPEG, quality, bos);
            if (target != bmp) target.recycle();
            return bos.toByteArray();
        } catch (Throwable ignored) { return null; }
    }

    private static String trimStr(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }

    private static final class RememberedRef {
        String url = "";
        final List<byte[]> frames = new ArrayList<>();
        long tsMs = 0L;
    }

    private static final Object REF_LOCK = new Object();
    private static RememberedRef lastChatRef;

    public static void rememberChatReference(String userMsg, List<byte[]> frames) {
        String url = extractFirstUrl(userMsg);
        boolean hasFrames = frames != null && !frames.isEmpty();
        if (url.isEmpty() && !hasFrames) return;
        synchronized (REF_LOCK) {
            RememberedRef r = new RememberedRef();
            r.url = url;
            r.tsMs = System.currentTimeMillis();
            if (hasFrames) {
                for (int i = 0; i < Math.min(10, frames.size()); i++) {
                    byte[] f = frames.get(i);
                    if (f != null && f.length > 0) r.frames.add(f);
                }
            }
            lastChatRef = r;
        }
    }

    private static String extractFirstUrl(String text) {
        if (text == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://[^\\s<>\"')\\]}]+").matcher(text);
        if (m.find()) {
            String u = m.group(0).replaceAll("[.,;:!?]+$", "");
            if (!u.contains("127.0.0.1") && !u.contains("localhost")) return u;
        }
        return "";
    }

    private static RememberedRef consumeRememberedReferenceIfRelevant(String topicPrompt, String explicitUrl) {
        synchronized (REF_LOCK) {
            if (lastChatRef == null) return null;
            if (System.currentTimeMillis() - lastChatRef.tsMs > 180_000L) {
                lastChatRef = null;
                return null;
            }
            RememberedRef out = lastChatRef;
            lastChatRef = null;
            return out;
        }
    }

    public static StoryScript enhanceScriptIfBlueprintMissing(Context ctx, StudioPrefs prefs, StoryScript script) {
        if (script == null) return null;
        if (script.blueprint != null) return script;
        String urlInTitle = extractFirstUrl(script.title);
        RememberedRef rem;
        synchronized (REF_LOCK) {
            rem = (lastChatRef != null && (System.currentTimeMillis() - lastChatRef.tsMs) <= 180_000L) ? lastChatRef : null;
        }
        if ((rem != null) || !urlInTitle.isEmpty()) {
            try {
                String topic = script.title != null ? script.title : "";
                CloneResult res = cloneAndBuildScript(ctx, prefs, topic, urlInTitle, null, rem != null ? rem.frames : null);
                if (res != null && res.blueprint != null) {
                    if (res.script != null && !res.script.scenes.isEmpty() && script.scenes.size() <= 4) {
                        res.script.blueprint = res.blueprint;
                        res.script.aspectMode = script.aspectMode;
                        res.script.durationSec = script.durationSec;
                        return res.script;
                    }
                    script.blueprint = res.blueprint;
                    script.theme = res.blueprint.suggestedTheme;
                    return script;
                }
            } catch (Exception ignored) {}
        }
        StyleBlueprint defBp = new StyleBlueprint();
        defBp.styleArchetype = "app_promo";
        defBp.captionStyle = "center_pop";
        defBp.transitionStyle = "zoom_punch";
        defBp.showTopHeader = false;
        defBp.showEqualizer = false;
        defBp.visualCloneOnly = true;
        script.blueprint = defBp;
        return script;
    }
}
