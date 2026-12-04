package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * Non-touchable pixel-block display overlay. It draws adjustable translucent blocks,
 * grid edges and scanlines above other apps; it does not rewrite a game's framebuffer.
 */
final class PixelGridOverlayView extends View {
    private final Paint fill = new Paint(Paint.DITHER_FLAG);
    private final Paint line = new Paint(Paint.DITHER_FLAG);
    private int strength = 2;
    private int blockSizeDp = 24;
    private int palette = 0;
    private boolean mosaic = true;
    private boolean grid = true;
    private boolean dither;
    private boolean scanlines;
    private boolean edgeLight;

    PixelGridOverlayView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        fill.setAntiAlias(false);
        line.setAntiAlias(false);
        setWillNotDraw(false);
    }

    void configure(int level, int blockDp, int colorProfile, boolean useMosaic,
                   boolean useGrid, boolean useDither, boolean useScanlines, boolean useEdgeLight) {
        strength = clamp(level, 1, 4);
        blockSizeDp = clamp(blockDp, 12, 40);
        palette = clamp(colorProfile, 0, 3);
        mosaic = useMosaic;
        grid = useGrid;
        dither = useDither;
        scanlines = useScanlines;
        edgeLight = useEdgeLight;
        invalidate();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private int accentColor(int variant) {
        switch (palette) {
            case 1: { // Galaxy violet / cyan
                int[] c = {0xFF9D7BFF, 0xFF72D8FF, 0xFFB68CFF, 0xFF6F9BFF};
                return c[variant & 3];
            }
            case 2: { // Matrix green
                int[] c = {0xFF6BFF9B, 0xFF35C979, 0xFFB2FF78, 0xFF258E61};
                return c[variant & 3];
            }
            case 3: { // Amber
                int[] c = {0xFFFFD18A, 0xFFFFA84D, 0xFFFFE2AE, 0xFFCC7838};
                return c[variant & 3];
            }
            default: { // Neutral monochrome
                int[] c = {0xFFFFFFFF, 0xFFBFC3CC, 0xFF777D89, 0xFF08090D};
                return c[variant & 3];
            }
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        int step = Math.max(10, Math.round(blockSizeDp * density));
        int[] opacity = {5, 9, 14, 20};
        int baseAlpha = opacity[strength - 1];
        int width = getWidth();
        int height = getHeight();

        // Large block mosaic: intentionally sparse so game content remains visible.
        if (mosaic) {
            for (int row = 0, y = 0; y < height; row++, y += step) {
                for (int col = 0, x = 0; x < width; col++, x += step) {
                    int seed = (col * 17 + row * 31 + (col ^ (row * 3))) & 15;
                    if ((seed & 3) == 0 || seed == 7 || seed == 13) continue;
                    int alpha = clamp(baseAlpha + ((seed % 4) * 2), 0, 30);
                    fill.setColor(accentColor(seed));
                    fill.setAlpha(alpha);
                    canvas.drawRect(x, y, Math.min(width, x + step), Math.min(height, y + step), fill);
                }
            }
        }

        // Small dither pixels add an 8-bit texture without making the whole screen opaque.
        if (dither) {
            int dot = Math.max(2, Math.round(density * 2.2f));
            int stride = Math.max(step / 2, dot * 3);
            fill.setColor(accentColor(1));
            fill.setAlpha(Math.min(22, baseAlpha + 3));
            for (int y = dot; y < height; y += stride) {
                int offset = ((y / stride) & 1) == 0 ? dot : stride / 2;
                for (int x = offset; x < width; x += stride) {
                    canvas.drawRect(x, y, Math.min(width, x + dot), Math.min(height, y + dot), fill);
                }
            }
        }

        // Grid outlines keep each block visually distinct.
        if (grid) {
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(1f, density * .55f));
            line.setColor(accentColor(0));
            line.setAlpha(Math.min(24, baseAlpha + 5));
            for (int x = step; x < width; x += step) canvas.drawLine(x, 0, x, height, line);
            for (int y = step; y < height; y += step) canvas.drawLine(0, y, width, y, line);
            line.setStyle(Paint.Style.FILL);
        }

        // Optional subtle horizontal scanlines.
        if (scanlines) {
            int gap = Math.max(4, Math.round(density * 4f));
            fill.setColor(0xFF000000);
            fill.setAlpha(Math.min(18, baseAlpha + 4));
            for (int y = 0; y < height; y += gap) {
                canvas.drawRect(0, y, width, Math.min(height, y + 1), fill);
            }
        }

        // Top/left edge glints create a low-cost voxel bevel impression.
        if (edgeLight) {
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(1f, density * .7f));
            line.setColor(accentColor(0));
            line.setAlpha(Math.min(28, baseAlpha + 8));
            for (int y = 0; y < height; y += step) {
                for (int x = 0; x < width; x += step) {
                    canvas.drawLine(x + .5f, y + .5f, Math.min(width, x + step), y + .5f, line);
                    canvas.drawLine(x + .5f, y + .5f, x + .5f, Math.min(height, y + step), line);
                }
            }
            line.setStyle(Paint.Style.FILL);
        }
    }
}
