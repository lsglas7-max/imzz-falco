package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.os.SystemClock;
import android.view.View;

/** Animated, non-contact galaxy light ribbon. Swipe input drives a visible flowing trail. */
final class EnergyRibbonView extends View {
    private static final int MESH_W = 16;
    private static final int MESH_H = 10;
    private static final int[] SKIN_TINTS = {
            0xFFFFFFFF, 0xFFFFD28A, 0xFF8AE8FF, 0xFFB8BED0
    };
    private static final int[] TRAIL_COLORS = {
            0xFFB875FF, 0xFFFFB74D, 0xFF58DFFF, 0xFF9DA6BC
    };
    private static final int[] CORE_COLORS = {
            0xFFF7E8FF, 0xFFFFF1D6, 0xFFE7FCFF, 0xFFF0F2F7
    };
    private static volatile Bitmap sharedBitmap;

    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trailPath = new Path();
    private final PathMeasure pathMeasure = new PathMeasure();
    private final float[] vertices = new float[(MESH_W + 1) * (MESH_H + 1) * 2];
    private final float[] point = new float[2];
    private final float[] tangent = new float[2];
    private final Bitmap bitmap;
    private long gestureAt;
    private float waveEnergy = .12f;
    private float waveDirection;
    private float swipeX = 1f;
    private float swipeY;
    private int skinIndex;
    private boolean attached;
    private volatile boolean lowMemoryMode;

    EnergyRibbonView(Context context) {
        super(context);
        Bitmap decoded = sharedBitmap;
        if (decoded == null) {
            synchronized (EnergyRibbonView.class) {
                decoded = sharedBitmap;
                if (decoded == null) {
                    try {
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inScaled = false;
                        options.inSampleSize = 2;
                        decoded = BitmapFactory.decodeResource(getResources(), R.drawable.knox_energy_whip, options);
                        sharedBitmap = decoded;
                    } catch (Throwable ignored) { decoded = null; }
                }
            }
        }
        bitmap = decoded;
        bitmapPaint.setFilterBitmap(true);
        bitmapPaint.setDither(true);
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeJoin(Paint.Join.ROUND);
        corePaint.setStyle(Paint.Style.STROKE);
        corePaint.setStrokeCap(Paint.Cap.ROUND);
        corePaint.setStrokeJoin(Paint.Join.ROUND);
        sparkPaint.setStyle(Paint.Style.FILL);
        gestureAt = SystemClock.uptimeMillis();
        setContentDescription("Animated galaxy light ribbon. Swipe to animate; hold still then drag to reposition.");
    }

