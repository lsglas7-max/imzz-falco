package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Lightweight, non-touchable display overlay. It adds a subtle pixel-grid aesthetic, not a game framebuffer shader. */
final class PixelGridOverlayView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int strength = 2;

    PixelGridOverlayView(Context context) { super(context); setLayerType(View.LAYER_TYPE_HARDWARE, null); }
    void setStrength(int level) { strength = Math.max(1, Math.min(4, level)); invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float density = getResources().getDisplayMetrics().density;
        int step = Math.max(14, (int) (20 * density / (0.75f + strength * .12f)));
        int baseAlpha = 4 + strength * 2;
        for (int y = 0, row = 0; y < getHeight(); y += step, row++) {
            for (int x = 0, col = 0; x < getWidth(); x += step, col++) {
                int pattern = (col * 7 + row * 11 + (col ^ row)) % 9;
                if (pattern == 0 || pattern == 3 || pattern == 6) {
                    paint.setColor(pattern == 3 ? 0x18FFFFFF : 0x18000000);
                    paint.setAlpha(Math.min(26, baseAlpha + (pattern == 3 ? 3 : 0)));
                    canvas.drawRect(x, y, Math.min(getWidth(), x + step), Math.min(getHeight(), y + step), paint);
                }
            }
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density * .35f));
        paint.setColor(0x0CFFFFFF);
        for (int x = step; x < getWidth(); x += step) canvas.drawLine(x, 0, x, getHeight(), paint);
        for (int y = step; y < getHeight(); y += step) canvas.drawLine(0, y, getWidth(), y, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
