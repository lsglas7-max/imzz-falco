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

/**
 * Decorative, non-contact galaxy energy ribbon. The bitmap is gently warped as a visual effect;
 * this is not a physical-object simulation. A short damped wave makes the art feel less rigid.
 */
final class EnergyRibbonView extends View {
    private static final int MESH_W = 14;
    private static final int MESH_H = 9;
    private static final long ANIMATION_MS = 820L;
    private static final int[] SKIN_TINTS = {
            0xFFFFFFFF, 0xFFFFD28A, 0xFF8AE8FF, 0xFFB8BED0
    };

    private static volatile Bitmap sharedBitmap;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Bitmap bitmap;
    private final float[] vertices = new float[(MESH_W + 1) * (MESH_H + 1) * 2];
    private long animationStart;
    private float amplitude = 18f;
    private float gestureBias = 0f;
    private boolean animating;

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
                    } catch (Throwable ignored) {
                        decoded = null;
                    }
                }
            }
        }
        bitmap = decoded;
        paint.setFilterBitmap(true);
        paint.setDither(true);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setContentDescription("Animated decorative galaxy energy ribbon");
    }

    void setSkin(int skin) {
        int index = Math.max(0, Math.min(SKIN_TINTS.length - 1, skin));
        int tint = SKIN_TINTS[index];
        paint.setColorFilter(index == 0 ? null : new PorterDuffColorFilter(tint, PorterDuff.Mode.MULTIPLY));
        invalidate();
    }

    void startFlick(float velocityX, float velocityY) {
        float speed = (float) Math.hypot(velocityX, velocityY);
        amplitude = Math.max(12f, Math.min(38f, 12f + speed * 0.055f));
        gestureBias = Math.max(-0.75f, Math.min(0.75f, velocityY / Math.max(180f, speed + 1f)));
        animationStart = SystemClock.uptimeMillis();
        animating = true;
        invalidate();
    }

    void stopAnimation() {
        animating = false;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null || getWidth() <= 0 || getHeight() <= 0) return;

        float width = getWidth();
        float height = getHeight();
        float elapsed = animating ? SystemClock.uptimeMillis() - animationStart : ANIMATION_MS;
        float t = Math.min(1f, elapsed / (float) ANIMATION_MS);
        float damping = animating ? (float) Math.exp(-elapsed / 260f) : 0f;
        float phase = elapsed * 0.019f;
        float px = width / MESH_W;
        float py = height / MESH_H;

        int index = 0;
        for (int row = 0; row <= MESH_H; row++) {
            float ny = row / (float) MESH_H;
            for (int col = 0; col <= MESH_W; col++) {
                float nx = col / (float) MESH_W;
                float envelope = nx * nx * (0.65f + 0.35f * (1f - ny));
                float wave = (float) Math.sin(phase - nx * 6.7f + ny * 0.72f + gestureBias)
                        * amplitude * damping * envelope;
                float secondary = (float) Math.sin(phase * 0.57f - nx * 3.8f)
                        * amplitude * 0.16f * damping * envelope;
                vertices[index++] = nx * width + secondary;
                vertices[index++] = ny * height + wave;
            }
        }

        try {
            canvas.drawBitmapMesh(bitmap, MESH_W, MESH_H, vertices, 0, null, 0, paint);
        } catch (Throwable ignored) {
            canvas.drawBitmap(bitmap, null, new android.graphics.Rect(0, 0, getWidth(), getHeight()), paint);
        }

        if (animating && elapsed < ANIMATION_MS) {
            postInvalidateOnAnimation();
        } else {
            animating = false;
        }
    }

    @Override protected void onDetachedFromWindow() {
        animating = false;
        super.onDetachedFromWindow();
    }
}
