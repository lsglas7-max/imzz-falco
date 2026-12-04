package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

/** Side-by-side illustration: native-style game scene vs a genuinely downsampled pixel render. */
final class GraphicPixelPreviewView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nearest = new Paint();
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private Bitmap nativeScene;
    private Bitmap pixelScene;
    private int cachedW = -1, cachedH = -1;

    GraphicPixelPreviewView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        nearest.setFilterBitmap(false);
        nearest.setAntiAlias(false);
        nearest.setDither(false);
    }

    private void buildScenes(int targetW, int targetH) {
        if (targetW <= 0 || targetH <= 0 || (targetW == cachedW && targetH == cachedH && nativeScene != null && pixelScene != null)) return;
        releaseBitmaps();
        cachedW = targetW; cachedH = targetH;
        int baseW = Math.max(240, targetW / 2);
        int baseH = Math.max(120, targetH);
        nativeScene = Bitmap.createBitmap(baseW, baseH, Bitmap.Config.ARGB_8888);
        Canvas scene = new Canvas(nativeScene);
        drawScene(scene, baseW, baseH);
        int lowW = Math.max(18, baseW / 11);
        int lowH = Math.max(10, baseH / 11);
        pixelScene = Bitmap.createScaledBitmap(nativeScene, lowW, lowH, false);
    }

    private void drawScene(Canvas c, int w, int h) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF6D91B6); c.drawRect(0, 0, w, h * .56f, paint);
        paint.setColor(0xFF9BB7CD); c.drawRect(0, h * .48f, w, h * .57f, paint);
        // Clouds
        paint.setColor(0xFFE3EAF0);
        c.drawRect(w * .12f, h * .14f, w * .31f, h * .21f, paint);
        c.drawRect(w * .19f, h * .10f, w * .36f, h * .18f, paint);
        c.drawRect(w * .64f, h * .22f, w * .84f, h * .29f, paint);
        // Distant hills
        paint.setColor(0xFF587B65); c.drawRect(0, h * .48f, w, h * .64f, paint);
        paint.setColor(0xFF42664F); c.drawRect(0, h * .55f, w * .38f, h * .66f, paint);
        // Water / ground
        paint.setColor(0xFF497F91); c.drawRect(w * .48f, h * .57f, w, h, paint);
        paint.setColor(0xFF47714A); c.drawRect(0, h * .66f, w * .51f, h, paint);
        // Blocky tree trunk and leaves
        paint.setColor(0xFF674A32); c.drawRect(w * .24f, h * .43f, w * .31f, h * .88f, paint);
        paint.setColor(0xFF315B37); c.drawRect(w * .13f, h * .26f, w * .42f, h * .54f, paint);
        paint.setColor(0xFF3F7642); c.drawRect(w * .18f, h * .20f, w * .38f, h * .47f, paint);
        paint.setColor(0xFF568C49); c.drawRect(w * .23f, h * .24f, w * .34f, h * .39f, paint);
        // Foreground ground texture blocks
        paint.setColor(0xFF6E9654); c.drawRect(0, h * .66f, w * .52f, h * .72f, paint);
        paint.setColor(0xFF5B8045); c.drawRect(0, h * .80f, w * .52f, h * .86f, paint);
        paint.setColor(0xFF365F3C); c.drawRect(w * .34f, h * .72f, w * .50f, h * .78f, paint);
        // Water highlights
        paint.setColor(0xFF7DA9B1); c.drawRect(w * .58f, h * .67f, w * .87f, h * .70f, paint);
        paint.setColor(0xFF6C9CA8); c.drawRect(w * .68f, h * .82f, w * .96f, h * .85f, paint);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        buildScenes((int) w, (int) h);
        paint.setColor(0xFF111115); canvas.drawRoundRect(0, 0, w, h, 18, 18, paint);
        float half = w * .5f;
        if (nativeScene != null) {
            src.set(0, 0, nativeScene.getWidth(), nativeScene.getHeight());
            dst.set(0, 0, half, h);
            canvas.drawBitmap(nativeScene, src, dst, nearest);
        }
        if (pixelScene != null) {
            src.set(0, 0, pixelScene.getWidth(), pixelScene.getHeight());
            dst.set(half, 0, w, h);
            canvas.drawBitmap(pixelScene, src, dst, nearest);
        }
        paint.setColor(0xE6FFFFFF); paint.setStrokeWidth(2f); canvas.drawLine(half, 0, half, h, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1f); paint.setColor(0x66FFFFFF);
        canvas.drawRoundRect(.5f, .5f, w - .5f, h - .5f, 18, 18, paint); paint.setStyle(Paint.Style.FILL);
    }

    private void releaseBitmaps() {
        if (nativeScene != null && !nativeScene.isRecycled()) nativeScene.recycle();
        if (pixelScene != null && !pixelScene.isRecycled()) pixelScene.recycle();
        nativeScene = null; pixelScene = null;
    }

    @Override protected void onDetachedFromWindow() { releaseBitmaps(); super.onDetachedFromWindow(); }
}
