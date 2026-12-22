package com.auto2d.studio;

import android.util.Xml;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fetches live trending topics from Google Trends Daily RSS (no API key required)
 * and optionally YouTube Most Popular (if YouTube OAuth is connected),
 * and maps each trend to the best matching 2D/3D Pro visual style + script.
 */
public class TrendRadar {

    public static class TrendItem {
        public String topic;
        public String traffic;
        public String source;
        public int suggestedTheme;

        public TrendItem(String topic, String traffic, String source, int suggestedTheme) {
            this.topic = topic;
            this.traffic = traffic;
            this.source = source;
            this.suggestedTheme = suggestedTheme;
        }
    }

    public static List<TrendItem> fetchLiveTrends(StudioPrefs prefs, String geo) {
        List<TrendItem> list = new ArrayList<>();
        String region = (geo == null || geo.trim().isEmpty()) ? "IN" : geo.trim().toUpperCase(Locale.US);

        // 1. Google Trends Daily RSS (zero API key needed)
        try {
            String url = "https://trends.google.com/trending/rss?geo=" + region;
            HttpJson.Resp r = HttpJson.get(url, null, 12000);
            if (r.ok && r.body != null && !r.body.isEmpty()) {
                parseGoogleTrendsRss(r.body, list);
            }
        } catch (Exception ignored) {}

        // 2. YouTube Most Popular if YouTube is connected
        if (prefs.isYtConnected() && !prefs.getYtAccessToken().isEmpty()) {
            try {
                Map<String, String> h = new HashMap<>();
                h.put("Authorization", "Bearer " + prefs.getYtAccessToken());
                String ytUrl = "https://www.googleapis.com/youtube/v3/videos?part=snippet&chart=mostPopular&regionCode=" + region + "&maxResults=5";
                HttpJson.Resp yr = HttpJson.get(ytUrl, h, 10000);
                if (yr.ok && yr.body != null) {
                    JSONArray items = new JSONObject(yr.body).optJSONArray("items");
                    if (items != null) {
                        for (int i = 0; i < items.length(); i++) {
                            String t = items.getJSONObject(i).getJSONObject("snippet").optString("title", "");
                            if (!t.isEmpty()) {
                                list.add(new TrendItem(t, "YouTube Hot", "YouTube Trending", matchThemeForTrend(t)));
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        // 3. Offline curated trend fallback if network is unreachable
        if (list.isEmpty()) {
            list.add(new TrendItem("AI Agents & Future Tech 2026", "500K+ Searches", "Curated Trend", StoryScript.THEME_3D_POLY));
            list.add(new TrendItem("Space Mission & Cosmic Discovery", "200K+ Searches", "Curated Trend", StoryScript.THEME_COSMIC));
            list.add(new TrendItem("Smart Creator Automation Hacks", "150K+ Searches", "Curated Trend", StoryScript.THEME_3D_CITY));
            list.add(new TrendItem("Daily 1% Discipline Mindset", "100K+ Searches", "Curated Trend", StoryScript.THEME_KINETIC));
            list.add(new TrendItem("Neon Gaming & Cyber World", "120K+ Searches", "Curated Trend", StoryScript.THEME_CYBER));
        }

        return list;
    }

    private static void parseGoogleTrendsRss(String xmlStr, List<TrendItem> out) {
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(new StringReader(xmlStr));
            int evt = p.getEventType();
            boolean inItem = false;
            String title = "";
            String traffic = "Trending";

            while (evt != XmlPullParser.END_DOCUMENT && out.size() < 12) {
                if (evt == XmlPullParser.START_TAG) {
                    String tag = p.getName();
                    if ("item".equals(tag)) {
                        inItem = true;
                        title = "";
                        traffic = "Trending";
                    } else if (inItem && "title".equals(tag)) {
                        title = p.nextText().trim();
                    } else if (inItem && (tag.endsWith("approx_traffic") || "approx_traffic".equals(tag))) {
                        traffic = p.nextText().trim();
                    }
                } else if (evt == XmlPullParser.END_TAG && "item".equals(p.getName())) {
                    if (inItem && !title.isEmpty()) {
                        out.add(new TrendItem(title, traffic + " searches", "Google Trends", matchThemeForTrend(title)));
                    }
                    inItem = false;
                }
                evt = p.next();
            }
        } catch (Exception ignored) {}
    }

    public static int matchThemeForTrend(String topic) {
        String low = topic == null ? "" : topic.toLowerCase(Locale.US);
        if (low.contains("space") || low.contains("nasa") || low.contains("isro") || low.contains("moon") || low.contains("mars")) {
            return StoryScript.THEME_COSMIC;
        }
        if (low.contains("ai") || low.contains("tech") || low.contains("google") || low.contains("3d") || low.contains("crypto") || low.contains("robot")) {
            return StoryScript.THEME_3D_POLY;
        }
        if (low.contains("city") || low.contains("market") || low.contains("iphone") || low.contains("car") || low.contains("finance") || low.contains("stock")) {
            return StoryScript.THEME_3D_CITY;
        }
        if (low.contains("game") || low.contains("cyber") || low.contains("neon") || low.contains("music") || low.contains("dj")) {
            return StoryScript.THEME_CYBER;
        }
        if (low.contains("cricket") || low.contains("match") || low.contains("story") || low.contains("movie") || low.contains("film")) {
            return StoryScript.THEME_CARTOON;
        }
        return StoryScript.THEME_3D_POLY;
    }

    public static StoryScript buildScriptForTrend(StudioPrefs prefs, String topic, int themeOverride) {
        int theme = themeOverride >= 0 ? themeOverride : matchThemeForTrend(topic);
        prefs.setTheme(theme);

        // If Gemini API is enabled & key present, let selected Google model craft a tailored script
        if (AiProviderClient.hasAnyRemoteProvider(prefs)) {
            StoryScript ai = StoryScript.generateWithGeminiTopic(prefs, topic, theme);
            if (ai != null) return ai;
        }

        // Pure offline local trend-to-script builder (zero external APIs needed)
        boolean en = "en".equals(prefs.getLang());
        StoryScript s = new StoryScript();
        s.title = topic.length() > 38 ? topic.substring(0, 38) : topic;
        s.language = prefs.getLang();
        s.theme = theme;
        s.aspectMode = prefs.getAspect();
        s.bgmMood = prefs.getBgm();
        s.durationSec = prefs.getDurationSec();

        if (en) {
            s.scenes.add(new StoryScript.Scene("TRENDING NOW", "Everyone is talking about " + topic + " right now.", "Hot Trend: " + s.title, 0));
            s.scenes.add(new StoryScript.Scene("WHY IT MATTERS", "This wave is changing how creators and builders think today.", "Why It Is Going Viral", 1));
            s.scenes.add(new StoryScript.Scene("KEY INSIGHT", "The smartest move is to spot the trend early and create fast.", "Spot Early, Act Fast", 2));
            s.scenes.add(new StoryScript.Scene("TAKEAWAY", "Follow for daily trending 3D stories rendered automatically.", "Follow For Daily Trends!", 3));
        } else {
            s.scenes.add(new StoryScript.Scene("लाइव ट्रेंड", "अभी हर तरफ़ " + s.title + " की ही चर्चा हो रही है।", "ट्रेंडिंग: " + s.title, 0));
            s.scenes.add(new StoryScript.Scene("क्या खास है", "यह नया ट्रेंड लोगों की सोच और काम करने का तरीका बदल रहा है।", "क्यों है इतना वायरल?", 1));
            s.scenes.add(new StoryScript.Scene("स्मार्ट नियम", "जो क्रिएटर ट्रेंड को सबसे पहले पकड़ता है, वही आगे निकलता है।", "सही समय पर स्मार्ट कदम", 2));
            s.scenes.add(new StoryScript.Scene("रोज़ जुड़ें", "ऐसे ही रोज़ाना ट्रेंडिंग 3D वीडियो देखने के लिए फॉलो करें।", "फॉलो और शेयर करें!", 3));
        }
        prefs.setCustomScriptJson(s.toJson());
        prefs.addLog("ट्रेंड स्क्रिप्ट तैयार: " + s.title);
        return s;
    }

    public static String fetchAvailableGoogleModels(StudioPrefs prefs) {
        JSONArray out = AiProviderClient.fetchModels(prefs, "gemini", "", "");
        if (out.length() == 0) return "[]";
        String res = out.toString();
        prefs.setFetchedModelsJson(res);
        prefs.addLog("Google API से " + out.length() + " मॉडल्स लोड हुए।");
        return res;
    }
}
