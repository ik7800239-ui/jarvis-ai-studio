package com.auto2d.studio;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Animated holographic Arc-Reactor view for JARVIS Floating Orb, Preview Pill, and Live Call HUD.
 */
public class ArcReactorView extends View {

    public enum State {
        IDLE,
        LISTENING,
        WORKING,
        SPEAKING,
        ERROR
    }

    private State state = State.IDLE;
    private float angle = 0f;
    private float pulse = 0f;

    private static final int SPHERE_PTS = 44;
    private final float[] sx = new float[SPHERE_PTS];
    private final float[] sy = new float[SPHERE_PTS];
    private final float[] sz = new float[SPHERE_PTS];

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sphereBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint midRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint particlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint coreCenterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private ValueAnimator animator;
    private long lastTickMs = 0L;
    private int cachedW = -1;
    private int cachedH = -1;
    private State cachedShaderState = null;

    public ArcReactorView(Context context) {
        super(context);
        init();
    }

    private void init() {
        double goldenAngle = Math.PI * (3.0 - Math.sqrt(5.0));
        for (int i = 0; i < SPHERE_PTS; i++) {
            double y = 1.0 - (i / (double) (SPHERE_PTS - 1)) * 2.0;
            double r = Math.sqrt(Math.max(0.0, 1.0 - y * y));
            double theta = goldenAngle * i;
            sx[i] = (float) (Math.cos(theta) * r);
            sy[i] = (float) y;
            sz[i] = (float) (Math.sin(theta) * r);
        }
        sphereBodyPaint.setStyle(Paint.Style.FILL);
        outerRingPaint.setStyle(Paint.Style.STROKE);
        outerRingPaint.setStrokeCap(Paint.Cap.ROUND);
        midRingPaint.setStyle(Paint.Style.STROKE);
        midRingPaint.setStrokeCap(Paint.Cap.ROUND);
        innerRingPaint.setStyle(Paint.Style.STROKE);
        innerRingPaint.setStrokeCap(Paint.Cap.ROUND);
        particlePaint.setStyle(Paint.Style.FILL);
        corePaint.setStyle(Paint.Style.FILL);
        coreCenterPaint.setStyle(Paint.Style.FILL);
        coreCenterPaint.setColor(Color.WHITE);
        glassHighlightPaint.setStyle(Paint.Style.STROKE);
        glassHighlightPaint.setStrokeCap(Paint.Cap.ROUND);
        glassHighlightPaint.setColor(Color.argb(115, 255, 255, 255));
        startAnimator();
    }

    public void setState(State newState) {
        if (newState == null || this.state == newState) return;
        this.state = newState;
        lastTickMs = 0L;
        invalidate();
    }

    public State getState() {
        return state;
    }

