package com.imzyyknox.gameturbo;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Non-contact energy ribbon / arcade lash animation with reflection sparks and a score callout. */
final class ArcadeFxBurstView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int skin;
    private final String[] scores = {"AMAZING", "PERFECT", "WOW!", "NICE!"};
    private final int[][] palettes = {
            {0xFFE6E6E9, 0xFF8F929B, 0xFFFFFFFF},
            {0xFFB69BFF, 0xFF69E7FF, 0xFFFFFFFF},
            {0xFF75E3C2, 0xFF8A9CFF, 0xFFD8F7FF},
            {0xFFFFB86B, 0xFF9C8BFF, 0xFFFFF2D8}
    };
    private float progress;
    private ValueAnimator animator;

    ArcadeFxBurstView(Context context, int skin) {
        super(context);
        this.skin = Math.max(0, Math.min(3, skin));
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1120);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> { progress = (Float) a.getAnimatedValue(); invalidate(); });
        animator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final float d = getResources().getDisplayMetrics().density;
        final float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        final int[] colors = palettes[skin];
        final float fade = 1f - progress;
        final float x0 = w * .12f, y0 = h * .80f;
        final float x1 = w * .88f, y1 = h * .18f;

        Path lash = new Path();
        lash.moveTo(x0, y0);
        lash.cubicTo(w * .24f, h * .08f, w * .70f, h * .98f, x1, y1);
        PathMeasure measure = new PathMeasure(lash, false);
        float[] tip = new float[2], tangent = new float[2];
        measure.getPosTan(measure.getLength() * Math.min(1f, progress * 1.18f), tip, tangent);

        // A broad glowing outer ribbon, a bright core, and a thin reflective edge.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(withAlpha(colors[0], (int) (115 * fade)));
        paint.setStrokeWidth(17f * d);
        paint.setShadowLayer(18f * d, 0, 0, withAlpha(colors[0], (int) (210 * fade)));
        canvas.drawPath(lash, paint);
        paint.clearShadowLayer();
        paint.setStrokeWidth(7f * d);
        paint.setColor(withAlpha(colors[1], (int) (225 * fade)));
        canvas.drawPath(lash, paint);
        paint.setStrokeWidth(2.2f * d);
        paint.setColor(withAlpha(0xFFFFFFFF, (int) (245 * fade)));
        canvas.drawPath(lash, paint);

        // Expanding reflection rings where the ribbon tip lands.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * d);
        paint.setColor(withAlpha(colors[2], (int) (190 * fade)));
        canvas.drawCircle(tip[0], tip[1], (10f + progress * 62f) * d, paint);
        paint.setStrokeWidth(1f * d);
        canvas.drawCircle(tip[0], tip[1], (19f + progress * 88f) * d, paint);

        // Spark particles spread along the path. Reuse point buffers to avoid per-frame allocation.
        // The pixel skin uses square sparks.
        paint.setStyle(Paint.Style.FILL);
        float[] particlePoint = new float[2];
        float[] particleTangent = new float[2];
        for (int i = 0; i < 34; i++) {
            float seed = (i + 1) / 35f;
            float along = Math.min(1f, seed + progress * .34f);
            measure.getPosTan(measure.getLength() * along, particlePoint, particleTangent);
            double angle = (i * 2.399963229728653) + progress * 5.0;
            float spread = d * (4f + (i % 6) * 8f) * progress;
            float px = particlePoint[0] + (float) Math.cos(angle) * spread;
            float py = particlePoint[1] + (float) Math.sin(angle) * spread;
            float size = d * (1.2f + (i % 4) * .65f) * fade;
            paint.setColor(withAlpha(colors[i % colors.length], (int) (230 * fade)));
            if (skin == 3) canvas.drawRect(px-size, py-size, px+size, py+size, paint);
            else canvas.drawCircle(px, py, size, paint);
        }

        // Four small specular flashes add the polished / reflective look.
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2.0 + progress * 2.0;
            float px = tip[0] + (float) Math.cos(a) * d * (20 + i * 4) * fade;
            float py = tip[1] + (float) Math.sin(a) * d * (20 + i * 4) * fade;
            paint.setColor(withAlpha(0xFFFFFFFF, (int) (200 * fade)));
            canvas.drawCircle(px, py, d * 2.1f * fade, paint);
        }

        paint.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(getResources().getDisplayMetrics().scaledDensity * 24f);
        paint.setColor(withAlpha(0xFFFFFFFF, (int) (238 * fade)));
        paint.setShadowLayer(8 * d, 0, 0, withAlpha(colors[0], (int) (180 * fade)));
        canvas.drawText(scores[skin], w * .5f, h * .77f, paint);
        paint.clearShadowLayer();
        paint.setTextSize(getResources().getDisplayMetrics().scaledDensity * 8f);
        paint.setColor(withAlpha(0xFFE5E5EA, (int) (190 * fade)));
        canvas.drawText("IMZYY ARCADE FX", w * .5f, h * .77f + 16 * d, paint);
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }
}
