package com.auto2d.studio;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.voice.VoiceInteractionSession;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;

/**
 * Native Android Digital Assistant Session (triggered by long-pressing Power / Side Button):
 * - Opens a glowing holographic Jarvis Floating Card directly over ANY app or Lockscreen
 * - Captures system AssistScreenshot automatically (vision works even when Accessibility is OFF!)
 * - Starts Gemini 3.8 Live HD / Local Smart Voice & lets user type, inspect screen, call, message, or pin Floating HUD
 */
public class JarvisVoiceSession extends VoiceInteractionSession implements JarvisForegroundService.UiListener {

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ArcReactorView reactor;
    private TextView txtStatus;
    private TextView txtEnginePill;
    private TextView txtStream;
    private ScrollView scrollView;
    private EditText edtPrompt;
    private final StringBuilder transcript = new StringBuilder();
    private volatile boolean shotReady = false;
    private volatile boolean handingOffToOrb = false;

    public JarvisVoiceSession(Context context) {
        super(context);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        setUiEnabled(true);
    }

    @Override
    public View onCreateContentView() {
        final Context ctx = getContext();
        FrameLayout root = new FrameLayout(ctx);
        root.setBackgroundColor(Color.parseColor("#66020612"));
        root.setOnClickListener(v -> minimizeAndHandOffToOrb());

        LinearLayout sheet = new LinearLayout(ctx);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(14), dp(12), dp(14), dp(14));
        sheet.setBackground(boxBg(Color.parseColor("#F207101F"), Color.parseColor("#00E5FF"), 20));
        sheet.setClickable(true);

        // Header Row: Arc Reactor + Title + Status Badge + Controls
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        reactor = new ArcReactorView(ctx);
        reactor.setState(ArcReactorView.State.LISTENING);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        rLp.rightMargin = dp(8);
        top.addView(reactor, rLp);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("J.A.R.V.I.S. Assistant");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(15);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(tvTitle);

        txtStatus = new TextView(ctx);
        txtStatus.setText("✨ बोलें — सुन रहा हूँ...");
        txtStatus.setTextColor(Color.parseColor("#38BDF8"));
        txtStatus.setTextSize(11.5f);
        txtStatus.setSingleLine(true);
        txtStatus.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(txtStatus);
        top.addView(titleCol);

        txtEnginePill = new TextView(ctx);
        txtEnginePill.setText(shotReady ? "📸 SCREEN" : "⚡ LIVE");
        txtEnginePill.setTextColor(Color.parseColor("#34D399"));
        txtEnginePill.setTextSize(10);
        txtEnginePill.setTypeface(Typeface.DEFAULT_BOLD);
        txtEnginePill.setPadding(dp(7), dp(3), dp(7), dp(3));
        txtEnginePill.setBackground(boxBg(Color.parseColor("#0C2620"), Color.parseColor("#10B981"), 8));
        top.addView(txtEnginePill);