    private void startAnimator() {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 360f);
        animator.setDuration(4200);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(anim -> {
            long now = System.currentTimeMillis();
            // Save ~90% CPU/GPU in background IDLE orb (draw ~8 FPS vs 120 FPS; ~30 FPS when active)
            long minIntervalMs = (state == State.IDLE) ? 125L : 33L;
            if (now - lastTickMs < minIntervalMs) return;
            float dtScale = lastTickMs == 0L ? 1.0f : Math.min(4.0f, (now - lastTickMs) / 33.0f);
            lastTickMs = now;

            float speedMul = 1.0f;
            switch (state) {
                case WORKING: speedMul = 3.2f; break;
                case LISTENING: speedMul = 2.1f; break;
                case SPEAKING: speedMul = 1.8f; break;
                case ERROR: speedMul = 0.6f; break;
                default: speedMul = 0.45f; break;
            }
            angle = (angle + 1.4f * speedMul * dtScale) % 360f;
            pulse = (float) (0.5 + 0.5 * Math.sin(Math.toRadians(angle * 2.0)));
            invalidate();
        });
        if (getWindowVisibility() == View.VISIBLE) {
            animator.start();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (animator == null) return;
        if (visibility == View.VISIBLE && isAttachedToWindow()) {
            if (!animator.isStarted()) animator.start();
        } else {
            animator.cancel();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator != null && getWindowVisibility() == View.VISIBLE && !animator.isRunning()) {
            animator.start();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float radius = Math.min(w, h) * 0.46f;

        int primaryColor;
        int accentColor;
        int sphereEdgeColor;
        switch (state) {
            case LISTENING:
                primaryColor = Color.parseColor("#34D399");
                accentColor = Color.parseColor("#22D3EE");
                sphereEdgeColor = Color.parseColor("#064E3B");
                break;
            case WORKING:
                primaryColor = Color.parseColor("#A855F7");
                accentColor = Color.parseColor("#F59E0B");
                sphereEdgeColor = Color.parseColor("#3B0764");
                break;
            case SPEAKING:
                primaryColor = Color.parseColor("#FBBF24");
                accentColor = Color.parseColor("#22D3EE");
                sphereEdgeColor = Color.parseColor("#0C4A6E");
                break;
            case ERROR:
                primaryColor = Color.parseColor("#EF4444");
                accentColor = Color.parseColor("#F97316");
                sphereEdgeColor = Color.parseColor("#450A0A");
                break;
            default:
                primaryColor = Color.parseColor("#22D3EE");
                accentColor = Color.parseColor("#F59E0B");
                sphereEdgeColor = Color.parseColor("#041E3A");
                break;
        }

        if (w != cachedW || h != cachedH || state != cachedShaderState) {
            cachedW = w;
            cachedH = h;
            cachedShaderState = state;
            int glowCenter = Color.argb(215, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor));
            glowPaint.setShader(new RadialGradient(cx, cy, radius * 1.08f,
                    new int[]{glowCenter, Color.argb(48, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)), Color.TRANSPARENT},
                    new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            // 3D Fresnel spherical shading offset toward top-left specular key light
            sphereBodyPaint.setShader(new RadialGradient(
                    cx - radius * 0.24f, cy - radius * 0.24f, radius * 0.98f,
                    new int[]{
                            Color.argb(220, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                            Color.argb(235, 10, 34, 68),
                            Color.argb(248, Color.red(sphereEdgeColor), Color.green(sphereEdgeColor), Color.blue(sphereEdgeColor)),
                            Color.argb(245, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor))
                    },
                    new float[]{0f, 0.42f, 0.86f, 1f},
                    Shader.TileMode.CLAMP));
            outerRingPaint.setPathEffect(new DashPathEffect(new float[]{radius * 0.34f, radius * 0.16f}, 0));
        }

        int glowAlpha = state == State.IDLE ? (int) (105 + 55 * pulse) : (int) (165 + 85 * pulse);
        glowPaint.setAlpha(glowAlpha);
        canvas.drawCircle(cx, cy, radius * 1.08f, glowPaint);

        // Outer Gyro HUD Halo Ring
        outerRingPaint.setStrokeWidth(Math.max(1.8f, radius * 0.085f));
        outerRingPaint.setColor(primaryColor);
        outerRingPaint.setAlpha(state == State.IDLE ? 170 : 230);
        float rOuter = radius * 0.94f;
        arcRect.set(cx - rOuter, cy - rOuter, cx + rOuter, cy + rOuter);
        canvas.save();
        canvas.rotate(angle, cx, cy);
        canvas.drawOval(arcRect, outerRingPaint);
        canvas.restore();

        // Volumetric 3D Containment Sphere
        float sphereR = radius * (0.76f + 0.025f * pulse);
        canvas.drawCircle(cx, cy, sphereR, sphereBodyPaint);

        // Pre-compute 3D sphere rotation
        double yaw = Math.toRadians(angle * 1.15f);
        double pitch = 0.44 + 0.14 * Math.sin(yaw * 0.5);
        double cosY = Math.cos(yaw), sinY = Math.sin(yaw);
        double cosP = Math.cos(pitch), sinP = Math.sin(pitch);

        // Back-hemisphere 3D neural particles
        for (int i = 0; i < SPHERE_PTS; i++) {
            double x1 = sx[i] * cosY + sz[i] * sinY;
            double z1 = -sx[i] * sinY + sz[i] * cosY;
            double y2 = sy[i] * cosP - z1 * sinP;
            double z2 = sy[i] * sinP + z1 * cosP;
            if (z2 >= 0) continue;
            float px = cx + (float) (x1 * sphereR * 0.86f);
            float py = cy + (float) (y2 * sphereR * 0.86f);
            particlePaint.setColor(i % 2 == 0 ? primaryColor : accentColor);
            particlePaint.setAlpha((int) (45 + 55 * (1.0 + z2)));
            canvas.drawCircle(px, py, Math.max(1.1f, radius * 0.032f), particlePaint);
        }

        // Tilted 3D Plasma Orbits inside sphere
        midRingPaint.setStrokeWidth(Math.max(1.5f, radius * 0.055f));
        float rOrb = sphereR * 0.80f;
        for (int k = 0; k < 2; k++) {
            float ry = rOrb * (0.34f + 0.14f * (k == 0 ? pulse : 1f - pulse));
            arcRect.set(cx - rOrb, cy - ry, cx + rOrb, cy + ry);
            canvas.save();
            canvas.rotate((k == 0 ? angle * 1.4f : -angle * 1.7f) + k * 58f, cx, cy);
            midRingPaint.setColor(k == 0 ? accentColor : primaryColor);
            midRingPaint.setAlpha(185);
            canvas.drawOval(arcRect, midRingPaint);
            canvas.restore();
        }

        // Luminous Singularity Plasma Core
        float coreR = radius * (0.25f + 0.07f * pulse);
        corePaint.setColor(primaryColor);
        corePaint.setAlpha(190);
        canvas.drawCircle(cx, cy, coreR * 1.35f, corePaint);
        corePaint.setColor(accentColor);
        corePaint.setAlpha(245);
        canvas.drawCircle(cx, cy, coreR * 0.88f, corePaint);
        canvas.drawCircle(cx, cy, coreR * 0.48f, coreCenterPaint);

        // Front-hemisphere bright specular 3D particles
        for (int i = 0; i < SPHERE_PTS; i++) {
            double x1 = sx[i] * cosY + sz[i] * sinY;
            double z1 = -sx[i] * sinY + sz[i] * cosY;
            double y2 = sy[i] * cosP - z1 * sinP;
            double z2 = sy[i] * sinP + z1 * cosP;
            if (z2 < 0) continue;
            float px = cx + (float) (x1 * sphereR * 0.86f);
            float py = cy + (float) (y2 * sphereR * 0.86f);
            float pr = Math.max(1.5f, radius * (0.042f + 0.032f * (float) z2));
            particlePaint.setColor(i % 4 == 0 ? Color.WHITE : (i % 2 == 0 ? primaryColor : accentColor));
            particlePaint.setAlpha((int) (135 + 115 * z2));
            canvas.drawCircle(px, py, pr, particlePaint);
        }

        // Crisp Glass Fresnel Highlight Rim
        glassHighlightPaint.setStrokeWidth(Math.max(1.4f, radius * 0.045f));
        float rGlass = sphereR * 0.88f;
        arcRect.set(cx - rGlass, cy - rGlass, cx + rGlass, cy + rGlass);
        canvas.drawArc(arcRect, -145f, 75f, false, glassHighlightPaint);
    }
}
