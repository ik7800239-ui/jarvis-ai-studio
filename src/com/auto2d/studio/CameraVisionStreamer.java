package com.auto2d.studio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight Camera2 Live Video Frame Streamer (front & rear camera) for Jarvis Live Video Call Mode.
 * Streams upright, compressed JPEG frames at ~1.5-2 FPS with zero external dependencies.
 */
public class CameraVisionStreamer {

    public interface Callback {
        void onFrame(byte[] jpegBytes, boolean frontFacing);
        void onError(String message);
    }

    private final Context context;
    private final Object lock = new Object();
    private final AtomicBoolean active = new AtomicBoolean(false);
    private boolean frontFacing = false;
    private int sensorOrientation = 90;
    private Callback callback;
    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader imageReader;
    private volatile long lastFrameAtMs = 0L;
    private volatile long lastUiFrameAtMs = 0L;
    private volatile byte[] latestJpeg;

    public CameraVisionStreamer(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isRunning() {
        return active.get() && cameraDevice != null;
    }

    public boolean isFrontFacing() {
        return frontFacing;
    }

    public byte[] getLatestJpeg() {
        return latestJpeg;
    }

    public boolean shouldEmitUiPreview() {
        long now = System.currentTimeMillis();
        if (now - lastUiFrameAtMs >= 320L) {
            lastUiFrameAtMs = now;
            return true;
        }
        return false;
    }

    public void start(boolean useFrontCamera, Callback cb) {
        synchronized (lock) {
            stopLocked();
            if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                if (cb != null) cb.onError("Camera permission missing — Permissions Vault me Camera Allow karein.");
                return;
            }
            this.frontFacing = useFrontCamera;
            this.callback = cb;
            active.set(true);
            camThread = new HandlerThread("JarvisCameraStream");
            camThread.start();
            camHandler = new Handler(camThread.getLooper());
            openSelectedCameraLocked();
        }
    }

    public void flip(Callback cb) {
        boolean nextFront = !this.frontFacing;
        start(nextFront, cb != null ? cb : this.callback);
    }

    public void stop() {
        synchronized (lock) {
            stopLocked();
        }
    }

    @SuppressLint("MissingPermission")
    private void openSelectedCameraLocked() {
        try {
            CameraManager cm = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) {
                notifyErr("CameraManager unavailable");
                stopLocked();
                return;
            }
            String chosenId = null;
            int wantLens = frontFacing ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Integer lens = cc.get(CameraCharacteristics.LENS_FACING);
                if (lens != null && lens == wantLens) {
                    chosenId = id;
                    Integer orient = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    sensorOrientation = orient != null ? orient : (frontFacing ? 270 : 90);
                    break;
                }
            }
            if (chosenId == null && cm.getCameraIdList().length > 0) {
                chosenId = cm.getCameraIdList()[0];
                CameraCharacteristics cc = cm.getCameraCharacteristics(chosenId);
                Integer orient = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
                sensorOrientation = orient != null ? orient : 90;
            }
            if (chosenId == null) {
                notifyErr("No camera found on device");
                stopLocked();
                return;
            }

