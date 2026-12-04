package com.imzyyknox.gameturbo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/** Compact, draggable live HUD. It never substitutes made-up values for unavailable metrics. */
final class PerformanceMonitorView extends View {
    private static final int WHITE = 0xFFF5F5F7;
    private static final int MUTED = 0xFF9A9AA2;
    private static final int PURPLE = 0xFFB99AFF;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final Bitmap galaxy;
    private final int[] historyCpu = new int[18];
    private final int[] historyGpu = new int[18];
    private int historyIndex;
    private int cpu = -1, gpu = -1, fps = -1, displayHz = -1, battery = -1, thermal = -1;
    private String cpuSource = "KNOX", gpuStatus = "SHIZUKU", fpsStatus = "PILIH GAME", gpuName = "";
    private boolean gpuClockBased;
    private float batteryTemp = Float.NaN, socTemp = Float.NaN;
    private final boolean[] visible = {true, true, true, true, true, true, true, true};

    PerformanceMonitorView(Context context) {
        super(context);
        Bitmap decoded = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            options.inSampleSize = 12;
            decoded = BitmapFactory.decodeResource(getResources(), R.drawable.knox_galaxy, options);
        } catch (Throwable ignored) { }
        galaxy = decoded;
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        setContentDescription("IMZYY KNOX live performance monitor. Drag to move.");
    }

    void setMetrics(SystemMonitorEngine.Sample sample) {
        if (sample == null) return;
        cpu = sample.cpuPercent;
        gpu = sample.gpuPercent;
        fps = sample.gameFps;
        displayHz = sample.displayHz;
        battery = sample.batteryPercent;
        batteryTemp = sample.batteryTempC;
        socTemp = sample.socTempC;
        thermal = sample.thermalStatus;
        cpuSource = sample.cpuSource;
        gpuStatus = sample.gpuStatus;
        gpuName = sample.gpuName == null ? "" : sample.gpuName;
        gpuClockBased = sample.gpuClockBased;
        fpsStatus = sample.gameFpsStatus;
        historyCpu[historyIndex] = cpu;
        historyGpu[historyIndex] = gpu;
        historyIndex = (historyIndex + 1) % historyCpu.length;
        invalidate();
    }

    void setVisibleMetrics(boolean[] flags) {
        if (flags == null) return;
        for (int i = 0; i < visible.length && i < flags.length; i++) visible[i] = flags[i];
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        rect.set(0, 0, w, h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE909090D);
        paint.setShadowLayer(8f * d, 0, 2f * d, 0x77000000);
        canvas.drawRoundRect(rect, 13f * d, 13f * d, paint);
        paint.clearShadowLayer();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f * d);
        paint.setColor(0x77B99AFF);
        canvas.drawRoundRect(rect, 13f * d, 13f * d, paint);
        paint.setStyle(Paint.Style.FILL);

        if (galaxy != null && !galaxy.isRecycled()) {
            float iconSize = 25f * d;
            canvas.save();
            canvas.rotate((SystemClock.uptimeMillis() % 60000L) * 0.006f, 18f * d, 18f * d);
            rect.set(5f * d, 5f * d, 5f * d + iconSize, 5f * d + iconSize);
            paint.setAlpha(240);
            canvas.drawBitmap(galaxy, null, rect, paint);
            paint.setAlpha(255);
            canvas.restore();
        }
        text(canvas, "KNOX LIVE", 10f * d, 38f * d, 8f * d, PURPLE, true);
        text(canvas, "SYSTEM MONITOR", 10f * d, 38f * d, 19f * d, MUTED, false);
        paint.setColor(0x448B8B96);
        canvas.drawRect(9f * d, 28f * d, w - 9f * d, 29f * d, paint);

        String[] labels = {"GAME FPS", "DISPLAY", "SYSTEM CPU", gpuClockBased ? "GPU CLOCK" : "GPU LOAD", "BATTERY", "SOC TEMP", "BAT TEMP", "THERMAL"};
        String[] values = {
                fps >= 0 ? fps + " FPS" : fpsStatus,
                displayHz >= 0 ? displayHz + " Hz" : "--",
                cpu >= 0 ? cpu + "%" : "--",
                gpu >= 0 ? gpu + "%" : !gpuName.isEmpty() ? gpuName : gpuStatus,
                battery >= 0 ? battery + "%" : "--",
                !Float.isNaN(socTemp) ? String.format(java.util.Locale.US, "%.1f°C", socTemp) : "SENSOR",
                !Float.isNaN(batteryTemp) ? String.format(java.util.Locale.US, "%.1f°C", batteryTemp) : "SENSOR",
                thermalLabel(thermal)
        };
        int shown = 0;
        for (int i = 0; i < visible.length; i++) if (visible[i]) shown++;
        if (shown == 0) {
            text(canvas, "Pilih metrik di KNOX > HOME > MONITOR SETUP", 10f * d, 53f * d, 8f * d, MUTED, false);
            return;
        }
        int columns = shown <= 4 ? shown : 4;
        float cellW = (w - 16f * d) / Math.max(1, columns);
        float rowY = 34f * d;
        for (int i = 0; i < visible.length; i++) {
            if (!visible[i]) continue;
            // Four columns maximum; selected metrics reflow into a compact second row.
            int indexVisible = visibleIndex(i);
            int row = indexVisible / columns;
            int col = indexVisible % columns;
            float left = 8f * d + col * cellW;
            float top = rowY + row * 39f * d;
            String label = labels[i];
            if (i == 2 && "KNOX".equals(cpuSource)) label = "KNOX CPU";
            text(canvas, label, left + 2f * d, top + 9f * d, 6.4f * d, MUTED, true);
            fitText(canvas, values[i], left + 2f * d, top + 23f * d, 10f * d, cellW - 4f * d, metricColor(i));
            if (i == 2 || i == 3) drawMiniBars(canvas, left + 2f * d, top + 27f * d, cellW - 12f * d, 7f * d, i == 2 ? historyCpu : historyGpu, d);
        }
        if (isAttachedToWindow()) postInvalidateDelayed(420L);
    }

    /** Teks nilai mengecil sampai muat di selnya, supaya tidak menimpa kolom di sebelahnya. */
    private void fitText(Canvas canvas, String value, float x, float baseline, float maxSize, float maxWidth, int color) {
        float size = maxSize;
        paint.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        paint.setTextSize(size);
        while (size > 5.5f * getResources().getDisplayMetrics().density && paint.measureText(value) > maxWidth) {
            size -= 0.5f * getResources().getDisplayMetrics().density;
            paint.setTextSize(size);
        }
        text(canvas, value, x, baseline, size, color, true);
    }

    private int visibleIndex(int current) {
        int index = 0;
        for (int i = 0; i < current; i++) if (visible[i]) index++;
        return index;
    }

    private void drawMiniBars(Canvas canvas, float x, float y, float width, float height, int[] values, float d) {
        float gap = 1.2f * d;
        float barWidth = Math.max(1f * d, (width - gap * (values.length - 1)) / values.length);
        for (int i = 0; i < values.length; i++) {
            int v = values[(historyIndex + i) % values.length];
            float ratio = v < 0 ? 0.06f : Math.max(0.05f, v / 100f);
            float bh = Math.max(1f * d, height * ratio);
            rect.set(x + i * (barWidth + gap), y + height - bh, x + i * (barWidth + gap) + barWidth, y + height);
            paint.setColor(v < 0 ? 0x44666670 : 0xFFB99AFF);
            canvas.drawRoundRect(rect, 1f * d, 1f * d, paint);
        }
    }

    private void text(Canvas canvas, String value, float x, float baseline, float size, int color, boolean bold) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.create(bold ? "sans-serif-black" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        paint.setTextSize(size);
        paint.setColor(color);
        canvas.drawText(value, x, baseline, paint);
    }

    private int metricColor(int index) {
        if (index == 2 && cpu >= 85) return 0xFFFF8585;
        if (index == 3 && gpu >= 90) return 0xFFFF8585;
        if (index == 5 && !Float.isNaN(socTemp) && socTemp >= 75f) return 0xFFFF8585;
        if (index == 6 && !Float.isNaN(batteryTemp) && batteryTemp >= 42f) return 0xFFFF8585;
        if (index == 7 && thermal >= 3) return 0xFFFF8585;
        return WHITE;
    }

    private static String thermalLabel(int value) {
        switch (value) {
            case 0: return "COOL";
            case 1: return "LIGHT";
            case 2: return "MODERATE";
            case 3: return "SEVERE";
            case 4: return "CRITICAL";
            case 5: return "EMERGENCY";
            case 6: return "SHUTDOWN";
            default: return "SENSOR";
        }
    }
}
