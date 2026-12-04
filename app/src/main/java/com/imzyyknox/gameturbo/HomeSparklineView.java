package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Tiny home-card trend line for live CPU/GPU readings. Missing values create a gap. */
final class HomeSparklineView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final int[] history = new int[22];
    private int next;
    private int count;
    private final int color;

    HomeSparklineView(Context context, int color) {
        super(context);
        this.color = color;
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void push(int value) {
        history[next] = value < 0 ? -1 : Math.max(0, Math.min(100, value));
        next = (next + 1) % history.length;
        count = Math.min(history.length, count + 1);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f || count < 2) return;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, h * .10f));
        paint.setColor(0x33888892);
        canvas.drawLine(0f, h - 1f, w, h - 1f, paint);
        paint.setStrokeWidth(Math.max(1.35f, h * .14f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(color);
        path.reset();
        boolean started = false;
        float step = w / Math.max(1, history.length - 1);
        for (int i = 0; i < count; i++) {
            int value = history[(next - count + i + history.length) % history.length];
            if (value < 0) { started = false; continue; }
            float x = i * step;
            float y = h - 1.5f - (value / 100f) * (h - 3f);
            if (!started) { path.moveTo(x, y); started = true; }
            else path.lineTo(x, y);
        }
        canvas.drawPath(path, paint);
    }
}