    void setSkin(int skin) {
        skinIndex = Math.max(0, Math.min(3, skin));
        int tint = SKIN_TINTS[skinIndex];
        bitmapPaint.setColorFilter(skinIndex == 0 ? null : new PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY));
        invalidate();
    }

    /** Receives every move event so the ribbon follows the user's swipe continuously. */
    void updateGesture(float dx, float dy, float velocityX, float velocityY) {
        float speed = (float) Math.hypot(velocityX, velocityY);
        float distance = (float) Math.hypot(dx, dy);
        waveEnergy = clamp(.34f + speed / 2600f + distance / 1250f, .30f, 1f);
        waveDirection = (float) Math.atan2(dy, dx);
        swipeX = clamp(dx / Math.max(1f, getWidth()), -1f, 1f);
        swipeY = clamp(dy / Math.max(1f, getHeight()), -1f, 1f);
        gestureAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void releaseGesture(float velocityX, float velocityY) {
        float speed = (float) Math.hypot(velocityX, velocityY);
        waveEnergy = Math.max(waveEnergy, clamp(.28f + speed / 2300f, .30f, 1f));
        if (speed > 1f) {
            waveDirection = (float) Math.atan2(velocityY, velocityX);
            swipeX = clamp(velocityX / 1900f, -1f, 1f);
            swipeY = clamp(velocityY / 1900f, -1f, 1f);
        }
        gestureAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void startFlick(float velocityX, float velocityY) {
        float speed = (float) Math.hypot(velocityX, velocityY);
        if (speed < 280f) {
            velocityX = 850f;
            velocityY = -430f;
        }
        waveDirection = (float) Math.atan2(velocityY, velocityX);
        swipeX = clamp(velocityX / 1800f, -1f, 1f);
        swipeY = clamp(velocityY / 1800f, -1f, 1f);
        waveEnergy = 1f;
        gestureAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void stopAnimation() {
        waveEnergy = 0f;
        attached = false;
        invalidate();
    }

    void setLowMemoryMode(boolean enabled) {
        lowMemoryMode = enabled;
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        gestureAt = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null || getWidth() <= 0 || getHeight() <= 0) return;

        final long now = SystemClock.uptimeMillis();
        final float elapsed = Math.max(0L, now - gestureAt);
        final float decay = (float) Math.exp(-elapsed / (lowMemoryMode ? 620f : 850f));
        final float energy = waveEnergy * decay;
        final float idle = now * .0019f;
        final float motion = now * .0095f + waveDirection;
        final float w = getWidth();
        final float h = getHeight();
        final float bend = h * (.018f + .205f * energy);
        final float sway = w * (.008f + .095f * energy);

        int index = 0;
        for (int row = 0; row <= MESH_H; row++) {
            float ny = row / (float) MESH_H;
            for (int col = 0; col <= MESH_W; col++) {
                float nx = col / (float) MESH_W;
                float envelope = (float) Math.pow(nx, 1.18f) * (.72f + .28f * (1f - ny));
                float primary = (float) Math.sin(motion - nx * 8.7f + ny * 1.35f);
                float secondary = (float) Math.sin(idle * 1.8f + nx * 5.2f - ny * 2.4f);
                float ripple = (float) Math.cos(motion * .63f + nx * 5.4f + ny * 2.0f);
                float directionBias = (swipeY * .62f - swipeX * .28f) * h * .16f * envelope * energy;
                float y = ny * h + primary * bend * envelope
                        + secondary * h * .018f * (0.25f + envelope)
                        + directionBias;
                float x = nx * w + ripple * sway * envelope
                        + swipeX * w * .055f * envelope * energy;
                vertices[index++] = x;
                vertices[index++] = y;
            }
        }

        canvas.save();
        float idleTilt = (float) Math.sin(idle * .65f) * 2.0f;
        float gestureTilt = (swipeX * 8f - swipeY * 5f) * energy
                + (float) Math.sin(motion * .48f) * 7f * energy;
        canvas.rotate(idleTilt + gestureTilt, w * .075f, h * .80f);
        try {
            canvas.drawBitmapMesh(bitmap, MESH_W, MESH_H, vertices, 0, null, 0, bitmapPaint);
        } catch (Throwable ignored) {
            canvas.drawBitmap(bitmap, null, new android.graphics.Rect(0, 0, getWidth(), getHeight()), bitmapPaint);
        }
        drawFlowTrail(canvas, w, h, energy, motion);
        canvas.restore();

        if (attached) {
            if (lowMemoryMode) postInvalidateDelayed(58L);
            else postInvalidateOnAnimation();
        }
        if (decay < .012f) waveEnergy = .10f;
    }

    private void drawFlowTrail(Canvas canvas, float w, float h, float energy, float phase) {
        float curve = (float) Math.sin(phase * .72f) * h * (.035f + .10f * energy);
        float dir = swipeY * h * .12f * energy;
        trailPath.reset();
        trailPath.moveTo(w * .105f, h * .80f);
        trailPath.cubicTo(w * (.20f + swipeX * .10f), h * .17f + curve,
                w * .72f, h * .98f - curve * .45f + dir,
                w * .91f, h * .20f + curve * .32f);
        pathMeasure.setPath(trailPath, false);

        int outer = TRAIL_COLORS[skinIndex];
        int core = CORE_COLORS[skinIndex];
        int glowAlpha = (int) (35 + 115 * energy);
        glowPaint.setColor(withAlpha(outer, glowAlpha));
        glowPaint.setStrokeWidth(h * (.025f + .042f * energy));
        glowPaint.setShadowLayer(h * (.055f + .04f * energy), 0f, 0f, withAlpha(outer, (int) (100 + 120 * energy)));
        canvas.drawPath(trailPath, glowPaint);
        glowPaint.clearShadowLayer();

        corePaint.setColor(withAlpha(core, (int) (85 + 155 * energy)));
        corePaint.setStrokeWidth(h * (.006f + .012f * energy));
        canvas.drawPath(trailPath, corePaint);

        // A small travelling set of light sparks makes the swipe response visible at a glance.
        int sparkCount = lowMemoryMode ? 6 : 11;
        for (int i = 0; i < sparkCount; i++) {
            float t = (i / (float) sparkCount + (phase * .105f) % 1f) % 1f;
            if (pathMeasure.getPosTan(pathMeasure.getLength() * t, point, tangent)) {
                float pulse = .55f + .45f * (float) Math.sin(phase * 1.7f + i * 1.9f);
                float radius = h * (.004f + .008f * energy) * pulse;
                sparkPaint.setColor(withAlpha(i % 3 == 0 ? 0xFFFFFFFF : outer,
                        (int) (80 + 155 * energy)));
                canvas.drawCircle(point[0], point[1], radius, sparkPaint);
            }
        }
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        super.onDetachedFromWindow();
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
