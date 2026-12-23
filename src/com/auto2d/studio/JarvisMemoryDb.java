package com.auto2d.studio;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Environment;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * High-Capacity Indexed SQLite Eternal Memory Vault for J.A.R.V.I.S.
 * - Retains unlimited timestamped facts, full turns, and daily episodic digests across years.
 * - Resolves natural Hindi/Hinglish/English relative dates ("10 din pehle", "kal", "last week", "13 dec")
 *   so information shared weeks or months ago is recalled accurately and instantaneously.
 */
public class JarvisMemoryDb extends SQLiteOpenHelper {

    private static final String DB_NAME = "jarvis_eternal_memory.db";
    private static final int DB_VERSION = 1;
    private static volatile JarvisMemoryDb instance;
    private final Context appCtx;

    private JarvisMemoryDb(Context ctx) {
        super(ctx.getApplicationContext(), DB_NAME, null, DB_VERSION);
        this.appCtx = ctx.getApplicationContext();
    }

    public static synchronized JarvisMemoryDb getInstance(Context ctx) {
        if (instance == null) {
            instance = new JarvisMemoryDb(ctx);
        }
        return instance;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS facts ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "category TEXT NOT NULL DEFAULT 'facts',"
                + "fact_key TEXT NOT NULL DEFAULT '',"
                + "fact_text TEXT NOT NULL,"
                + "date_str TEXT NOT NULL,"
                + "created_ts INTEGER NOT NULL,"
                + "updated_ts INTEGER NOT NULL,"
                + "pinned INTEGER NOT NULL DEFAULT 0,"
                + "source TEXT NOT NULL DEFAULT 'chat')");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_date ON facts(date_str DESC, updated_ts DESC)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_facts_pin ON facts(pinned DESC, updated_ts DESC)");

        db.execSQL("CREATE TABLE IF NOT EXISTS turns ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "date_str TEXT NOT NULL,"
                + "created_ts INTEGER NOT NULL,"
                + "source TEXT NOT NULL DEFAULT 'chat',"
                + "user_msg TEXT NOT NULL,"
                + "bot_reply TEXT NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_turns_date ON turns(date_str DESC, created_ts DESC)");

        db.execSQL("CREATE TABLE IF NOT EXISTS daily_digests ("
                + "date_str TEXT PRIMARY KEY,"
                + "turn_count INTEGER NOT NULL DEFAULT 0,"
                + "summary_text TEXT NOT NULL,"
                + "updated_ts INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    private static String formatDate(long tsMs) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(tsMs));
    }

