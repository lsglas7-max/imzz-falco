package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.os.SystemClock;
import android.view.View;

/** Stylized non-contact galaxy light ribbon. Gestures produce soft, abstract waves only. */
final class EnergyRibbonView extends View {
    private static final int MESH_W = 12;
    private static final int MESH_H = 8;
    private static final int[] SKIN_TINTS = {
            0xFFFFFFFF, 0xFFFFD28A, 0xFF8AE8FF, 0xFFB8BED0
    };
    private static volatile Bitmap sharedBitmap;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Bitmap bitmap;
    private final float[] vertices = new float[(MESH_W + 1) * (MESH_H + 1) * 2];
    private long gestureAt;
    private float waveEnergy;
    private float waveDirection;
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
        paint.setFilterBitmap(true);
        paint.setDither(true);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        setContentDescription("Non-contact animated galaxy light ribbon. Swipe to animate.");
    }

    void setSkin(int skin) {
        int index = Math.max(0, Math.min(SKIN_TINTS.length - 1, skin));
        int tint = SKIN_TINTS[index];
        paint.setColorFilter(index == 0 ? null : new PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY));
        invalidate();
    }

    /** Called while the finger moves; the artwork bends as a stylized ribbon, not a physical tool. */
    void updateGesture(float dx, float dy, float velocityX, float velocityY) {
        float speed = (float) Math.hypot(velocityX, velocityY);
        float distance = (float) Math.hypot(dx, dy);
        waveEnergy = clamp(0.20f + speed / 2200f + distance / 700f, 0.18f, 1.0f);
        waveDirection = (float) Math.atan2(dy, dx);
        gestureAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void releaseGesture(float velocityX, float velocityY) {
        float speed = (float) Math.hypot(velocityX, velocityY);
        waveEnergy = Math.max(waveEnergy, clamp(speed / 1900f, 0.12f, 0.9f));
        if (speed > 1f) waveDirection = (float) Math.atan2(velocityY, velocityX);
        gestureAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void startFlick(float velocityX, float velocityY) {
        updateGesture(velocityX, velocityY, velocityX, velocityY);
        releaseGesture(velocityX, velocityY);
    }

    void stopAnimation() {
        waveEnergy = 0f;
        invalidate();
    }

    void setLowMemoryMode(boolean enabled) {
        lowMemoryMode = enabled;
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        postInvalidateOnAnimation();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null || getWidth() <= 0 || getHeight() <= 0) return;

        long now = SystemClock.uptimeMillis();
        float elapsed = Math.max(0L, now - gestureAt);
        float decay = (float) Math.exp(-elapsed / 520f);
        float idlePhase = now * 0.00145f;
        float gesturePhase = now * 0.0065f + waveDirection;
        // Always-on ambient movement keeps the artwork alive without a click.
        // User swipes add a stronger travelling shimmer, not physical whip mechanics.
        float amplitude = 13.5f + 54f * waveEnergy * decay;
        float width = getWidth();
        float height = getHeight();
        int index = 0;

        for (int row = 0; row <= MESH_H; row++) {
            float ny = row / (float) MESH_H;
            for (int col = 0; col <= MESH_W; col++) {
                float nx = col / (float) MESH_W;
                float envelope = nx * nx * (0.72f + 0.28f * (1f - ny));
                float travelling = (float) Math.sin(gesturePhase - nx * 7.2f + ny * 1.1f);
                float secondary = (float) Math.sin(idlePhase + nx * 4.1f - ny * 2.2f);
                float ambient = (float) Math.sin(idlePhase + nx * 5.8f + ny * 2.4f);
                float wave = travelling * amplitude * envelope
                        + secondary * 9.5f * (0.25f + envelope)
                        + ambient * 5.2f * (0.18f + envelope);
                float side = (float) Math.cos(gesturePhase * 0.68f - nx * 4.4f) * amplitude * .23f * envelope;
                vertices[index++] = nx * width + side;
                vertices[index++] = ny * height + wave;
            }
        }

        canvas.save();
        float tilt = (float) Math.sin(idlePhase * .55f) * 1.4f
                + (float) Math.sin(gesturePhase * .7f) * 2.2f * waveEnergy * decay;
        canvas.rotate(tilt, width * .5f, height * .5f);
        try {
            canvas.drawBitmapMesh(bitmap, MESH_W, MESH_H, vertices, 0, null, 0, paint);
        } catch (Throwable ignored) {
            canvas.drawBitmap(bitmap, null, new android.graphics.Rect(0, 0, getWidth(), getHeight()), paint);
        }
        canvas.restore();

        if (attached) postInvalidateDelayed(lowMemoryMode ? 68L : 34L);
        if (decay < .015f) waveEnergy = 0f;
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        waveEnergy = 0f;
        super.onDetachedFromWindow();
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