        Button btnFloat = chipBtn(ctx, "🫧 Float", Color.parseColor("#13203A"), Color.parseColor("#38BDF8"));
        btnFloat.setOnClickListener(v -> minimizeAndHandOffToOrb());
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(28));
        fLp.leftMargin = dp(5);
        top.addView(btnFloat, fLp);

        Button btnClose = chipBtn(ctx, "✕", Color.parseColor("#331118"), Color.parseColor("#FCA5A5"));
        btnClose.setOnClickListener(v -> closeFully());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(30), dp(28));
        cLp.leftMargin = dp(5);
        top.addView(btnClose, cLp);

        sheet.addView(top);

        // Live Stream Box
        scrollView = new ScrollView(ctx);
        scrollView.setBackground(boxBg(Color.parseColor("#AA030710"), Color.parseColor("#1B3654"), 12));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(105));
        scLp.topMargin = dp(8);
        scLp.bottomMargin = dp(8);
        scrollView.setLayoutParams(scLp);

        txtStream = new TextView(ctx);
        txtStream.setText("मैं तैयार हूँ भाई — बोलें या नीचे लिखें! (फोन कॉल, WhatsApp, स्क्रीन कंट्रोल, गेम, Settings या AntiGravity)");
        txtStream.setTextColor(Color.parseColor("#E2E8F0"));
        txtStream.setTextSize(12);
        txtStream.setPadding(dp(10), dp(8), dp(10), dp(8));
        scrollView.addView(txtStream);
        sheet.addView(scrollView);

        // Quick Power Chips
        LinearLayout chips = new LinearLayout(ctx);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, 0, 0, dp(8));

        String[][] quickItems = {
                {"👁️ स्क्रीन देखो", "स्क्रीन देखकर बताओ अभी स्क्रीन पर क्या है"},
                {"🎮 गेम", "स्क्रीन पर गेम खेलो"},
                {"🏦 Bank Mode", "__BANK__"},
                {"🪐 @agy", "__AGY__"}
        };
        for (int i = 0; i < quickItems.length; i++) {
            final String label = quickItems[i][0];
            final String cmd = quickItems[i][1];
            Button b = chipBtn(ctx, label, Color.parseColor("#0D1B2E"), Color.parseColor("#93C5FD"));
            b.setOnClickListener(v -> {
                if ("__BANK__".equals(cmd)) {
                    sendServiceAction(JarvisForegroundService.ACTION_ENTER_BANK_SAFE_MODE);
                    closeFully();
                } else if ("__AGY__".equals(cmd)) {
                    if (edtPrompt != null) {
                        edtPrompt.setText("@agy ");
                        edtPrompt.setSelection(5);
                        edtPrompt.requestFocus();
                    }
                } else {
                    dispatchPrompt(cmd);
                }
            });
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, dp(30), 1f);
            if (i > 0) bLp.leftMargin = dp(5);
            chips.addView(b, bLp);
        }
        sheet.addView(chips);

        // Input & Voice Row
        LinearLayout inputRow = new LinearLayout(ctx);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        edtPrompt = new EditText(ctx);
        edtPrompt.setHint("Jarvis से कुछ भी बोलें या लिखें...");
        edtPrompt.setTextColor(Color.WHITE);
        edtPrompt.setHintTextColor(Color.parseColor("#94A3B8"));
        edtPrompt.setTextSize(13);
        edtPrompt.setSingleLine(true);
        edtPrompt.setImeOptions(EditorInfo.IME_ACTION_SEND);
        edtPrompt.setBackground(boxBg(Color.parseColor("#0B1526"), Color.parseColor("#0284C7"), 10));
        edtPrompt.setPadding(dp(10), dp(8), dp(10), dp(8));
        edtPrompt.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        edtPrompt.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                submitInput();
                return true;
            }
            return false;
        });
        inputRow.addView(edtPrompt);

        Button btnMic = chipBtn(ctx, "🎙️", Color.parseColor("#0E2938"), Color.parseColor("#22D3EE"));
        btnMic.setOnClickListener(v -> sendServiceAction(JarvisForegroundService.ACTION_PUSH_TO_TALK));
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(dp(40), dp(38));
        mLp.leftMargin = dp(6);
        inputRow.addView(btnMic, mLp);

        Button btnGo = chipBtn(ctx, "भेजें", Color.parseColor("#00E5FF"), Color.BLACK);
        btnGo.setOnClickListener(v -> submitInput());
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(dp(56), dp(38));
        gLp.leftMargin = dp(6);
        inputRow.addView(btnGo, gLp);

        sheet.addView(inputRow);

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        int margin = dp(10);
        sheetLp.setMargins(margin, margin, margin, margin);
        root.addView(sheet, sheetLp);

        try {
            if (getWindow() != null && getWindow().getWindow() != null) {
                getWindow().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        } catch (Exception ignored) {}

        return root;
    }

    @Override
    public void onShow(Bundle args, int showFlags) {
        super.onShow(args, showFlags);
        shotReady = false;
        handingOffToOrb = false;
        JarvisForegroundService.setVoiceSessionVisible(true);
        JarvisForegroundService.addUiListener(this);
        Context ctx = getContext();
        Intent svc = new Intent(ctx, JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_ASSISTANT_TRIGGER);
        svc.putExtra("from_voice_session", true);
        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(svc);
            else ctx.startService(svc);
        } catch (Exception ignored) {}
    }

    @Override
    public void onHandleScreenshot(Bitmap screenshot) {
        super.onHandleScreenshot(screenshot);
        if (screenshot == null) return;
        try {
            int w = screenshot.getWidth(), h = screenshot.getHeight();
            int maxDim = Math.max(w, h);
            Bitmap scaled = screenshot;
            if (maxDim > 768 && maxDim > 0) {
                float scale = 768f / maxDim;
                scaled = Bitmap.createScaledBitmap(screenshot, Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 68, bos);
            if (scaled != screenshot) scaled.recycle();
            byte[] jpeg = bos.toByteArray();
            JarvisForegroundService.setLatestAssistScreenshot(jpeg);
            shotReady = true;
            mainHandler.post(() -> {
                if (txtEnginePill != null) txtEnginePill.setText("📸 SCREEN");
            });
        } catch (Exception ignored) {}
    }

    @Override
    public void onHide() {
        JarvisForegroundService.setVoiceSessionVisible(false);
        JarvisForegroundService.removeUiListener(this);
        if (!handingOffToOrb) {
            sendServiceAction(JarvisForegroundService.ACTION_STOP_LIVE_CALL);
        }
        super.onHide();
    }

    @Override
    public void onDestroy() {
        JarvisForegroundService.setVoiceSessionVisible(false);
        JarvisForegroundService.removeUiListener(this);
        super.onDestroy();
    }

    private void submitInput() {
        if (edtPrompt == null) return;
        String t = edtPrompt.getText().toString().trim();
        if (t.isEmpty()) return;
        edtPrompt.setText("");
        dispatchPrompt(t);
    }

    private void dispatchPrompt(String text) {
        appendLine("आप: " + text);
        Intent svc = new Intent(getContext(), JarvisForegroundService.class);
        svc.setAction(JarvisForegroundService.ACTION_SEND_LIVE_TEXT);
        svc.putExtra("text", text);
        try {
            if (Build.VERSION.SDK_INT >= 26) getContext().startForegroundService(svc);
            else getContext().startService(svc);
        } catch (Exception ignored) {}
    }

    private void sendServiceAction(String action) {
        try {
            Intent svc = new Intent(getContext(), JarvisForegroundService.class);
            svc.setAction(action);
            if (Build.VERSION.SDK_INT >= 26) getContext().startForegroundService(svc);
            else getContext().startService(svc);
        } catch (Exception ignored) {}
    }

    private void minimizeAndHandOffToOrb() {
        handingOffToOrb = true;
        if (Settings.canDrawOverlays(getContext())) {
            sendServiceAction(JarvisForegroundService.ACTION_SHOW_LIVE_PREVIEW);
        }
        hide();
        finish();
    }

    private void closeFully() {
        handingOffToOrb = false;
        sendServiceAction(JarvisForegroundService.ACTION_STOP_LIVE_CALL);
        hide();
        finish();
    }

    private void appendLine(String line) {
        mainHandler.post(() -> {
            if (transcript.length() > 1800) transcript.delete(0, transcript.length() - 1000);
            if (transcript.length() > 0) transcript.append("\n\n");
            transcript.append(line);
            if (txtStream != null) txtStream.setText(transcript.toString());
            if (scrollView != null) scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
        });
    }

    @Override public void onBridgeConnectionChanged(boolean connected) {}
    @Override public void onServerEvent(JSONObject event) {
        if (event != null && "agy_preview".equals(event.optString("type"))) {
            String c = event.optString("content", "").trim();
            if (!c.isEmpty()) appendLine("🪐 AntiGravity: " + (c.length() > 260 ? c.substring(0, 260) + "..." : c));
        }
    }
    @Override public void onVoiceStatusChanged(String status) {
        mainHandler.post(() -> { if (txtStatus != null && status != null) txtStatus.setText(status); });
    }
    @Override public void onLiveCallChanged(boolean active, boolean muted, boolean speaker, String role, String text) {
        if (text != null && !text.trim().isEmpty()) {
            if ("user".equals(role)) appendLine("आप: " + text);
            else if ("bot".equals(role)) appendLine("JARVIS: " + text);
            else mainHandler.post(() -> { if (txtStatus != null) txtStatus.setText(text); });
        }
    }
    @Override public void onReactorStateChanged(ArcReactorView.State state) {
        mainHandler.post(() -> { if (reactor != null) reactor.setState(state); });
    }
    @Override public void onLiveStreamText(String role, String text, boolean isInterim, boolean isFinalTurn) {
        if (!isInterim && text != null && !text.trim().isEmpty()) {
            appendLine(("user".equals(role) ? "आप: " : "JARVIS: ") + text.trim());
        }
    }

    private Button chipBtn(Context ctx, String label, int bg, int fg) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(10.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setBackground(boxBg(bg, Color.parseColor("#24456E"), 8));
        b.setPadding(dp(6), dp(2), dp(6), dp(2));
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setMinWidth(0); b.setMinimumWidth(0);
        return b;
    }

    private GradientDrawable boxBg(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(dp(1), stroke);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getContext().getResources().getDisplayMetrics().density);
    }
}
