package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Small draggable on-screen energy-ribbon launcher. Purely decorative UI. */
final class ArcadeFxBubbleView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    ArcadeFxBubbleView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = getResources().getDisplayMetrics().density;
        float cx = getWidth() * .5f, cy = getHeight() * .5f;
        float radius = Math.min(getWidth(), getHeight()) * .47f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF0111115);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f * d);
        paint.setColor(0xDDFFFFFF);
        canvas.drawCircle(cx, cy, radius, paint);

        Path ribbon = new Path();
        ribbon.moveTo(cx - 11 * d, cy + 10 * d);
        ribbon.cubicTo(cx - 15 * d, cy - 8 * d, cx + 10 * d, cy + 11 * d, cx + 12 * d, cy - 12 * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(5f * d);
        paint.setColor(0xAA9699FF);
        paint.setShadowLayer(5 * d, 0, 0, 0xAA9D9BFF);
        canvas.drawPath(ribbon, paint);
        paint.clearShadowLayer();
        paint.setStrokeWidth(1.8f * d);
        paint.setColor(0xFFFFFFFF);
        canvas.drawPath(ribbon, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(cx + 12 * d, cy - 12 * d, 2.4f * d, paint);
        paint.setColor(0x99FFFFFF);
        canvas.drawRoundRect(new RectF(cx - 17*d, cy + 15*d, cx + 17*d, cy + 17*d), d, d, paint);
    }
}
