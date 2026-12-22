package com.auto2d.studio;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Zero-GC high-speed MediaProjection live screen buffer (~18-24 FPS, zero 1000ms Accessibility throttle):
 * - Extracts ARGB + Luma directly from ImageReader ByteBuffer without per-frame Bitmap allocations
 * - Computes <3ms 5-signal Free Fire MAX combat telemetry:
 *   1) Crosshair red-lock (aim-assist red dot on enemy/dummy)
 *   2) Enemy red nameplate / HP overhead tag tracking (with head-level vertical offset)
 *   3) Training Ground glowing dummy / orange-yellow target tracking
 *   4) Localized foreground motion centroid when camera isn't panning
 *   5) Screen-edge red damage vignette / under-fire detection
 */
public class JarvisScreenStream {

    public static class TargetScan {
        public final boolean found;
        public final float offsetX; // -1.0 (left) .. +1.0 (right) relative to crosshair (0.5, 0.5)
        public final float offsetY; // -1.0 (up)   .. +1.0 (down)
        public final boolean inCrosshair;
        public final int score;
        public final boolean crosshairLocked;
        public final boolean underFire;
        public final String signalType;

        public TargetScan(boolean found, float offsetX, float offsetY, boolean inCrosshair, int score,
                          boolean crosshairLocked, boolean underFire, String signalType) {
            this.found = found;
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.inCrosshair = inCrosshair;
            this.score = score;
            this.crosshairLocked = crosshairLocked;
            this.underFire = underFire;
            this.signalType = signalType == null ? "none" : signalType;
        }
    }

    private final Context context;
    private final Object frameLock = new Object();
    private final AtomicBoolean streaming = new AtomicBoolean(false);

    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private HandlerThread captureThread;
    private Handler captureHandler;

    private int[] latestPixels;
    private int[] copyPixelsScratch;
    private byte[] latestLuma;
    private byte[] prevLuma;
    private byte[] rgbaRowBuf;
    private int streamWidth = 0;
    private int streamHeight = 0;
    private int realScreenW = 1080;
    private int realScreenH = 2400;
    private long lastFrameAtMs = 0L;
    private long prevFrameAtMs = 0L;
    private float fpsEstimate = 0f;

    public JarvisScreenStream(Context ctx) {
        this.context = ctx.getApplicationContext();
    }

    public boolean isStreaming() {
        return streaming.get() && projection != null && latestPixels != null && (System.currentTimeMillis() - lastFrameAtMs) < 5000L;
    }

    public int getRealScreenWidth() { return realScreenW; }
    public int getRealScreenHeight() { return realScreenH; }
    public float getCurrentFps() { return isStreaming() ? fpsEstimate : 0f; }

