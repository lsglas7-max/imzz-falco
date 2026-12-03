package com.imzyyknox.gameturbo;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Short, abstract arcade particle burst. It is decorative UI only and does not depict a physical object. */
final class ArcadeFxBurstView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int skin;
    private final String[] scores = {"AMAZING", "PERFECT", "WOW!", "NICE!"};
    private final int[][] palettes = {
            {0xFFE6E6E9, 0xFF8F929B, 0xFFFFFFFF},
            {0xFFFF6D70, 0xFFFFCF66, 0xFFFFF1B8},
            {0xFF75E3C2, 0xFF8A9CFF, 0xFFD8F7FF},
            {0xFFFFB86B, 0xFF9C8BFF, 0xFFFFF2D8}
    };
    private float progress;
    private ValueAnimator animator;

    ArcadeFxBurstView(Context context, int skin) { super(context); this.skin = Math.max(0, Math.min(3, skin)); setLayerType(View.LAYER_TYPE_HARDWARE, null); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(1050); animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> { progress = (Float) a.getAnimatedValue(); invalidate(); });
        animator.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() * .5f, cy = getHeight() * .46f;
        int[] colors = palettes[skin];
        float fade = 1f - progress;
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(getResources().getDisplayMetrics().density * 2f);
        paint.setColor(withAlpha(colors[0], (int) (150 * fade)));
        canvas.drawCircle(cx, cy, getResources().getDisplayMetrics().density * (20 + progress * 105), paint);
        paint.setStrokeWidth(getResources().getDisplayMetrics().density);
        paint.setColor(withAlpha(colors[1], (int) (110 * fade)));
        canvas.drawCircle(cx, cy, getResources().getDisplayMetrics().density * (42 + progress * 150), paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 32; i++) {
            double angle = Math.PI * 2 * i / 32.0;
            float travel = getResources().getDisplayMetrics().density * (16 + progress * (65 + (i % 5) * 9));
            float x = cx + (float) Math.cos(angle) * travel;
            float y = cy + (float) Math.sin(angle) * travel;
            float radius = getResources().getDisplayMetrics().density * (1.7f + (i % 3) * .8f) * fade;
            paint.setColor(withAlpha(colors[i % colors.length], (int) (220 * fade)));
            canvas.drawCircle(x, y, radius, paint);
        }
        paint.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER); paint.setTextSize(getResources().getDisplayMetrics().scaledDensity * 22f);
        paint.setColor(withAlpha(0xFFFFFFFF, (int) (230 * fade)));
        canvas.drawText(scores[skin], cx, cy + getResources().getDisplayMetrics().density * (145 + progress * 10), paint);
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }
}
