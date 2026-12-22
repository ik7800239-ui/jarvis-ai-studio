package com.auto2d.studio;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/**
 * Pure Minimal Floating Orb HUD for J.A.R.V.I.S.:
 * - Shows ONLY the glowing interactive Arc-Reactor Orb over any app when minimized/backed out.
 * - Single tap: toggle voice listen / command directly on the orb (no bloated button menus).
 * - Double tap or long press: return cleanly to full JARVIS UI.
 * - Drag: reposition and snap to screen edge.
 */
public class JarvisOverlayHud {

    public interface HostActions {
        void onVoiceRequested();
        void onToggleCallRequested();
        void onCommandSubmitted(String command);
        void onClearRequested();
        boolean onToggleMuteRequested();
        default void onStopGameRequested() {}
        default void onBankSafeModeRequested() {}
        default void onSafeBankAppRequested(String pkgOrName) {}
    }

    private final Context context;
    private final HostActions hostActions;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;

    private ArcReactorView orbReactor;
    private WindowManager.LayoutParams orbParams;

    private LinearLayout captionPill;
    private WindowManager.LayoutParams captionParams;
    private TextView txtCaptionUser;
    private TextView txtCaptionBot;
    private boolean isCaptionShown = false;
    private final StringBuilder liveCaptionUserBuf = new StringBuilder();
    private final StringBuilder liveCaptionBotBuf = new StringBuilder();
    private final Runnable hideCaptionRunnable = this::hideCaptionPillOnUi;

    private LinearLayout gamePill;
    private WindowManager.LayoutParams gamePillParams;
    private TextView txtGamePill;

    private boolean isOrbShown = false;
    private boolean isGamePillShown = false;
    private volatile boolean suppressedForBank = false;
    private boolean preBankOrb = false;
    private int autoMinimizeSec = 6;
    private long lastTapMs = 0L;
    private final Runnable singleTapVoiceRunnable = new Runnable() {
        @Override
        public void run() {
            if (hostActions != null) {
                hostActions.onVoiceRequested();
            }
        }
    };

    public JarvisOverlayHud(Context context, HostActions hostActions) {
        this.context = context.getApplicationContext();
        this.hostActions = hostActions;
    }

    public boolean isShowing() { return isOrbShown; }
    public boolean isAnyOverlayAttached() { return isOrbShown || isGamePillShown || isCaptionShown; }
    public void setAutoMinimizeSec(int seconds) { this.autoMinimizeSec = Math.max(0, Math.min(seconds, 60)); }

    public void setReactorState(ArcReactorView.State state) {
        mainHandler.post(() -> {
            if (orbReactor != null) orbReactor.setState(state);
        });
    }

    public void setCallActiveVisual(boolean active) {}
    public void setMutedVisual(boolean muted) {}

    public void showOrbOnly() {
        showOrb();
    }

    public void showOrb() {
        mainHandler.post(() -> {
            if (suppressedForBank || !Settings.canDrawOverlays(context)) return;
            ensureWindowManager();
            if (orbReactor == null) buildOrbView();
            if (!isOrbShown && windowManager != null && orbReactor != null) {
                try {
                    windowManager.addView(orbReactor, orbParams);
                    isOrbShown = true;
                } catch (Exception ignored) {}
            }
        });
    }

    public void clearBankSuppressionAndShowOrb() {
        suppressedForBank = false;
        preBankOrb = false;
        showOrb();
    }

    private void removeOverlayViewNow(View view) {
        if (view == null || windowManager == null) return;
        try {
            windowManager.removeViewImmediate(view);
        } catch (Throwable t) {
            try { windowManager.removeView(view); } catch (Throwable ignored) {}
        }
    }

    private void hideTemporarilyForBankSync() {
        if (!suppressedForBank) {
            preBankOrb = isOrbShown;
        }
        suppressedForBank = true;
        mainHandler.removeCallbacks(singleTapVoiceRunnable);
        mainHandler.removeCallbacks(hideCaptionRunnable);
        hideCaptionPillOnUi();
        hideGamePillOnUi();
        if (isOrbShown && orbReactor != null && windowManager != null) {
            removeOverlayViewNow(orbReactor);
            isOrbShown = false;
        }
    }