    public synchronized boolean startCapture(int resultCode, Intent data) {
        stopCapture();
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) context.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null || data == null) return false;
            projection = mpm.getMediaProjection(resultCode, data);
            if (projection == null) return false;

            DisplayMetrics dm = new DisplayMetrics();
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null && wm.getDefaultDisplay() != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
            } else {
                dm = context.getResources().getDisplayMetrics();
            }
            realScreenW = Math.max(480, dm.widthPixels);
            realScreenH = Math.max(480, dm.heightPixels);
            int densityDpi = Math.max(120, dm.densityDpi);

            // Downscale inside VirtualDisplay for sub-3ms GPU/CPU readback
            float scale = 480f / Math.max(realScreenW, realScreenH);
            scale = Math.min(0.6f, Math.max(0.2f, scale));
            streamWidth = Math.max(160, Math.round(realScreenW * scale));
            streamHeight = Math.max(160, Math.round(realScreenH * scale));

            captureThread = new HandlerThread("JarvisScreenStream");
            captureThread.start();
            captureHandler = new Handler(captureThread.getLooper());

            imageReader = ImageReader.newInstance(streamWidth, streamHeight, PixelFormat.RGBA_8888, 2);
            imageReader.setOnImageAvailableListener(this::onImageAvailable, captureHandler);

            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    stopCapture();
                }
            }, captureHandler);

            virtualDisplay = projection.createVirtualDisplay(
                    "JarvisTurboVision",
                    streamWidth,
                    streamHeight,
                    densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(),
                    null,
                    captureHandler);
            streaming.set(true);
            return true;
        } catch (Throwable t) {
            stopCapture();
            return false;
        }
    }

    private void onImageAvailable(ImageReader reader) {
        long now = System.currentTimeMillis();
        Image img = null;
        try {
            img = reader.acquireLatestImage();
            if (img == null) return;
            // Cap readback at ~22 FPS (~42ms min interval) so game GPU never stutters
            if (now - lastFrameAtMs < 42L) return;

            Image.Plane[] planes = img.getPlanes();
            if (planes == null || planes.length == 0) return;
            ByteBuffer buf = planes[0].getBuffer();
            int pixelStride = Math.max(4, planes[0].getPixelStride());
            int rowStride = planes[0].getRowStride();
            int w = img.getWidth();
            int h = img.getHeight();
            int len = w * h;

            if (rgbaRowBuf == null || rgbaRowBuf.length < rowStride) {
                rgbaRowBuf = new byte[rowStride];
            }

            synchronized (frameLock) {
                if (latestPixels == null || latestPixels.length != len) {
                    latestPixels = new int[len];
                    latestLuma = new byte[len];
                    prevLuma = new byte[len];
                } else {
                    byte[] tmp = prevLuma;
                    prevLuma = latestLuma;
                    latestLuma = tmp;
                }

                buf.rewind();
                for (int y = 0; y < h; y++) {
                    int rowByteStart = y * rowStride;
                    if (rowByteStart >= buf.limit()) break;
                    buf.position(rowByteStart);
                    int toRead = Math.min(rowStride, buf.remaining());
                    buf.get(rgbaRowBuf, 0, toRead);
                    int outOff = y * w;
                    for (int x = 0; x < w; x++) {
                        int p = x * pixelStride;
                        if (p + 2 >= toRead) break;
                        int r = rgbaRowBuf[p] & 0xFF;
                        int g = rgbaRowBuf[p + 1] & 0xFF;
                        int b = rgbaRowBuf[p + 2] & 0xFF;
                        int a = (p + 3 < toRead) ? (rgbaRowBuf[p + 3] & 0xFF) : 255;
                        latestPixels[outOff + x] = (a << 24) | (r << 16) | (g << 8) | b;
                        latestLuma[outOff + x] = (byte) ((r * 77 + g * 150 + b * 29) >> 8);
                    }
                }
                streamWidth = w;
                streamHeight = h;
                prevFrameAtMs = lastFrameAtMs;
                lastFrameAtMs = now;
                if (prevFrameAtMs > 0L) {
                    long dt = Math.max(16L, now - prevFrameAtMs);
                    float inst = 1000f / dt;
                    fpsEstimate = fpsEstimate <= 0f ? inst : (fpsEstimate * 0.7f + inst * 0.3f);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (img != null) {
                try { img.close(); } catch (Exception ignored) {}
            }
        }
    }

    public byte[] grabFastJpeg(int maxDim, int quality) {
        int w, h;
        int[] snapPx;
        synchronized (frameLock) {
            if (latestPixels == null || streamWidth <= 0 || streamHeight <= 0) return null;
            w = streamWidth;
            h = streamHeight;
            int len = w * h;
            if (copyPixelsScratch == null || copyPixelsScratch.length != len) {
                copyPixelsScratch = new int[len];
            }
            System.arraycopy(latestPixels, 0, copyPixelsScratch, 0, len);
            snapPx = copyPixelsScratch;
        }
        Bitmap snap = null;
        Bitmap scaled = null;
        try {
            snap = Bitmap.createBitmap(snapPx, w, h, Bitmap.Config.ARGB_8888);
            Bitmap toCompress = snap;
            int longest = Math.max(w, h);
            if (maxDim > 100 && longest > maxDim) {
                float r = maxDim / (float) longest;
                scaled = Bitmap.createScaledBitmap(snap, Math.max(1, Math.round(w * r)), Math.max(1, Math.round(h * r)), true);
                toCompress = scaled;
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream(16 * 1024);
            toCompress.compress(Bitmap.CompressFormat.JPEG, Math.max(35, Math.min(85, quality)), bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (scaled != null && !scaled.isRecycled()) scaled.recycle();
            if (snap != null && !snap.isRecycled()) snap.recycle();
        }
    }

    /**
     * Sub-3ms Free Fire MAX 5-signal combat analyzer:
     * Combines crosshair red-lock, overhead red enemy bar tracking (biased to head),
     * training-ground orange target glow, calm-background motion detection, and red edge hit alerts.
     */
    public TargetScan analyzeShooterTargetOffset() {
        int[] px;
        byte[] curY;
        byte[] oldY;
        int w, h;
        boolean hasPrevLuma;
        synchronized (frameLock) {
            if (latestPixels == null || streamWidth < 80 || streamHeight < 80
                    || (System.currentTimeMillis() - lastFrameAtMs) > 800L) {
                return new TargetScan(false, 0f, 0f, false, 0, false, false, "none");
            }
            px = latestPixels;
            curY = latestLuma;
            oldY = prevLuma;
            w = streamWidth;
            h = streamHeight;
            hasPrevLuma = (prevFrameAtMs > 0L && (lastFrameAtMs - prevFrameAtMs) < 180L && curY != null && oldY != null);
        }

        int cx = w / 2;
        int cy = h / 2;
        int crossRadX = Math.max(6, (int) (w * 0.045f));
        int crossRadY = Math.max(6, (int) (h * 0.055f));
        int radX = Math.max(10, (int) (w * 0.065f));
        int radY = Math.max(10, (int) (h * 0.085f));

        // 1. Sample outer 7% edge border sparsely for red damage vignette ("under fire")
        int borderRed = 0;
        int bMarginX = Math.max(4, (int) (w * 0.07f));
        int bMarginY = Math.max(4, (int) (h * 0.07f));
        for (int y = 2; y < h - 2; y += 6) {
            int rowOff = y * w;
            boolean yBorder = (y < bMarginY || y > h - bMarginY);
            for (int x = 2; x < w - 2; x += (yBorder ? 8 : Math.max(8, w - bMarginX * 2))) {
                int c = px[rowOff + x];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r >= 175 && g <= 85 && b <= 85 && (r - g) >= 100 && (r - b) >= 100) {
                    borderRed++;
                }
            }
        }
        boolean underFire = borderRed >= 12;

        // 2. Central combat band (nx: 18%..82%, ny: 15%..66%)
        int x0 = (int) (w * 0.18f), x1 = (int) (w * 0.82f);
        int y0 = (int) (h * 0.15f), y1 = (int) (h * 0.66f);
        long redSumX = 0, redSumY = 0;
        int redHits = 0, centerRedHits = 0, tightCrossHits = 0;

        long orgSumX = 0, orgSumY = 0;
        int orgHits = 0, centerOrgHits = 0;

        long motSumX = 0, motSumY = 0;
        int motHits = 0, motTotalSampled = 0;

        for (int y = y0; y < y1; y += 2) {
            int rowOff = y * w;
            boolean nearCenterY = Math.abs(y - cy) <= radY;
            boolean tightY = Math.abs(y - cy) <= crossRadY;
            for (int x = x0; x < x1; x += 2) {
                int idx = rowOff + x;
                int c = px[idx];
                int r = (c >> 16) & 0xFF;
                int g = (c >> 8) & 0xFF;
                int b = c & 0xFF;

                // Signal A & B: Strong crimson/red reticle dot or enemy overhead HP tag
                if (r >= 170 && g <= 95 && b <= 95 && (r - g) >= 92 && (r - b) >= 92) {
                    redSumX += x;
                    redSumY += y;
                    redHits++;
                    if (nearCenterY && Math.abs(x - cx) <= radX) centerRedHits++;
                    if (tightY && Math.abs(x - cx) <= crossRadX) tightCrossHits++;
                } else if (r >= 195 && g >= 95 && g <= 185 && b <= 75 && (r - b) >= 110) {
                    // Signal C: Training dummy / orange-amber combat marker
                    orgSumX += x;
                    orgSumY += y;
                    orgHits++;
                    if (nearCenterY && Math.abs(x - cx) <= radX) centerOrgHits++;
                }

                // Signal D: Foreground motion delta (only if previous frame recent)
                if (hasPrevLuma && (x & 3) == 0 && (y & 3) == 0) {
                    motTotalSampled++;
                    int diff = Math.abs((curY[idx] & 0xFF) - (oldY[idx] & 0xFF));
                    if (diff >= 26) {
                        motSumX += x;
                        motSumY += y;
                        motHits++;
                    }
                }
            }
        }

        // Reject full-screen red menus / banners
        boolean redValid = redHits >= 3 && redHits <= 850;
        boolean crosshairLocked = redValid && tightCrossHits >= 3;

        if (crosshairLocked) {
            float avgX = redSumX / (float) redHits;
            float avgY = redSumY / (float) redHits;
            float dx = clamp1((avgX - cx) / (w * 0.35f));
            float dy = clamp1((avgY - cy) / (h * 0.35f));
            return new TargetScan(true, dx, dy, true, redHits, true, underFire, "crosshair");
        }

        if (redValid) {
            float avgX = redSumX / (float) redHits;
            // Overhead HP/tag sits slightly above the head; drop aim target ~3.2% onto head/neck
            float avgY = (redSumY / (float) redHits) + h * 0.032f;
            float normDx = clamp1((avgX - cx) / (w * 0.34f));
            float normDy = clamp1((avgY - cy) / (h * 0.34f));
            boolean aligned = centerRedHits >= 3 || (Math.abs(normDx) <= 0.14f && Math.abs(normDy) <= 0.18f);
            return new TargetScan(true, normDx, normDy, aligned, redHits, false, underFire, "red_tag");
        }

        if (orgHits >= 6 && orgHits <= 580) {
            float avgX = orgSumX / (float) orgHits;
            float avgY = orgSumY / (float) orgHits;
            float normDx = clamp1((avgX - cx) / (w * 0.34f));
            float normDy = clamp1((avgY - cy) / (h * 0.34f));
            boolean aligned = centerOrgHits >= 4 || (Math.abs(normDx) <= 0.14f && Math.abs(normDy) <= 0.18f);
            return new TargetScan(true, normDx, normDy, aligned, orgHits, centerOrgHits >= 6, underFire, "training_target");
        }

        // Localized moving target on relatively calm background (<18% pixels moving -> not panning)
        if (hasPrevLuma && motTotalSampled > 40 && motHits >= 12 && motHits <= (motTotalSampled * 0.18f)) {
            float avgX = motSumX / (float) motHits;
            float avgY = motSumY / (float) motHits;
            float normDx = clamp1((avgX - cx) / (w * 0.36f));
            float normDy = clamp1((avgY - cy) / (h * 0.36f));
            boolean aligned = Math.abs(normDx) <= 0.14f && Math.abs(normDy) <= 0.16f;
            return new TargetScan(true, normDx, normDy, aligned, motHits, false, underFire, "motion");
        }

        return new TargetScan(false, 0f, 0f, false, 0, false, underFire, "none");
    }

    private static float clamp1(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }

    public synchronized void stopCapture() {
        streaming.set(false);
        fpsEstimate = 0f;
        if (virtualDisplay != null) {
            try { virtualDisplay.release(); } catch (Exception ignored) {}
            virtualDisplay = null;
        }
        if (imageReader != null) {
            try { imageReader.setOnImageAvailableListener(null, null); } catch (Exception ignored) {}
            try { imageReader.close(); } catch (Exception ignored) {}
            imageReader = null;
        }
        if (projection != null) {
            try { projection.stop(); } catch (Exception ignored) {}
            projection = null;
        }
        if (captureThread != null) {
            try { captureThread.quitSafely(); } catch (Exception ignored) {}
            captureThread = null;
            captureHandler = null;
        }
        synchronized (frameLock) {
            latestPixels = null;
            copyPixelsScratch = null;
            latestLuma = null;
            prevLuma = null;
            rgbaRowBuf = null;
            lastFrameAtMs = 0L;
            prevFrameAtMs = 0L;
        }
    }
}
