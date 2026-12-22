package com.auto2d.studio;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Self-Update Downloader & Android Package Installer Helper.
 * Downloads signed APKs rebuilt by AntiGravity in Termux and triggers native Android in-place update.
 */
public class ApkUpdater {

    public interface Callback {
        void onProgress(int pct, String msg);
        void onDone(boolean ok, String msg);
    }

    public static void downloadAndInstall(Context ctx, String apkUrl, Callback cb) {
        new Thread(() -> {
            try {
                if (Build.VERSION.SDK_INT >= 26 && !ctx.getPackageManager().canRequestPackageInstalls()) {
                    if (cb != null) cb.onDone(false, "NEED_INSTALL_PERMISSION");
                    return;
                }
                if (cb != null) cb.onProgress(8, "नया Jarvis APK डाउनलोड हो रहा है...");

                File updDir = new File(ctx.getFilesDir(), "updates");
                if (!updDir.exists()) updDir.mkdirs();
                File apkFile = new File(updDir, "jarvis-update.apk");

                HttpURLConnection conn = (HttpURLConnection) new URL(apkUrl).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(30000);
                conn.connect();
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new Exception("Server HTTP " + code);
                }

                int total = conn.getContentLength();
                try (InputStream is = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(apkFile)) {
                    byte[] buf = new byte[16384];
                    int r;
                    long readTotal = 0;
                    while ((r = is.read(buf)) != -1) {
                        fos.write(buf, 0, r);
                        readTotal += r;
                        if (cb != null && total > 0) {
                            int pct = 10 + (int) ((readTotal * 80L) / total);
                            cb.onProgress(Math.min(92, pct), "डाउनलोड: " + (readTotal / 1024L) + " KB");
                        }
                    }
                }

                if (cb != null) cb.onProgress(96, "Android इंस्टॉलर खुल रहा है...");
                Uri contentUri = MediaContentProvider.uriForUpdateApk(apkFile.getName());
                Intent installIntent = new Intent(Intent.ACTION_VIEW);
                installIntent.setDataAndType(contentUri, "application/vnd.android.package-archive");
                installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(installIntent);

                if (cb != null) cb.onDone(true, "इंस्टॉलर खुल गया—Update दबाएँ!");
            } catch (Exception e) {
                if (cb != null) cb.onDone(false, "Self-Update त्रुटि: " + e.getMessage());
            }
        }).start();
    }

    public static void openUnknownSourcesSettings(Context ctx) {
        if (Build.VERSION.SDK_INT >= 26) {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + ctx.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        }
    }
}
