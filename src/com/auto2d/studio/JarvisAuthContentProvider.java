package com.auto2d.studio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Signature-protected ContentProvider sharing JARVIS AI's signed-in Google & YouTube
 * OAuth session AND exposing JARVIS AI as a mutual MCP server (`mcp_rpc` / `mcp_handshake`)
 * exclusively for companion apps signed by the same developer keystore (e.g., com.israil.jarvisos).
 */
public class JarvisAuthContentProvider extends ContentProvider {

    public static final String AUTHORITY = "com.example.jarvis.auth.provider";
    public static final String SERVER_VERSION = "6.9.7";

    @Override
    public boolean onCreate() {
        return true;
    }

    private boolean isAuthorizedCaller() {
        Context ctx = getContext();
        if (ctx == null) return false;
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid()) return true;
        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();
        String callerPkg = getCallingPackage();
        if (callerPkg != null && !callerPkg.isEmpty()) {
            if (pm.checkSignatures(selfPkg, callerPkg) == PackageManager.SIGNATURE_MATCH) {
                return true;
            }
        }
        String[] pkgs = pm.getPackagesForUid(uid);
        if (pkgs == null || pkgs.length == 0) return false;
        for (String p : pkgs) {
            if (pm.checkSignatures(selfPkg, p) != PackageManager.SIGNATURE_MATCH) {
                return false;
            }
        }
        return true;
    }

    private static JSONObject prop(String type, String desc) throws Exception {
        return new JSONObject().put("type", type).put("description", desc);
    }

    private static JSONObject toolDef(String name, String desc, JSONObject props, String... req) throws Exception {
        JSONObject schema = new JSONObject().put("type", "object").put("properties", props);
        if (req != null && req.length > 0) {
            JSONArray r = new JSONArray();
            for (String s : req) r.put(s);
            schema.put("required", r);
        }
        return new JSONObject().put("name", name).put("description", desc).put("inputSchema", schema);
    }

    public static JSONArray buildMcpToolsList() {
        JSONArray tools = new JSONArray();
        try {
            tools.put(toolDef("jarvis_ai_speak",
                    "Speak any Hindi/English announcement aloud through JARVIS AI Voice/TTS engine.",
                    new JSONObject().put("text", prop("STRING", "Text message to speak aloud")),
                    "text"));
            tools.put(toolDef("jarvis_ai_overlay",
                    "Show or hide the Floating Arc-Reactor Orb or start a Live AI call in JARVIS AI.",
                    new JSONObject().put("mode", prop("STRING", "One of: show_orb, hide_orb, start_call")),
                    "mode"));
            tools.put(toolDef("jarvis_ai_device_control",
                    "Control Android system/app utilities (open_app, wifi, bluetooth, flashlight, volume, screenshot, battery, alarm_timer).",
                    new JSONObject()
                            .put("action", prop("STRING", "Tool name: system_setting, device_ui_action, device_utility, alarm_timer, jarvis_app_control"))
                            .put("args", prop("OBJECT", "JSON object matching the chosen action")),
                    "action"));
            tools.put(toolDef("jarvis_ai_screen_task",
                    "Run an autonomous multi-step Android UI Accessibility task on ANY installed app.",
                    new JSONObject()
                            .put("app", prop("STRING", "Target app name or 'current'"))
                            .put("goal", prop("STRING", "What to tap, search, read, or do on screen")),
                    "goal"));
            tools.put(toolDef("jarvis_ai_video_pipeline",
                    "Trigger JARVIS AI CineForge 3D render, daily auto-upload, or fetch viral trends.",
                    new JSONObject().put("action", prop("STRING", "One of: render_3d, daily_upload_on, switch_account, open_tab")),
                    "action"));
            tools.put(toolDef("jarvis_ai_oauth_sync",
                    "Inspect JARVIS AI Google, YouTube & Instagram OAuth connection state.",
                    new JSONObject()));
            tools.put(toolDef("jarvis_ai_status",
                    "Get live JARVIS AI service, Floating Orb, Accessibility, and Companion MCP status.",
                    new JSONObject()));
        } catch (Exception ignored) {}
        return tools;
    }

    private JSONObject buildMcpTextResult(Object idVal, JSONObject bodyObj) throws Exception {
        String txt = bodyObj.toString();
        JSONObject contentItem = new JSONObject().put("type", "text").put("text", txt);
        return new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", idVal == null ? 1 : idVal)
                .put("result", new JSONObject()
                        .put("content", new JSONArray().put(contentItem))
                        .put("structuredContent", bodyObj));
    }

    private Bundle handleMcpRpc(String rpcRaw) {
        Bundle out = new Bundle();
        try {
            Context ctx = getContext();
            if (ctx == null) {
                out.putString("json", "{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{\"code\":-32603,\"message\":\"Null context\"}}");
                return out;
            }
            JSONObject req = new JSONObject((rpcRaw == null || rpcRaw.trim().isEmpty()) ? "{}" : rpcRaw.trim());
            Object idVal = req.has("id") ? req.get("id") : 1;
            String method = req.optString("method", "tools/list");
            JSONObject params = req.optJSONObject("params");
            if (params == null) params = new JSONObject();

            if ("initialize".equals(method)) {
                JSONObject res = new JSONObject()
                        .put("jsonrpc", "2.0")
                        .put("id", idVal)
                        .put("result", new JSONObject()
                                .put("protocolVersion", "2024-11-05")
                                .put("capabilities", new JSONObject().put("tools", new JSONObject()))
                                .put("serverInfo", new JSONObject().put("name", "jarvis-ai-mcp").put("version", SERVER_VERSION)));
                out.putString("json", res.toString());
                out.putBoolean("ok", true);
                return out;
            }
            if ("tools/list".equals(method)) {
                JSONArray t = buildMcpToolsList();
                JSONObject res = new JSONObject()
                        .put("jsonrpc", "2.0")
                        .put("id", idVal)
                        .put("result", new JSONObject().put("tools", t));
                out.putString("json", res.toString());
                out.putInt("tools_count", t.length());
                out.putBoolean("ok", true);
                return out;
            }
            if (!"tools/call".equals(method)) {
                out.putString("json", new JSONObject()
                        .put("jsonrpc", "2.0").put("id", idVal)
                        .put("error", new JSONObject().put("code", -32601).put("message", "Unknown MCP method: " + method)).toString());
                return out;
            }

            String tName = params.optString("name", "").trim();
            JSONObject tArgs = params.optJSONObject("arguments");
            if (tArgs == null) tArgs = new JSONObject();
            StudioPrefs prefs = new StudioPrefs(ctx);
            JSONObject resultObj = new JSONObject();

            if ("jarvis_ai_status".equals(tName) || tName.isEmpty()) {
                resultObj.put("ok", true)
                        .put("package", ctx.getPackageName())
                        .put("version", SERVER_VERSION)
                        .put("jarvis_enabled", prefs.isJarvisEnabled())
                        .put("service_running", JarvisForegroundService.isServiceRunning())
                        .put("overlay_showing", JarvisForegroundService.isOverlayShowing())
                        .put("accessibility_active", JarvisAccessibilityService.getInstance() != null)
                        .put("bridge_connected", JarvisForegroundService.isBridgeConnected())
                        .put("youtube_connected", prefs.isYtConnected())
                        .put("instagram_connected", prefs.isIgConnected());
            } else if ("jarvis_ai_oauth_sync".equals(tName)) {
                resultObj = new JSONObject(buildGoogleAuthBundle().getString("json", "{}"));
                resultObj.put("ok", true);
                resultObj.put("youtube_connected", prefs.isYtConnected());
                resultObj.put("instagram_connected", prefs.isIgConnected());
            } else if ("jarvis_ai_speak".equals(tName)) {
                String text = tArgs.optString("text", tArgs.optString("message", "")).trim();
                if (text.isEmpty()) {
                    resultObj.put("ok", false).put("error", "Missing text");
                } else {
                    JarvisForegroundService.speakExternal(ctx, text);
                    resultObj.put("ok", true).put("spoken", text);
                }
            } else if ("jarvis_ai_overlay".equals(tName)) {
                String mode = tArgs.optString("mode", "show_orb").trim().toLowerCase();
                Intent svc = new Intent(ctx, JarvisForegroundService.class);
                if ("hide_orb".equals(mode) || "hide".equals(mode)) {
                    svc.setAction(JarvisForegroundService.ACTION_HIDE_OVERLAY);
                } else if ("start_call".equals(mode) || "call".equals(mode)) {
                    svc.setAction(JarvisForegroundService.ACTION_START_LIVE_CALL);
                } else {
                    svc.setAction(JarvisForegroundService.ACTION_SHOW_ORB_ONLY);
                }
                try {
                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(svc);
                    else ctx.startService(svc);
                    resultObj.put("ok", true).put("mode", mode);
                } catch (Exception ex) {
                    resultObj.put("ok", false).put("error", "Could not start overlay in background: " + ex.getMessage());
                }
            } else if ("jarvis_ai_screen_task".equals(tName)) {
                JSONObject reqArgs = new JSONObject()
                        .put("action", "start")
                        .put("app", tArgs.optString("app", "current"))
                        .put("goal", tArgs.optString("goal", ""));
                resultObj = JarvisForegroundService.executeAssistantDeviceCmd(ctx, "universal_screen_task", reqArgs);
            } else if ("jarvis_ai_video_pipeline".equals(tName)) {
                resultObj = JarvisForegroundService.executeAssistantDeviceCmd(ctx, "jarvis_app_control",
                        new JSONObject().put("action", tArgs.optString("action", "render_3d"))
                                .put("target", tArgs.optString("target", ""))
                                .put("value", tArgs.optString("value", "")));
            } else if ("jarvis_ai_device_control".equals(tName)) {
                String subAct = tArgs.optString("action", tArgs.optString("cmd", "check_status"));
                JSONObject subArgs = tArgs.optJSONObject("args");
                if (subArgs == null) subArgs = tArgs;
                resultObj = JarvisForegroundService.executeAssistantDeviceCmd(ctx, subAct, subArgs);
            } else {
                resultObj = JarvisForegroundService.executeAssistantDeviceCmd(ctx, tName, tArgs);
            }

            if (resultObj.length() == 0) {
                resultObj.put("ok", false).put("error", "JARVIS AI service is stopped — open JARVIS AI or run jarvis_ai_overlay(mode='show_orb') first.");
            }
            if (!resultObj.has("ok") && resultObj.has("success")) {
                resultObj.put("ok", resultObj.optBoolean("success", false));
            }
            out.putString("json", buildMcpTextResult(idVal, resultObj).toString());
            out.putBoolean("ok", resultObj.optBoolean("ok", true));
        } catch (Exception e) {
            try {
                out.putString("json", new JSONObject().put("jsonrpc", "2.0").put("id", 1)
                        .put("error", new JSONObject().put("code", -32603).put("message", String.valueOf(e.getMessage()))).toString());
            } catch (Exception ignored) {}
            out.putBoolean("ok", false);
        }
        return out;
    }

    private Bundle buildGoogleAuthBundle() {
        Bundle b = new Bundle();
        Context ctx = getContext();
        if (ctx == null) {
            b.putBoolean("connected", false);
            return b;
        }
        StudioPrefs prefs = new StudioPrefs(ctx);
        String access = prefs.getGoogleAccessToken();
        if (access.isEmpty()) access = prefs.getYtAccessToken();
        String refresh = prefs.getGoogleRefreshToken();
        if (refresh.isEmpty()) refresh = prefs.getYtRefreshToken();
        String clientId = prefs.getYtClientId();
        if (clientId.isEmpty()) clientId = StudioPrefs.DEFAULT_YT_CLIENT_ID;
        String email = prefs.getGoogleEmail();
        String name = prefs.getGoogleName();
        String channel = prefs.getYtChannelName();
        String scope = prefs.getGoogleScopes();
        boolean connected = !access.isEmpty() || !refresh.isEmpty();

        b.putBoolean("connected", connected);
        b.putString("access_token", access);
        b.putString("refresh_token", refresh);
        b.putString("client_id", clientId);
        b.putString("email", email);
        b.putString("name", name);
        b.putString("channel_name", channel);
        b.putString("scope", scope);
        try {
            b.putString("json", new JSONObject()
                .put("connected", connected)
                .put("access_token", access)
                .put("refresh_token", refresh)
                .put("client_id", clientId)
                .put("email", email)
                .put("name", name)
                .put("channel_name", channel)
                .put("scope", scope)
                .toString());
        } catch (Exception ignored) {}
        return b;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!isAuthorizedCaller()) {
            throw new SecurityException("Caller signature mismatch for JarvisAuthContentProvider");
        }
        if ("get_google_auth".equals(method)) {
            return buildGoogleAuthBundle();
        }
        if ("mcp_rpc".equals(method)) {
            return handleMcpRpc(arg);
        }
        if ("mcp_handshake".equals(method)) {
            Bundle b = new Bundle();
            Context ctx = getContext();
            if (ctx != null) {
                try {
                    StudioPrefs prefs = new StudioPrefs(ctx);
                    JSONArray peerTools = new JSONArray();
                    try {
                        JSONObject peerInfo = new JSONObject((arg == null || arg.trim().isEmpty()) ? "{}" : arg);
                        if (peerInfo.has("tools")) peerTools = peerInfo.optJSONArray("tools");
                    } catch (Exception ignored) {}
                    JSONObject spec = new JSONObject()
                            .put("id", "jarvis_os")
                            .put("name", "JarvisOS IDE & 26,888+ MCPs (Companion MCP)")
                            .put("category", "dev")
                            .put("transport", "companion_mcp")
                            .put("serverUrl", "mcp://com.israil.jarvisos.mcp.provider")
                            .put("description", "Mutual Companion MCP link to JarvisOS APK (Coding, Terminal, 26,888+ MCPs, Video Engine & Social Auto)")
                            .put("enabled", true)
                            .put("connected", true)
                            .put("hasAuthToken", true)
                            .put("lastStatus", "online")
                            .put("tools", peerTools == null ? new JSONArray() : peerTools)
                            .put("standalone", true);
                    prefs.saveStandaloneMcp(spec);
                    StudioWebBridge.notifyCompanionMcpChanged();
                } catch (Exception ignored) {}
            }
            JSONArray tools = buildMcpToolsList();
            b.putBoolean("ok", true);
            b.putString("package", ctx != null ? ctx.getPackageName() : "com.example.jarvis");
            b.putString("version", SERVER_VERSION);
            b.putString("tools_json", tools.toString());
            b.putInt("tools_count", tools.length());
            return b;
        }
        if ("mcp_disconnect".equals(method)) {
            Context ctx = getContext();
            if (ctx != null) {
                try {
                    new StudioPrefs(ctx).removeStandaloneMcp("jarvis_os");
                    StudioWebBridge.notifyCompanionMcpChanged();
                } catch (Exception ignored) {}
            }
            Bundle b = new Bundle();
            b.putBoolean("ok", true);
            return b;
        }
        return new Bundle();
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (!isAuthorizedCaller()) {
            throw new SecurityException("Caller signature mismatch for JarvisAuthContentProvider");
        }
        Bundle b = buildGoogleAuthBundle();
        MatrixCursor mc = new MatrixCursor(new String[]{
            "connected", "access_token", "refresh_token", "client_id", "email", "name", "channel_name", "scope"
        });
        mc.addRow(new Object[]{
            b.getBoolean("connected") ? 1 : 0,
            b.getString("access_token", ""),
            b.getString("refresh_token", ""),
            b.getString("client_id", ""),
            b.getString("email", ""),
            b.getString("name", ""),
            b.getString("channel_name", ""),
            b.getString("scope", "")
        });
        return mc;
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.item/vnd.com.example.jarvis.auth";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
