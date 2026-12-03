package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** UI-only comparison preview: ordinary panel on the left and pixel-block texture sample on the right. */
final class GraphicPixelPreviewView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    GraphicPixelPreviewView(Context c) { super(c); setLayerType(View.LAYER_TYPE_SOFTWARE, null); }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight(), mid = w * .5f;
        p.setColor(0xFF252529); c.drawRoundRect(0, 0, w, h, 18, 18, p);
        p.setColor(0xFF39393E); c.drawRect(0, 0, mid, h, p);
        p.setColor(0xFF313139); c.drawRect(mid, 0, w, h, p);
        // A simple illustrated terrain horizon makes the texture comparison legible.
        p.setColor(0xFF777B69); c.drawRect(0, h * .46f, mid, h * .61f, p);
        p.setColor(0xFF454C3D); c.drawRect(0, h * .61f, mid, h, p);
        p.setColor(0xFF8B8D72); c.drawRect(mid, h * .46f, w, h * .61f, p);
        p.setColor(0xFF515A43); c.drawRect(mid, h * .61f, w, h, p);
        // Coarse block texture on the right half only.
        float cell = Math.max(9f, h / 12f);
        for (int y = (int) (h * .35f); y < h; y += (int) cell) {
            for (int x = (int) mid; x < w; x += (int) cell) {
                int k = ((x / (int) cell) * 17 + (y / (int) cell) * 31) & 3;
                p.setColor(new int[]{0x447B8866, 0x33515B42, 0x337F8061, 0x33515A49}[k]);
                c.drawRect(x, y, Math.min(w, x + cell), Math.min(h, y + cell), p);
            }
        }
        p.setColor(0xAAFFFFFF); p.setStrokeWidth(1.5f); c.drawLine(mid, 0, mid, h, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1f); p.setColor(0x66FFFFFF); c.drawRoundRect(0.5f, 0.5f, w - .5f, h - .5f, 18, 18, p); p.setStyle(Paint.Style.FILL);
    }
}