    public void hideTemporarilyForBank() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            hideTemporarilyForBankSync();
        } else {
            mainHandler.post(this::hideTemporarilyForBankSync);
        }
    }

    public void hideTemporarilyForBankBlocking(long timeoutMs) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            hideTemporarilyForBankSync();
            return;
        }
        final CountDownLatch latch = new CountDownLatch(1);
        mainHandler.post(() -> {
            try {
                hideTemporarilyForBankSync();
            } finally {
                latch.countDown();
            }
        });
        try { latch.await(Math.max(50L, timeoutMs), TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
    }

    public void restoreAfterBank() {
        mainHandler.post(() -> {
            if (!suppressedForBank) return;
            boolean wantOrb = preBankOrb;
            suppressedForBank = false;
            preBankOrb = false;
            if (wantOrb) showOrb();
        });
    }

    public void showAssistantPopup(boolean pinCard, String statusHint) {
        showOrb();
    }

    public void showLivePreview(boolean autoFocusInput) {
        showOrb();
    }

    public void minimizePreview() {}

    public void hideAll() {
        Runnable r = () -> {
            mainHandler.removeCallbacks(singleTapVoiceRunnable);
            mainHandler.removeCallbacks(hideCaptionRunnable);
            hideCaptionPillOnUi();
            hideGamePillOnUi();
            if (isOrbShown && orbReactor != null && windowManager != null) {
                removeOverlayViewNow(orbReactor);
                isOrbShown = false;
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            mainHandler.post(r);
        }
    }

    public void setGameMode(boolean active, String status) {
        mainHandler.post(() -> {
            if (!active) {
                hideGamePillOnUi();
                return;
            }
            if (!Settings.canDrawOverlays(context)) return;
            ensureWindowManager();
            if (gamePill == null) buildGamePill();
            if (txtGamePill != null) {
                txtGamePill.setText("Game AI: " + truncate(status == null || status.isEmpty() ? "Playing" : status, 24));
            }
            if (!isGamePillShown && windowManager != null && gamePill != null) {
                try {
                    windowManager.addView(gamePill, gamePillParams);
                    isGamePillShown = true;
                } catch (Exception ignored) {}
            }
        });
    }

    private void hideGamePillOnUi() {
        if (isGamePillShown && gamePill != null && windowManager != null) {
            removeOverlayViewNow(gamePill);
            isGamePillShown = false;
        }
    }

    private void buildGamePill() {
        gamePill = new LinearLayout(context);
        gamePill.setOrientation(LinearLayout.HORIZONTAL);
        gamePill.setGravity(Gravity.CENTER_VERTICAL);
        gamePill.setPadding(dp(10), dp(4), dp(8), dp(4));
        gamePill.setBackground(boxBg(Color.parseColor("#E6061224"), Color.parseColor("#10B981"), 16));

        txtGamePill = new TextView(context);
        txtGamePill.setText("Game AI");
        txtGamePill.setTextColor(Color.parseColor("#6EE7B7"));
        txtGamePill.setTextSize(11);
        txtGamePill.setTypeface(Typeface.DEFAULT_BOLD);
        txtGamePill.setSingleLine(true);
        txtGamePill.setEllipsize(TextUtils.TruncateAt.END);
        txtGamePill.setPadding(0, 0, dp(8), 0);
        gamePill.addView(txtGamePill);

        Button btnStopGame = new Button(context);
        btnStopGame.setText("STOP");
        btnStopGame.setTextColor(Color.parseColor("#FCA5A5"));
        btnStopGame.setTextSize(9.2f);
        btnStopGame.setTypeface(Typeface.DEFAULT_BOLD);
        btnStopGame.setBackground(boxBg(Color.parseColor("#7F1D1D"), Color.parseColor("#00E5FF"), 6));
        btnStopGame.setPadding(dp(4), dp(1), dp(4), dp(1));
        btnStopGame.setMinHeight(0);
        btnStopGame.setMinimumHeight(0);
        btnStopGame.setOnClickListener(v -> { if (hostActions != null) hostActions.onStopGameRequested(); });
        gamePill.addView(btnStopGame, new LinearLayout.LayoutParams(dp(46), dp(22)));

        gamePillParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        gamePillParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        gamePillParams.x = 0;
        gamePillParams.y = dp(6);
    }

    private void ensureCaptionPillVisible(long autoHideMs) {
        if (suppressedForBank || !Settings.canDrawOverlays(context)) return;
        ensureWindowManager();
        if (captionPill == null) buildCaptionPill();
        if (!isCaptionShown && windowManager != null && captionPill != null) {
            try {
                windowManager.addView(captionPill, captionParams);
                isCaptionShown = true;
            } catch (Exception ignored) {}
        }
        mainHandler.removeCallbacks(hideCaptionRunnable);
        if (autoHideMs > 0) {
            mainHandler.postDelayed(hideCaptionRunnable, autoHideMs);
        }
    }

    private void hideCaptionPillOnUi() {
        if (isCaptionShown && captionPill != null && windowManager != null) {
            removeOverlayViewNow(captionPill);
            isCaptionShown = false;
        }
    }

    private void buildCaptionPill() {
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int maxW = Math.min(dm.widthPixels - dp(28), dp(370));
        captionPill = new LinearLayout(context);
        captionPill.setOrientation(LinearLayout.VERTICAL);
        captionPill.setPadding(dp(14), dp(9), dp(14), dp(9));
        captionPill.setMinimumWidth(Math.min(maxW, dp(220)));
        captionPill.setBackground(boxBg(Color.parseColor("#99050B18"), Color.parseColor("#5522D3EE"), 20));
        captionPill.setOnClickListener(v -> hideCaptionPillOnUi());

        txtCaptionUser = new TextView(context);
        txtCaptionUser.setTextColor(Color.parseColor("#93C5FD"));
        txtCaptionUser.setTextSize(11.5f);
        txtCaptionUser.setMaxLines(2);
        txtCaptionUser.setEllipsize(TextUtils.TruncateAt.START);
        txtCaptionUser.setMaxWidth(maxW - dp(28));
        txtCaptionUser.setVisibility(View.GONE);
        captionPill.addView(txtCaptionUser);

        txtCaptionBot = new TextView(context);
        txtCaptionBot.setTextColor(Color.parseColor("#ECFEFF"));
        txtCaptionBot.setTextSize(13f);
        txtCaptionBot.setTypeface(Typeface.DEFAULT_BOLD);
        txtCaptionBot.setMaxLines(3);
        txtCaptionBot.setEllipsize(TextUtils.TruncateAt.START);
        txtCaptionBot.setMaxWidth(maxW - dp(28));
        txtCaptionBot.setPadding(0, dp(2), 0, 0);
        captionPill.addView(txtCaptionBot);

        captionParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        captionParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        captionParams.x = 0;
        captionParams.y = dp(46);
    }

    public void updateVoiceStatus(String status) {
        if (status == null || status.trim().isEmpty()) return;
        mainHandler.post(() -> {
            if (!isOrbShown && !isCaptionShown) return;
            ensureCaptionPillVisible(4200L);
            if (txtCaptionBot != null) {
                txtCaptionBot.setText(truncate(status.trim(), 120));
                txtCaptionBot.setVisibility(View.VISIBLE);
            }
        });
    }

    public void appendUserPrompt(String prompt) {
        setReactorState(ArcReactorView.State.WORKING);
        if (prompt == null || prompt.trim().isEmpty()) return;
        mainHandler.post(() -> {
            liveCaptionUserBuf.setLength(0);
            liveCaptionUserBuf.append(prompt.trim());
            ensureCaptionPillVisible(6500L);
            if (txtCaptionUser != null) {
                txtCaptionUser.setText("🗣️ " + truncate(liveCaptionUserBuf.toString(), 110));
                txtCaptionUser.setVisibility(View.VISIBLE);
            }
            if (txtCaptionBot != null) {
                txtCaptionBot.setText("⚡ Haan bhai, dekh raha hoon...");
                txtCaptionBot.setVisibility(View.VISIBLE);
            }
        });
    }

    public void appendJarvisReply(String reply) {
        setReactorState(ArcReactorView.State.IDLE);
        if (reply == null || reply.trim().isEmpty()) return;
        mainHandler.post(() -> {
            liveCaptionBotBuf.setLength(0);
            liveCaptionBotBuf.append(reply.trim());
            ensureCaptionPillVisible(6500L);
            if (txtCaptionBot != null) {
                txtCaptionBot.setText(truncate(liveCaptionBotBuf.toString(), 170));
                txtCaptionBot.setVisibility(View.VISIBLE);
            }
        });
    }

    public void updateLiveCaption(String role, String text, boolean isInterim, boolean isFinalTurn) {
        mainHandler.post(() -> {
            if (suppressedForBank || !Settings.canDrawOverlays(context)) return;
            if (!isOrbShown && !isCaptionShown) return;
            String clean = text == null ? "" : text.trim();
            if (clean.isEmpty() && !isFinalTurn) return;
            if ("user".equals(role) || "partial".equals(role)) {
                if (isInterim || "partial".equals(role)) {
                    ensureCaptionPillVisible(7000L);
                    if (txtCaptionUser != null) {
                        txtCaptionUser.setText("🗣️ " + truncate(clean, 120));
                        txtCaptionUser.setVisibility(View.VISIBLE);
                    }
                } else if (!clean.isEmpty()) {
                    if (liveCaptionUserBuf.length() > 160) liveCaptionUserBuf.setLength(0);
                    if (liveCaptionUserBuf.length() > 0) liveCaptionUserBuf.append(' ');
                    liveCaptionUserBuf.append(clean);
                    ensureCaptionPillVisible(7000L);
                    if (txtCaptionUser != null) {
                        txtCaptionUser.setText("🗣️ " + truncate(liveCaptionUserBuf.toString(), 120));
                        txtCaptionUser.setVisibility(View.VISIBLE);
                    }
                }
            } else {
                if (!clean.isEmpty()) {
                    if (isInterim) {
                        ensureCaptionPillVisible(7000L);
                        if (txtCaptionBot != null) {
                            txtCaptionBot.setText(truncate(clean, 165));
                            txtCaptionBot.setVisibility(View.VISIBLE);
                        }
                    } else {
                        if (liveCaptionBotBuf.length() > 240) liveCaptionBotBuf.setLength(0);
                        if (liveCaptionBotBuf.length() > 0) liveCaptionBotBuf.append(' ');
                        liveCaptionBotBuf.append(clean);
                        ensureCaptionPillVisible(7000L);
                        if (txtCaptionBot != null) {
                            txtCaptionBot.setText(truncate(liveCaptionBotBuf.toString(), 170));
                            txtCaptionBot.setVisibility(View.VISIBLE);
                        }
                    }
                }
            }
            if (isFinalTurn) {
                liveCaptionUserBuf.setLength(0);
                liveCaptionBotBuf.setLength(0);
                mainHandler.removeCallbacks(hideCaptionRunnable);
                mainHandler.postDelayed(hideCaptionRunnable, 5500L);
            }
        });
    }

    public void handleServerEvent(JSONObject event) {
        if (event == null) return;
        mainHandler.post(() -> {
            String type = event.optString("type", "");
            switch (type) {
                case "agy_start":
                case "agy_event":
                    setReactorState(ArcReactorView.State.WORKING);
                    break;
                case "agy_preview":
                case "agent_finish":
                    setReactorState(ArcReactorView.State.IDLE);
                    break;
                case "error":
                    setReactorState(ArcReactorView.State.ERROR);
                    mainHandler.postDelayed(() -> setReactorState(ArcReactorView.State.IDLE), 1600L);
                    break;
            }
        });
    }

    public void scheduleAutoMinimize() {
        mainHandler.removeCallbacks(hideCaptionRunnable);
        mainHandler.postDelayed(hideCaptionRunnable, 5200L);
    }
    public void appendLogLine(String line) {}

    private void ensureWindowManager() {
        if (windowManager == null) windowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    private int overlayWindowType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void openMainAppFromOrb() {
        try {
            Intent i = new Intent(context, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            context.startActivity(i);
        } catch (Exception ignored) {}
    }

    private void buildOrbView() {
        int size = dp(64);
        orbReactor = new ArcReactorView(context);
        orbParams = new WindowManager.LayoutParams(
                size, size, overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        orbParams.gravity = Gravity.TOP | Gravity.END;
        orbParams.x = dp(12);
        orbParams.y = dp(180);

        orbReactor.setOnTouchListener(new View.OnTouchListener() {
            private int initX, initY;
            private float downX, downY;
            private long downTime;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initX = orbParams.x;
                        initY = orbParams.y;
                        downX = e.getRawX();
                        downY = e.getRawY();
                        downTime = System.currentTimeMillis();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - downX);
                        int dy = (int) (e.getRawY() - downY);
                        if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved = true;
                        // gravity is TOP|END, so moving finger right decreases right-margin x
                        orbParams.x = Math.max(0, initX - dx);
                        orbParams.y = Math.max(dp(24), initY + dy);
                        if (isOrbShown && windowManager != null) {
                            try { windowManager.updateViewLayout(orbReactor, orbParams); } catch (Exception ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            snapOrbToEdge();
                        } else {
                            long now = System.currentTimeMillis();
                            long held = now - downTime;
                            if (held > 460L) {
                                mainHandler.removeCallbacks(singleTapVoiceRunnable);
                                openMainAppFromOrb();
                            } else if (now - lastTapMs < 320L) {
                                lastTapMs = 0L;
                                mainHandler.removeCallbacks(singleTapVoiceRunnable);
                                openMainAppFromOrb();
                            } else {
                                lastTapMs = now;
                                mainHandler.removeCallbacks(singleTapVoiceRunnable);
                                mainHandler.postDelayed(singleTapVoiceRunnable, 280L);
                            }
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void snapOrbToEdge() {
        if (!isOrbShown || windowManager == null || orbReactor == null) return;
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        int margin = dp(12);
        // orbParams.x is distance from END (right edge)
        int centerDistFromRight = orbParams.x + orbParams.width / 2;
        orbParams.x = (centerDistFromRight < screenW / 2)
                ? margin : Math.max(margin, screenW - orbParams.width - margin);
        try { windowManager.updateViewLayout(orbReactor, orbParams); } catch (Exception ignored) {}
    }

    private GradientDrawable boxBg(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(dp(1), stroke);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int v) { return Math.round(v * context.getResources().getDisplayMetrics().density); }
    private String truncate(String s, int max) { return s == null ? "" : (s.length() > max ? s.substring(0, max) + "..." : s); }
}