            Size pickSize = pickReasonableYuvSize(cm.getCameraCharacteristics(chosenId));
            imageReader = ImageReader.newInstance(pickSize.getWidth(), pickSize.getHeight(), ImageFormat.YUV_420_888, 2);
            imageReader.setOnImageAvailableListener(reader -> {
                Image img = null;
                try {
                    img = reader.acquireLatestImage();
                    if (img == null || !active.get()) return;
                    long now = System.currentTimeMillis();
                    if (now - lastFrameAtMs < 350L) return;
                    lastFrameAtMs = now;

                    byte[] jpeg = yuvToRotatedJpeg(img, sensorOrientation, frontFacing);
                    if (jpeg != null && jpeg.length > 0) {
                        latestJpeg = jpeg;
                        Callback cbLocal = callback;
                        if (cbLocal != null) cbLocal.onFrame(jpeg, frontFacing);
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (img != null) {
                        try { img.close(); } catch (Exception ignored) {}
                    }
                }
            }, camHandler);

            cm.openCamera(chosenId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice camera) {
                    synchronized (lock) {
                        if (!active.get()) {
                            try { camera.close(); } catch (Exception ignored) {}
                            return;
                        }
                        cameraDevice = camera;
                        createSessionLocked();
                    }
                }

                @Override
                public void onDisconnected(CameraDevice camera) {
                    try { camera.close(); } catch (Exception ignored) {}
                    synchronized (lock) {
                        if (cameraDevice == camera) cameraDevice = null;
                    }
                }

                @Override
                public void onError(CameraDevice camera, int error) {
                    try { camera.close(); } catch (Exception ignored) {}
                    notifyErr("Camera open error (" + error + ")");
                    stop();
                }
            }, camHandler);
        } catch (Throwable t) {
            notifyErr("Camera start failed: " + t.getMessage());
            stopLocked();
        }
    }

    private void createSessionLocked() {
        try {
            if (cameraDevice == null || imageReader == null) return;
            Surface surf = imageReader.getSurface();
            cameraDevice.createCaptureSession(Collections.singletonList(surf), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession session) {
                    synchronized (lock) {
                        if (!active.get() || cameraDevice == null) return;
                        captureSession = session;
                        try {
                            CaptureRequest.Builder req = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                            req.addTarget(surf);
                            req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                            req.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                            session.setRepeatingRequest(req.build(), null, camHandler);
                        } catch (Throwable t) {
                            notifyErr("Camera capture failed: " + t.getMessage());
                        }
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession session) {
                    notifyErr("Camera session configure failed");
                }
            }, camHandler);
        } catch (Throwable t) {
            notifyErr("Camera session error: " + t.getMessage());
        }
    }

    private void notifyErr(String msg) {
        Callback cb = this.callback;
        if (cb != null) cb.onError(msg);
    }

    private void stopLocked() {
        active.set(false);
        if (captureSession != null) {
            try { captureSession.close(); } catch (Exception ignored) {}
            captureSession = null;
        }
        if (cameraDevice != null) {
            try { cameraDevice.close(); } catch (Exception ignored) {}
            cameraDevice = null;
        }
        if (imageReader != null) {
            try { imageReader.close(); } catch (Exception ignored) {}
            imageReader = null;
        }
        if (camThread != null) {
            try { camThread.quitSafely(); } catch (Exception ignored) {}
            camThread = null;
            camHandler = null;
        }
    }

    private static Size pickReasonableYuvSize(CameraCharacteristics cc) {
        Size fallback = new Size(640, 480);
        try {
            StreamConfigurationMap map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) return fallback;
            Size[] sizes = map.getOutputSizes(ImageFormat.YUV_420_888);
            if (sizes == null || sizes.length == 0) return fallback;
            Size best = fallback;
            int bestDiff = Integer.MAX_VALUE;
            for (Size s : sizes) {
                if (s.getWidth() < 320 || s.getHeight() < 240 || s.getWidth() > 960) continue;
                int diff = Math.abs(s.getWidth() - 480) + Math.abs(s.getHeight() - 360);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = s;
                }
            }
            return best;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static byte[] yuvToRotatedJpeg(Image image, int sensorDeg, boolean mirrorFront) {
        int w = image.getWidth();
        int h = image.getHeight();
        byte[] nv21 = yuv420ToNv21(image, w, h);
        YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, w, h, null);
        ByteArrayOutputStream rawOut = new ByteArrayOutputStream();
        yuv.compressToJpeg(new Rect(0, 0, w, h), 72, rawOut);
        byte[] rawJpeg = rawOut.toByteArray();

        if (sensorDeg == 0 && !mirrorFront && Math.max(w, h) <= 520) {
            return rawJpeg;
        }
        Bitmap src = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.length);
        if (src == null) return rawJpeg;
        Matrix m = new Matrix();
        if (mirrorFront) m.postScale(-1f, 1f, src.getWidth() / 2f, src.getHeight() / 2f);
        if (sensorDeg != 0) m.postRotate(mirrorFront ? ((360 - sensorDeg) % 360) : sensorDeg);
        float maxSide = Math.max(src.getWidth(), src.getHeight());
        if (maxSide > 480f) {
            float sc = 480f / maxSide;
            m.postScale(sc, sc);
        }
        Bitmap out = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        if (out != src) src.recycle();
        ByteArrayOutputStream finalOut = new ByteArrayOutputStream();
        out.compress(Bitmap.CompressFormat.JPEG, 65, finalOut);
        out.recycle();
        return finalOut.toByteArray();
    }

    private static byte[] yuv420ToNv21(Image image, int w, int h) {
        byte[] nv21 = new byte[w * h * 3 / 2];
        Image.Plane[] planes = image.getPlanes();
        ByteBuffer yBuf = planes[0].getBuffer();
        ByteBuffer uBuf = planes[1].getBuffer();
        ByteBuffer vBuf = planes[2].getBuffer();
        int yRowStride = planes[0].getRowStride();
        int yPixStride = planes[0].getPixelStride();
        int pos = 0;
        for (int r = 0; r < h; r++) {
            int rowOff = r * yRowStride;
            for (int c = 0; c < w; c++) {
                nv21[pos++] = yBuf.get(rowOff + c * yPixStride);
            }
        }
        int uvRowStride = planes[2].getRowStride();
        int uvPixStride = planes[2].getPixelStride();
        int uRowStride = planes[1].getRowStride();
        int uPixStride = planes[1].getPixelStride();
        for (int r = 0; r < h / 2; r++) {
            int vRow = r * uvRowStride;
            int uRow = r * uRowStride;
            for (int c = 0; c < w / 2; c++) {
                nv21[pos++] = vBuf.get(vRow + c * uvPixStride);
                nv21[pos++] = uBuf.get(uRow + c * uPixStride);
            }
        }
        return nv21;
    }
}
