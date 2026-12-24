package com.auto2d.studio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import org.json.JSONObject;

/**
 * Signature-protected ContentProvider sharing JARVIS AI's signed-in Google & YouTube
 * OAuth session exclusively with companion apps signed by the same developer keystore
 * (e.g., com.israil.jarvisos).
 */
public class JarvisAuthContentProvider extends ContentProvider {

    public static final String AUTHORITY = "com.example.jarvis.auth.provider";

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
        boolean connected = !access.isEmpty() || !refresh.isEmpty();

        b.putBoolean("connected", connected);
        b.putString("access_token", access);
        b.putString("refresh_token", refresh);
        b.putString("client_id", clientId);
        b.putString("email", email);
        b.putString("name", name);
        b.putString("channel_name", channel);
        try {
            b.putString("json", new JSONObject()
                .put("connected", connected)
                .put("access_token", access)
                .put("refresh_token", refresh)
                .put("client_id", clientId)
                .put("email", email)
                .put("name", name)
                .put("channel_name", channel)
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
        return new Bundle();
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (!isAuthorizedCaller()) {
            throw new SecurityException("Caller signature mismatch for JarvisAuthContentProvider");
        }
        Bundle b = buildGoogleAuthBundle();
        MatrixCursor mc = new MatrixCursor(new String[]{
            "connected", "access_token", "refresh_token", "client_id", "email", "name", "channel_name"
        });
        mc.addRow(new Object[]{
            b.getBoolean("connected") ? 1 : 0,
            b.getString("access_token", ""),
            b.getString("refresh_token", ""),
            b.getString("client_id", ""),
            b.getString("email", ""),
            b.getString("name", ""),
            b.getString("channel_name", "")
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
