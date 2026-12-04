package com.imzyyknox.gameturbo;

import android.animation.Animator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/**
 * Before / after slider. Left of the divider shows the original texture, right of it the potato
 * texture. Drag the divider anywhere (a tap jumps there); it stops hard at both edges so the
 * whole image can be seen as original or as potato.
 */
final class TextureCompareView extends View {
    private final Paint image = new Paint();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint checkerPaint = new Paint();
    private final RectF box = new RectF();
    private final RectF pill = new RectF();
    private final Path chevron = new Path();
    private final float density;
    private Bitmap before;
    private Bitmap after;
    private String leftLabel = "ASLI";
    private String rightLabel = "POTATO";
    private float split = 0.5f;
    private boolean hintPlayed;
    private boolean atEdge;
    private ValueAnimator animator;

    TextureCompareView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        image.setFilterBitmap(false);
        image.setAntiAlias(false);
        image.setDither(false);
        label.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        label.setTextSize(10f * density);
        label.setLetterSpacing(0.08f);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        int cell = Math.max(2, (int) (8 * density));
        Bitmap tile = Bitmap.createBitmap(cell * 2, cell * 2, Bitmap.Config.ARGB_8888);
        Canvas tc = new Canvas(tile);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFF2A2A2F); tc.drawRect(0, 0, cell * 2, cell * 2, fill);
        fill.setColor(0xFF1E1E22); tc.drawRect(0, 0, cell, cell, fill); tc.drawRect(cell, cell, cell * 2, cell * 2, fill);
        checkerPaint.setShader(new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        setContentDescription("Perbandingan tekstur asli dan potato. Geser garis ke kiri atau kanan.");
    }

    /** The view does not own the bitmaps and never recycles them. */
    void setImages(Bitmap beforeBitmap, Bitmap afterBitmap, String leftText, String rightText) {
        before = beforeBitmap;
        after = afterBitmap;
        leftLabel = leftText;
        rightLabel = rightText;
        computeBox();
        invalidate();
        if (!hintPlayed && getWidth() > 0 && before != null) playHint();
    }

    float getSplit() { return split; }

    void setSplit(float value) {
        split = Math.max(0f, Math.min(1f, value));
        invalidate();
    }

    /** Short sweep that shows the user the divider can be slid. */
    void playHint() {
        hintPlayed = true;
        cancelAnimation();
        animator = ValueAnimator.ofFloat(split, 0.12f, 0.88f, 0.5f);
        animator.setDuration(1500);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        animator.addUpdateListener(a -> setSplit((Float) a.getAnimatedValue()));
        animator.start();
    }

    private void cancelAnimation() {
        if (animator != null) {
            Animator a = animator;
            animator = null;
            a.cancel();
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int mode = MeasureSpec.getMode(heightSpec);
        int h = mode == MeasureSpec.EXACTLY ? MeasureSpec.getSize(heightSpec)
                : Math.min(w, (int) (340 * density));
        setMeasuredDimension(w, h);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        computeBox();
        if (!hintPlayed && before != null && w > 0) post(this::playHint);
    }

    @Override protected void onDetachedFromWindow() {
        cancelAnimation();
        super.onDetachedFromWindow();
    }

    private void computeBox() {
        Bitmap ref = before != null ? before : after;
        float w = getWidth(), h = getHeight();
        if (ref == null || w <= 0 || h <= 0) { box.setEmpty(); return; }
        float padX = 20f * density, padY = 12f * density;
        float availW = Math.max(1f, w - 2 * padX), availH = Math.max(1f, h - 2 * padY);
        float bw = ref.getWidth(), bh = ref.getHeight();
        float scale = Math.min(availW / bw, availH / bh);
        if (scale >= 1f) scale = (float) Math.floor(scale); // whole-number zoom keeps every pixel square
        float dw = bw * scale, dh = bh * scale;
        box.set((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f);
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float radius = 14f * density;
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFF0B0B0D);
        canvas.drawRoundRect(0, 0, w, h, radius, radius, fill);
        if (box.isEmpty() || (before == null && after == null)) return;

        canvas.save();
        canvas.clipRect(box);
        canvas.drawRect(box, checkerPaint);
        canvas.restore();

        float dx = box.left + split * box.width();
        if (before != null && dx > box.left) {
            canvas.save();
            canvas.clipRect(box.left, box.top, dx, box.bottom);
            canvas.drawBitmap(before, null, box, image);
            canvas.restore();
        }
        if (after != null && dx < box.right) {
            canvas.save();
            canvas.clipRect(dx, box.top, box.right, box.bottom);
            canvas.drawBitmap(after, null, box, image);
            canvas.restore();
        }

        // Frame
        line.setStrokeWidth(1f * density);
        line.setColor(0x44FFFFFF);
        canvas.drawRect(box, line);

        // Labels fade out when their half of the image is too narrow to hold them.
        float pad = 8f * density;
        drawLabel(canvas, leftLabel, box.left + pad, box.top + pad, false, dx - box.left);
        drawLabel(canvas, rightLabel, box.right - pad, box.top + pad, true, box.right - dx);

        // Divider + handle
        line.setStrokeWidth(2f * density);
        line.setColor(0xF2FFFFFF);
        canvas.drawLine(dx, box.top, dx, box.bottom, line);
        float cy = box.centerY();
        float r = 17f * density;
        fill.setColor(0xFFFFFFFF);
        canvas.drawCircle(dx, cy, r, fill);
        line.setStrokeWidth(2f * density);
        line.setColor(0xFF111113);
        float a = 3f * density, b = 8f * density, t = 5f * density;
        chevron.reset();
        chevron.moveTo(dx - a, cy - t); chevron.lineTo(dx - b, cy); chevron.lineTo(dx - a, cy + t);
        chevron.moveTo(dx + a, cy - t); chevron.lineTo(dx + b, cy); chevron.lineTo(dx + a, cy + t);
        canvas.drawPath(chevron, line);
    }

    private void drawLabel(Canvas canvas, String text, float anchorX, float top, boolean alignRight, float room) {
        if (text == null || text.isEmpty()) return;
        float tw = label.measureText(text);
        float padH = 7f * density, padV = 4f * density;
        float pw = tw + 2 * padH;
        float fade = Math.max(0f, Math.min(1f, (room - pw - 14f * density) / (24f * density)));
        if (fade <= 0f) return;
        float left = alignRight ? anchorX - pw : anchorX;
        pill.set(left, top, left + pw, top + label.getTextSize() + 2 * padV);
        fill.setColor(((int) (0xB0 * fade) << 24));
        canvas.drawRoundRect(pill, 8f * density, 8f * density, fill);
        label.setColor(((int) (255 * fade) << 24) | 0x00FFFFFF);
        canvas.drawText(text, left + padH, pill.bottom - padV - label.descent() * 0.6f, label);
    }

    private void slideTo(float x) {
        if (box.width() <= 0) return;
        float f = (x - box.left) / box.width();
        f = Math.max(0f, Math.min(1f, f));
        if (f < 0.02f) f = 0f;
        else if (f > 0.98f) f = 1f;
        boolean edge = f == 0f || f == 1f;
        if (edge && !atEdge) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        atEdge = edge;
        setSplit(f);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelAnimation();
                hintPlayed = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                slideTo(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                slideTo(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
                performClick();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override public boolean performClick() { return super.performClick(); }
}
