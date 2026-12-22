package com.auto2d.studio;

import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Persistent Content Calendar & Multi-Day Upload Queue.
 * Lets the AI operator or user schedule specific videos/topics/songs/Vault MP4s
 * for exact dates (e.g. "kal", "parso", "2026-12-08") alongside N-day campaigns.
 */
public class CampaignQueue {

    public static class PlannedPost {
        public String id = "";
        public String date = ""; // yyyy-MM-dd
        public int hour = -1;    // -1 = use global daily schedule hour
        public int minute = 0;
        public String vaultFile = ""; // "" | "LATEST" | "film_....mp4"
        public String topic = "";
        public String title = "";
        public String scenesJson = ""; // Optional JSONArray of scenes
        public int theme = -1;         // -1 = keep current theme
        public int durationSec = 0;    // 0 = keep current duration
        public int aspect = -1;        // -1 = keep current aspect
        public String songName = "";
        public String songSource = "";
        public String status = "PENDING"; // PENDING | DONE | FAILED
        public String note = "";

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("date", date);
                o.put("hour", hour);
                o.put("minute", minute);
                o.put("vaultFile", vaultFile);
                o.put("topic", topic);
                o.put("title", title);
                o.put("scenesJson", scenesJson);
                o.put("theme", theme);
                o.put("durationSec", durationSec);
                o.put("aspect", aspect);
                o.put("songName", songName);
                o.put("songSource", songSource);
                o.put("status", status);
                o.put("note", note);
            } catch (Exception ignored) {}
            return o;
        }

        public static PlannedPost fromJson(JSONObject o) {
            PlannedPost p = new PlannedPost();
            p.id = o.optString("id", "");
            p.date = o.optString("date", todayDateStr());
            p.hour = o.optInt("hour", -1);
            p.minute = o.optInt("minute", 0);
            p.vaultFile = o.optString("vaultFile", "");
            p.topic = o.optString("topic", "");
            p.title = o.optString("title", "");
            p.scenesJson = o.optString("scenesJson", "");
            p.theme = o.optInt("theme", -1);
            p.durationSec = o.optInt("durationSec", 0);
            p.aspect = o.optInt("aspect", -1);
            p.songName = o.optString("songName", "");
            p.songSource = o.optString("songSource", "");
            p.status = o.optString("status", "PENDING");
            p.note = o.optString("note", "");
            return p;
        }
    }

    public static String todayDateStr() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static String datePlusDays(int offsetDays) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, offsetDays);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime());
    }

    public static String resolveDate(String raw, int offsetDays) {
        if (raw != null && !raw.trim().isEmpty()) {
            String s = raw.trim().toLowerCase(Locale.US);
            if (s.matches("\\d{4}-\\d{2}-\\d{2}")) return s;
            if (s.equals("today") || s.equals("aaj")) return datePlusDays(0);
            if (s.equals("tomorrow") || s.equals("kal")) return datePlusDays(1);
            if (s.equals("parso") || s.equals("day after")) return datePlusDays(2);
            if (s.startsWith("+") && s.substring(1).matches("\\d+")) {
                return datePlusDays(Integer.parseInt(s.substring(1)));
            }
            if (s.matches("\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4}")) {
                String[] parts = s.split("[-/]");
                int d = Integer.parseInt(parts[0]);
                int m = Integer.parseInt(parts[1]);
                int y = Integer.parseInt(parts[2]);
                if (y < 100) y += 2000;
                return String.format(Locale.US, "%04d-%02d-%02d", y, m, d);
            }
            if (s.matches("\\d{1,2}")) {
                int dom = Integer.parseInt(s);
                if (dom >= 1 && dom <= 31) {
                    Calendar c = Calendar.getInstance();
                    int curDom = c.get(Calendar.DAY_OF_MONTH);
                    if (dom < curDom) c.add(Calendar.MONTH, 1);
                    c.set(Calendar.DAY_OF_MONTH, Math.min(dom, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
                    return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.getTime());
                }
            }
        }
        return datePlusDays(Math.max(0, offsetDays));
    }

    public static List<PlannedPost> load(StudioPrefs prefs) {
        List<PlannedPost> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getPlannedQueueJson());
            for (int i = 0; i < arr.length(); i++) {
                list.add(PlannedPost.fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {}
        return list;
    }

    public static void save(StudioPrefs prefs, List<PlannedPost> list) {
        Collections.sort(list, (a, b) -> {
            int c = a.date.compareTo(b.date);
            if (c != 0) return c;
            return Integer.compare(a.hour, b.hour);
        });
        while (list.size() > 30) {
            list.remove(0);
        }
        JSONArray arr = new JSONArray();
        for (PlannedPost p : list) {
            arr.put(p.toJson());
        }
        prefs.setPlannedQueueJson(arr.toString());
    }

    public static PlannedPost enqueue(StudioPrefs prefs, PlannedPost p) {
        List<PlannedPost> list = load(prefs);
        if (p.id == null || p.id.isEmpty()) {
            p.id = "Q" + ((System.currentTimeMillis() / 100) % 100000);
        }
        if (p.date == null || p.date.isEmpty()) {
            p.date = todayDateStr();
        }
        p.status = "PENDING";
        list.add(p);
        save(prefs, list);
        return p;
    }

    public static boolean removeByIdOrDate(StudioPrefs prefs, String key) {
        List<PlannedPost> list = load(prefs);
        String k = key == null ? "" : key.trim();
        int before = list.size();
        list.removeIf(p -> p.id.equalsIgnoreCase(k) || p.date.equals(k));
        if (list.size() != before) {
            save(prefs, list);
            return true;
        }
        return false;
    }

    public static void clearAll(StudioPrefs prefs) {
        prefs.setPlannedQueueJson("[]");
    }

    public static PlannedPost findDueForNow(StudioPrefs prefs) {
        String today = todayDateStr();
        Calendar now = Calendar.getInstance();
        int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        List<PlannedPost> list = load(prefs);
        for (PlannedPost p : list) {
            if (!"PENDING".equals(p.status)) continue;
            if (!today.equals(p.date)) continue;
            if (p.hour < 0) return p;
            int targetMin = p.hour * 60 + p.minute;
            if (nowMin >= targetMin - 20) return p;
        }
        return null;
    }

    public static void markStatus(StudioPrefs prefs, String id, String status, String note) {
        if (id == null || id.isEmpty()) return;
        List<PlannedPost> list = load(prefs);
        for (PlannedPost p : list) {
            if (p.id.equals(id)) {
                p.status = status;
                p.note = note == null ? "" : note;
                break;
            }
        }
        save(prefs, list);
    }

    public static long peekSoonestPendingMs(StudioPrefs prefs, long nowMs) {
        long best = Long.MAX_VALUE;
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        for (PlannedPost p : load(prefs)) {
            if (!"PENDING".equals(p.status)) continue;
            try {
                Date d = sdf.parse(p.date);
                if (d == null) continue;
                Calendar cal = Calendar.getInstance();
                cal.setTime(d);
                int hh = p.hour >= 0 ? p.hour : prefs.getScheduleHour();
                int mm = p.hour >= 0 ? p.minute : prefs.getScheduleMinute();
                cal.set(Calendar.HOUR_OF_DAY, hh);
                cal.set(Calendar.MINUTE, mm);
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);
                long t = cal.getTimeInMillis();
                if (t > nowMs + 5000L && t < best) {
                    best = t;
                }
            } catch (Exception ignored) {}
        }
        return best == Long.MAX_VALUE ? -1L : best;
    }

    public static String formatSummary(StudioPrefs prefs) {
        StringBuilder sb = new StringBuilder();
        int left = prefs.getCampaignDaysLeft();
        int tot = prefs.getCampaignDaysTotal();
        if (tot > 0 && left > 0) {
            sb.append(String.format(Locale.US, "🔥 कैंपेन चालू: %d/%d दिन बाकी (%02d:%02d बजे)%s\n",
                left, tot, prefs.getScheduleHour(), prefs.getScheduleMinute(),
                prefs.getCampaignTopic().isEmpty() ? "" : " • विषय: " + prefs.getCampaignTopic()));
        } else if (prefs.isScheduleEnabled()) {
            sb.append(String.format(Locale.US, "⏰ रोज़ाना शेड्यूल चालू: %02d:%02d बजे\n",
                prefs.getScheduleHour(), prefs.getScheduleMinute()));
        } else {
            sb.append("⏰ डेली शेड्यूल: बंद\n");
        }

        List<PlannedPost> list = load(prefs);
        int pending = 0;
        for (PlannedPost p : list) {
            if ("PENDING".equals(p.status)) pending++;
        }
        if (pending == 0) {
            sb.append("📅 डेट-वाइज़ क्यू में कोई अलग वीडियो नहीं है।");
        } else {
            sb.append("📅 डेट-वाइज़ प्लान (").append(pending).append(" पेंडिंग):\n");
            for (PlannedPost p : list) {
                if (!"PENDING".equals(p.status)) continue;
                String t = p.hour >= 0 ? String.format(Locale.US, " %02d:%02d", p.hour, p.minute) : "";
                String what = !p.vaultFile.isEmpty()
                    ? ("🎞 " + p.vaultFile)
                    : (!p.title.isEmpty() ? p.title : (!p.topic.isEmpty() ? p.topic : "Auto Story"));
                String song = p.songName.isEmpty() ? "" : (" • 🎵 " + p.songName);
                sb.append("• [").append(p.id).append("] ").append(p.date).append(t).append(" → ").append(what).append(song).append("\n");
            }
        }
        return sb.toString().trim();
    }
}