    private static String formatDateTime(long tsMs) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(tsMs));
    }

    public synchronized void migrateLegacyIfNeeded(StudioPrefs prefs) {
        SQLiteDatabase db = getWritableDatabase();
        long factCnt = countTable(db, "facts");
        long turnCnt = countTable(db, "turns");
        if (factCnt == 0) {
            try {
                JSONObject legacy = prefs.loadLegacyJsonDirect();
                JSONArray arr = legacy.optJSONArray("facts");
                if (arr != null) {
                    db.beginTransaction();
                    try {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            String txt = o.optString("fact", "").trim();
                            if (txt.isEmpty()) continue;
                            long ts = o.optLong("ts", System.currentTimeMillis());
                            String d = o.optString("date", formatDate(ts));
                            if (d.length() > 10) d = d.substring(0, 10);
                            ContentValues cv = new ContentValues();
                            cv.put("category", "facts");
                            cv.put("fact_key", "");
                            cv.put("fact_text", txt);
                            cv.put("date_str", d.isEmpty() ? formatDate(ts) : d);
                            cv.put("created_ts", ts);
                            cv.put("updated_ts", ts);
                            cv.put("pinned", o.optBoolean("pinned", false) ? 1 : 0);
                            cv.put("source", "legacy_json");
                            db.insert("facts", null, cv);
                        }
                        db.setTransactionSuccessful();
                    } finally {
                        db.endTransaction();
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (turnCnt == 0) {
            try {
                File f = new File(appCtx.getFilesDir(), "jarvis_eternal_archive.jsonl");
                if (!f.exists()) {
                    File ext = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "JarvisVault/jarvis_eternal_archive.jsonl");
                    if (ext.exists()) f = ext;
                }
                if (f.exists() && f.canRead()) {
                    db.beginTransaction();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                        String ln;
                        while ((ln = br.readLine()) != null) {
                            if (ln.trim().isEmpty()) continue;
                            try {
                                JSONObject o = new JSONObject(ln);
                                String u = o.optString("u", "").trim();
                                String m = o.optString("m", "").trim();
                                if (u.isEmpty() && m.isEmpty()) continue;
                                long ts = o.optLong("ts", System.currentTimeMillis());
                                String d = o.optString("date", formatDate(ts));
                                if (d.length() >= 10) d = d.substring(0, 10);
                                else d = formatDate(ts);
                                insertTurnInternal(db, d, ts, "archive", u, m);
                            } catch (Exception ignored) {}
                        }
                        db.setTransactionSuccessful();
                    } finally {
                        db.endTransaction();
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private long countTable(SQLiteDatabase db, String table) {
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private void insertTurnInternal(SQLiteDatabase db, String dateStr, long ts, String source, String u, String m) {
        ContentValues cv = new ContentValues();
        cv.put("date_str", dateStr);
        cv.put("created_ts", ts);
        cv.put("source", source == null ? "chat" : source);
        cv.put("user_msg", u);
        cv.put("bot_reply", m);
        db.insert("turns", null, cv);

        // Update daily episodic digest for fast multi-week timeline recall
        String snippet = u.replaceAll("\\s+", " ").trim();
        if (snippet.length() > 75) snippet = snippet.substring(0, 75);
        int curCnt = 0;
        String curSum = "";
        try (Cursor c = db.rawQuery("SELECT turn_count, summary_text FROM daily_digests WHERE date_str=?", new String[]{dateStr})) {
            if (c.moveToFirst()) {
                curCnt = c.getInt(0);
                curSum = c.getString(1);
            }
        } catch (Exception ignored) {}
        String nextSum = curSum;
        if (!snippet.isEmpty() && !curSum.contains(snippet) && curSum.length() < 460) {
            nextSum = curSum.isEmpty() ? snippet : (curSum + " • " + snippet);
        }
        ContentValues dv = new ContentValues();
        dv.put("date_str", dateStr);
        dv.put("turn_count", curCnt + 1);
        dv.put("summary_text", nextSum);
        dv.put("updated_ts", ts);
        db.insertWithOnConflict("daily_digests", null, dv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void recordTurn(String userMsg, String botReply, String source) {
        if (userMsg == null || userMsg.trim().isEmpty()) return;
        String u = userMsg.trim();
        String m = botReply == null ? "" : botReply.trim();
        if (u.length() > 2400) u = u.substring(0, 2400);
        if (m.length() > 2400) m = m.substring(0, 2400);
        long now = System.currentTimeMillis();
        String d = formatDate(now);
        SQLiteDatabase db = getWritableDatabase();
        insertTurnInternal(db, d, now, source, u, m);
    }

    public synchronized void saveFact(String category, String key, String factText, boolean pinned, String source) {
        String txt = factText == null ? "" : factText.trim();
        if (txt.isEmpty()) return;
        String cat = (category == null || category.trim().isEmpty()) ? "facts" : category.trim().toLowerCase(Locale.US);
        String fk = key == null ? "" : key.trim();
        long now = System.currentTimeMillis();
        String d = formatDate(now);
        SQLiteDatabase db = getWritableDatabase();
        // Avoid exact duplicate facts while refreshing timestamp/pinned state
        try (Cursor c = db.rawQuery("SELECT id, pinned FROM facts WHERE LOWER(fact_text)=LOWER(?) LIMIT 1", new String[]{txt})) {
            if (c.moveToFirst()) {
                long id = c.getLong(0);
                boolean wasPin = c.getInt(1) == 1;
                ContentValues up = new ContentValues();
                up.put("updated_ts", now);
                up.put("pinned", (pinned || wasPin) ? 1 : 0);
                if (!fk.isEmpty()) up.put("fact_key", fk);
                db.update("facts", up, "id=?", new String[]{String.valueOf(id)});
                return;
            }
        } catch (Exception ignored) {}
        if (!fk.isEmpty()) {
            db.delete("facts", "LOWER(fact_key)=LOWER(?) AND fact_key!=''", new String[]{fk});
        }
        ContentValues cv = new ContentValues();
        cv.put("category", cat);
        cv.put("fact_key", fk);
        cv.put("fact_text", txt);
        cv.put("date_str", d);
        cv.put("created_ts", now);
        cv.put("updated_ts", now);
        cv.put("pinned", pinned ? 1 : 0);
        cv.put("source", source == null ? "chat" : source);
        db.insert("facts", null, cv);
    }

    public synchronized int deleteMatchingFacts(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        if (q.isEmpty()) return 0;
        SQLiteDatabase db = getWritableDatabase();
        return db.delete("facts", "LOWER(fact_text) LIKE ? OR LOWER(fact_key) LIKE ?", new String[]{"%" + q + "%", "%" + q + "%"});
    }

    public synchronized void deleteFactById(long id) {
        getWritableDatabase().delete("facts", "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized void togglePinById(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.execSQL("UPDATE facts SET pinned = CASE WHEN pinned = 1 THEN 0 ELSE 1 END WHERE id = ?", new Object[]{id});
    }

    public synchronized JSONObject getStatsJson() {
        JSONObject out = new JSONObject();
        SQLiteDatabase db = getReadableDatabase();
        try {
            out.put("totalFacts", countTable(db, "facts"));
            out.put("totalTurns", countTable(db, "turns"));
            out.put("totalDays", countTable(db, "daily_digests"));
        } catch (Exception ignored) {}
        return out;
    }

    /**
     * Parses Hinglish/Hindi/English date references like:
     * "10 din pehle", "2 weeks ago", "1 mahine pehle", "kal", "parso", "aaj", "13 dec", "2026-12-13".
     * Returns a sorted unique list of target dates `yyyy-MM-dd` (with +-1 day tolerance for relative weeks/months).
     */
    public static List<String> extractTargetDatesFromQuery(String query) {
        LinkedHashSet<String> dates = new LinkedHashSet<>();
        if (query == null || query.trim().isEmpty()) return new ArrayList<>();
        String low = query.toLowerCase(Locale.US);
        long now = System.currentTimeMillis();

        Matcher isoM = Pattern.compile("\\b(20\\d{2}-\\d{2}-\\d{2})\\b").matcher(low);
        while (isoM.find()) dates.add(isoM.group(1));

        // Relative "N din pehle / N days ago"
        Matcher daysAgo = Pattern.compile("\\b(\\d{1,3})\\s*(?:din|day|days|दिन)\\s*(?:pehle|pahle|ago|back|puran[ae]?|पहले)?").matcher(low);
        while (daysAgo.find()) {
            try {
                int n = Integer.parseInt(daysAgo.group(1));
                if (n >= 0 && n <= 730) {
                    addDateWindow(dates, now - n * 86_400_000L, n >= 4 ? 1 : 0);
                }
            } catch (Exception ignored) {}
        }

        Matcher weeksAgo = Pattern.compile("\\b(\\d{1,2})\\s*(?:week|weeks|hafta|hafte|सप्ताह|हफ्ते)\\s*(?:pehle|pahle|ago|back|पहले)?").matcher(low);
        while (weeksAgo.find()) {
            try {
                int w = Integer.parseInt(weeksAgo.group(1));
                if (w >= 1 && w <= 52) addDateWindow(dates, now - w * 7L * 86_400_000L, 2);
            } catch (Exception ignored) {}
        }

        Matcher monthsAgo = Pattern.compile("\\b(\\d{1,2})\\s*(?:month|months|mahina|mahine|महीने|महीना)\\s*(?:pehle|pahle|ago|back|पहले)?").matcher(low);
        while (monthsAgo.find()) {
            try {
                int m = Integer.parseInt(monthsAgo.group(1));
                if (m >= 1 && m <= 24) addDateWindow(dates, now - m * 30L * 86_400_000L, 2);
            } catch (Exception ignored) {}
        }

        if (low.contains("parso") || low.contains("परसों") || low.contains("day before yesterday")) {
            addDateWindow(dates, now - 2L * 86_400_000L, 0);
        } else if (low.contains("kal ") || low.endsWith(" kal") || low.contains("yesterday") || low.contains("कल")) {
            addDateWindow(dates, now - 1L * 86_400_000L, 0);
        } else if (low.contains("pichle hafte") || low.contains("last week") || low.contains("पिछले हफ्ते")) {
            addDateWindow(dates, now - 7L * 86_400_000L, 2);
        } else if (low.contains("pichle mahine") || low.contains("last month") || low.contains("पिछले महीने")) {
            addDateWindow(dates, now - 30L * 86_400_000L, 2);
        }

        // Named month + day ("13 dec", "dec 13", "13 december")
        Map<String, Integer> months = new HashMap<>();
        String[] mNames = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"};
        for (int i = 0; i < mNames.length; i++) months.put(mNames[i], i);
        Matcher dm = Pattern.compile("\\b(\\d{1,2})\\s*(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\b|\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s*(\\d{1,2})\\b").matcher(low);
        while (dm.find()) {
            try {
                int day = Integer.parseInt(dm.group(1) != null ? dm.group(1) : dm.group(4));
                String monStr = dm.group(2) != null ? dm.group(2) : dm.group(3);
                Integer monIdx = months.get(monStr);
                if (monIdx != null && day >= 1 && day <= 31) {
                    Calendar cal = Calendar.getInstance();
                    int curMonth = cal.get(Calendar.MONTH);
                    int year = cal.get(Calendar.YEAR);
                    if (monIdx > curMonth + 1) year--;
                    cal.set(year, monIdx, day, 12, 0, 0);
                    dates.add(formatDate(cal.getTimeInMillis()));
                }
            } catch (Exception ignored) {}
        }
        return new ArrayList<>(dates);
    }

    private static void addDateWindow(Set<String> out, long centerMs, int radiusDays) {
        for (int d = -radiusDays; d <= radiusDays; d++) {
            out.add(formatDate(centerMs + d * 86_400_000L));
        }
    }

    public synchronized JSONObject searchAllJson(String query, int limit) {
        JSONObject out = new JSONObject();
        SQLiteDatabase db = getReadableDatabase();
        try {
            String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
            List<String> targetDates = extractTargetDatesFromQuery(q);
            List<String> tokens = expandTokens(q);

            JSONArray factsArr = new JSONArray();
            List<ScoredRow> scoredFacts = new ArrayList<>();
            try (Cursor c = db.rawQuery("SELECT id, category, fact_key, fact_text, date_str, pinned, updated_ts FROM facts ORDER BY pinned DESC, updated_ts DESC LIMIT 2000", null)) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String cat = c.getString(1);
                    String fk = c.getString(2);
                    String txt = c.getString(3);
                    String ds = c.getString(4);
                    boolean pin = c.getInt(5) == 1;
                    int sc = scoreText(q, tokens, targetDates, txt + " " + fk, ds, pin);
                    if (q.isEmpty() || sc > 0) {
                        scoredFacts.add(new ScoredRow(id, sc, ds, txt, cat, fk, pin));
                    }
                }
            }
            if (!q.isEmpty()) {
                Collections.sort(scoredFacts, (a, b) -> Integer.compare(b.score, a.score));
            }
            int cap = Math.max(10, Math.min(200, limit));
            for (int i = 0; i < Math.min(cap, scoredFacts.size()); i++) {
                ScoredRow r = scoredFacts.get(i);
                factsArr.put(new JSONObject()
                        .put("id", r.id)
                        .put("category", r.cat)
                        .put("key", r.key)
                        .put("fact", r.text)
                        .put("date", r.date)
                        .put("pinned", r.pin));
            }

            JSONArray turnsArr = new JSONArray();
            List<ScoredRow> scoredTurns = new ArrayList<>();
            String turnSql = targetDates.isEmpty()
                    ? "SELECT id, date_str, created_ts, user_msg, bot_reply FROM turns ORDER BY created_ts DESC LIMIT 2500"
                    : buildDateFilteredTurnQuery(targetDates);
            try (Cursor c = db.rawQuery(turnSql, null)) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String ds = c.getString(1);
                    long ts = c.getLong(2);
                    String u = c.getString(3);
                    String m = c.getString(4);
                    int sc = targetDates.contains(ds) ? 20 : 0;
                    sc += scoreText(q, tokens, targetDates, u + " " + m, ds, false);
                    if (q.isEmpty() || !targetDates.isEmpty() || sc > 0) {
                        String uS = u.length() > 180 ? u.substring(0, 180) + "..." : u;
                        String mS = m.length() > 220 ? m.substring(0, 220) + "..." : m;
                        scoredTurns.add(new ScoredRow(id, sc, ds + " (" + formatDateTime(ts).substring(11) + ")", "User: " + uS + " => Jarvis: " + mS, "turn", "", false));
                    }
                }
            }
            if (!q.isEmpty() && targetDates.isEmpty()) {
                Collections.sort(scoredTurns, (a, b) -> Integer.compare(b.score, a.score));
            }
            for (int i = 0; i < Math.min(35, scoredTurns.size()); i++) {
                ScoredRow r = scoredTurns.get(i);
                turnsArr.put(new JSONObject().put("id", r.id).put("date", r.date).put("summary", r.text));
            }

            JSONArray digestsArr = new JSONArray();
            try (Cursor c = db.rawQuery("SELECT date_str, turn_count, summary_text FROM daily_digests ORDER BY date_str DESC LIMIT 30", null)) {
                while (c.moveToNext()) {
                    digestsArr.put(new JSONObject()
                            .put("date", c.getString(0))
                            .put("turns", c.getInt(1))
                            .put("summary", c.getString(2)));
                }
            }

            out.put("ok", true)
                    .put("facts", factsArr)
                    .put("turns", turnsArr)
                    .put("digests", digestsArr)
                    .put("stats", getStatsJson());
        } catch (Exception e) {
            try { out.put("ok", false).put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    private String buildDateFilteredTurnQuery(List<String> dates) {
        StringBuilder sb = new StringBuilder("SELECT id, date_str, created_ts, user_msg, bot_reply FROM turns WHERE date_str IN (");
        for (int i = 0; i < dates.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("'").append(dates.get(i).replace("'", "")).append("'");
        }
        sb.append(") ORDER BY created_ts ASC LIMIT 120");
        return sb.toString();
    }

    public synchronized String buildPromptContext(
            String query,
            JSONObject prefsObj,
            JSONObject notesObj,
            JSONArray recentChatArr,
            int maxPinned,
            int maxMatched,
            int maxRecentFacts,
            int maxArchiveHits,
            int maxRecentMsgs
    ) {
        SQLiteDatabase db = getReadableDatabase();
        StringBuilder sb = new StringBuilder();
        try {
            if (prefsObj != null && prefsObj.length() > 0) {
                sb.append("User Preferences: ").append(prefsObj.toString()).append("\n");
            }
            String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
            List<String> targetDates = extractTargetDatesFromQuery(q);
            List<String> tokens = expandTokens(q);
            Set<String> seenFacts = new HashSet<>();

            // 1. Pinned Core Memories
            StringBuilder pinSb = new StringBuilder();
            int pinCnt = 0;
            try (Cursor c = db.rawQuery("SELECT fact_text, date_str FROM facts WHERE pinned=1 ORDER BY updated_ts DESC LIMIT ?",
                    new String[]{String.valueOf(Math.max(10, maxPinned))})) {
                while (c.moveToNext()) {
                    String line = "[" + c.getString(1) + "] " + c.getString(0);
                    if (seenFacts.add(c.getString(0))) {
                        pinSb.append("- ").append(line).append("\n");
                        pinCnt++;
                    }
                }
            }
            if (pinCnt > 0) {
                sb.append("Core Pinned Memories (Permanent):\n").append(pinSb);
            }

            // 2. Date-Window Exact Match (e.g., "10 din pehle" -> all memories & conversations from that exact day!)
            if (!targetDates.isEmpty()) {
                sb.append("EXACT DATE RECALL (").append(String.join(", ", targetDates)).append("):\n");
                int dateItems = 0;
                try (Cursor c = db.rawQuery(buildDateFilteredTurnQuery(targetDates), null)) {
                    while (c.moveToNext() && dateItems < 35) {
                        String u = c.getString(3).replaceAll("\\s+", " ").trim();
                        String m = c.getString(4).replaceAll("\\s+", " ").trim();
                        if (u.length() > 220) u = u.substring(0, 220) + "...";
                        if (m.length() > 220) m = m.substring(0, 220) + "...";
                        sb.append("- [").append(c.getString(1)).append("] User: ").append(u).append(" => Jarvis: ").append(m).append("\n");
                        dateItems++;
                    }
                }
                if (dateItems == 0) {
                    sb.append("- (No saved conversation recorded on that exact date; check nearby timeline digests below.)\n");
                }
            }

            // 3. Query-Matched Semantic / Keyword Facts
            JSONObject sr = searchAllJson(query, Math.max(maxMatched, 45));
            JSONArray fMatched = sr.optJSONArray("facts");
            if (!q.isEmpty() && fMatched != null && fMatched.length() > 0) {
                StringBuilder relSb = new StringBuilder();
                int relCnt = 0;
                for (int i = 0; i < Math.min(maxMatched, fMatched.length()); i++) {
                    JSONObject fo = fMatched.getJSONObject(i);
                    String ft = fo.optString("fact", "");
                    if (!ft.isEmpty() && seenFacts.add(ft)) {
                        relSb.append("- [").append(fo.optString("date", "")).append("] ").append(ft).append("\n");
                        relCnt++;
                    }
                }
                if (relCnt > 0) {
                    sb.append("Relevant Past Facts (Across ").append(getStatsJson().optLong("totalFacts")).append(" Saved):\n").append(relSb);
                }
            }

            // 4. Latest Facts Window
            StringBuilder recSb = new StringBuilder();
            int recCnt = 0;
            try (Cursor c = db.rawQuery("SELECT fact_text, date_str FROM facts ORDER BY updated_ts DESC LIMIT ?",
                    new String[]{String.valueOf(Math.max(15, maxRecentFacts))})) {
                while (c.moveToNext()) {
                    String ft = c.getString(0);
                    if (seenFacts.add(ft)) {
                        recSb.append("- [").append(c.getString(1)).append("] ").append(ft).append("\n");
                        recCnt++;
                    }
                }
            }
            if (recCnt > 0) {
                sb.append("Recent & Long-Term Facts:\n").append(recSb);
            }

            // 5. Daily Episodic Timeline (last 18 active days — always keeps past weeks visible!)
            JSONArray digests = sr.optJSONArray("digests");
            if (digests != null && digests.length() > 0) {
                sb.append("Multi-Day Episodic Timeline (Last ").append(Math.min(18, digests.length())).append(" Active Days):\n");
                for (int i = 0; i < Math.min(18, digests.length()); i++) {
                    JSONObject d = digests.getJSONObject(i);
                    sb.append("- [").append(d.optString("date", "")).append(" • ").append(d.optInt("turns", 0))
                            .append(" turns] ").append(d.optString("summary", "")).append("\n");
                }
            }

            // 6. Keyword-matched Archived Conversation Turns
            JSONArray tMatched = sr.optJSONArray("turns");
            if (!q.isEmpty() && targetDates.isEmpty() && tMatched != null && tMatched.length() > 0) {
                sb.append("Matched Historical Turns:\n");
                for (int i = 0; i < Math.min(maxArchiveHits, tMatched.length()); i++) {
                    JSONObject to = tMatched.getJSONObject(i);
                    sb.append("- [").append(to.optString("date", "")).append("] ").append(to.optString("summary", "")).append("\n");
                }
            }

            // 7. Saved Notes
            if (notesObj != null && notesObj.length() > 0) {
                sb.append("Saved Memory Notes:\n");
                Iterator<String> it = notesObj.keys();
                int count = 0;
                while (it.hasNext() && count < 20) {
                    String nk = it.next();
                    sb.append("- ").append(nk).append(": ").append(notesObj.optString(nk, "")).append("\n");
                    count++;
                }
            }

            // 8. Recent Live Cross-Session Chat Window
            if (recentChatArr != null && recentChatArr.length() > 0 && maxRecentMsgs > 0) {
                int startH = Math.max(0, recentChatArr.length() - maxRecentMsgs);
                sb.append("Recent Cross-Session Context:\n");
                for (int i = startH; i < recentChatArr.length(); i++) {
                    JSONObject h = recentChatArr.optJSONObject(i);
                    if (h == null) continue;
                    String t = h.optString("text", "").replaceAll("\\s+", " ").trim();
                    if (t.length() > 260) t = t.substring(0, 260) + "...";
                    sb.append("[").append(h.optString("role", "user")).append("]: ").append(t).append("\n");
                }
            }
        } catch (Throwable ignored) {}
        return sb.toString().trim();
    }

    private static List<String> expandTokens(String q) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (q == null || q.trim().isEmpty()) return new ArrayList<>();
        String low = q.toLowerCase(Locale.US);
        for (String t : low.split("[\\s,?!.।:/_-]+")) {
            if (t.length() >= 2) set.add(t);
        }
        String[][] groups = {
            {"naam", "name", "kaun", "kon", "identity", "mera"},
            {"site", "website", "domain", "url", "blog", "adsense", "blogger", "link"},
            {"kaam", "work", "project", "app", "banaya", "code"},
            {"pasand", "like", "favorite", "fav", "prefer", "style", "bhai"},
            {"gaana", "song", "music", "audio"},
            {"bank", "paytm", "upi", "gpay", "phonepe", "paise", "payment"},
            {"call", "phone", "number", "contact", "baat", "dost", "friend"},
            {"ads", "ad", "levelplay", "unity", "applovin", "monetag", "itch"},
            {"kal", "parso", "pehle", "din", "date", "time", "baje", "meeting", "train"}
        };
        for (String[] grp : groups) {
            boolean hit = false;
            for (String w : grp) {
                if (low.contains(w)) { hit = true; break; }
            }
            if (hit) Collections.addAll(set, grp);
        }
        return new ArrayList<>(set);
    }

    private static int scoreText(String q, List<String> tokens, List<String> targetDates, String hay, String dateStr, boolean pinned) {
        int s = pinned ? 3 : 0;
        if (targetDates != null && targetDates.contains(dateStr)) s += 20;
        if (q == null || q.isEmpty()) return s + 1;
        String hl = (hay == null ? "" : hay).toLowerCase(Locale.US);
        if (hl.contains(q)) s += 14;
        if (dateStr != null && q.contains(dateStr)) s += 14;
        for (String tk : tokens) {
            if (tk.length() >= 2 && hl.contains(tk)) s += 2;
        }
        return (targetDates != null && !targetDates.isEmpty() && targetDates.contains(dateStr))
                ? s
                : (s > (pinned ? 3 : 0) ? s : 0);
    }

    private static final class ScoredRow {
        final long id;
        final int score;
        final String date;
        final String text;
        final String cat;
        final String key;
        final boolean pin;

        ScoredRow(long id, int score, String date, String text, String cat, String key, boolean pin) {
            this.id = id;
            this.score = score;
            this.date = date;
            this.text = text;
            this.cat = cat;
            this.key = key;
            this.pin = pin;
        }
    }
}
