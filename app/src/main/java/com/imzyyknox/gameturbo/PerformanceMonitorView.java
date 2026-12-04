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

/** Compact, draggable live HUD with a separated header and evenly spaced metric tiles. */
final class PerformanceMonitorView extends View {
    private static final int WHITE = 0xFFF5F5F7;
    private static final int MUTED = 0xFF9B9BA5;
    private static final int PURPLE = 0xFFB99AFF;
    private static final int CYAN = 0xFF79DDF4;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final Bitmap galaxy;
    private final int[] historyCpu = new int[18];
    private final int[] historyGpu = new int[18];
    private int historyIndex;
    private int cpu = -1, gpu = -1, fps = -1, displayHz = -1, battery = -1, thermal = -1;
    private String cpuSource = "KNOX", gpuStatus = "DRIVER", fpsStatus = "PILIH GAME", gpuName = "";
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
        cpuSource = sample.cpuSource == null ? "KNOX" : sample.cpuSource;
        gpuStatus = sample.gpuStatus == null ? "DRIVER" : sample.gpuStatus;
        gpuName = sample.gpuName == null ? "" : sample.gpuName;
        gpuClockBased = sample.gpuClockBased;
        fpsStatus = sample.gameFpsStatus == null ? "RENDERER" : sample.gameFpsStatus;
        historyCpu[historyIndex] = cpu;
        historyGpu[historyIndex] = gpu;
        historyIndex = (historyIndex + 1) % historyCpu.length;
        invalidate();
    }

    void setVisibleMetrics(boolean[] flags) {
        if (flags == null) return;
        for (int i = 0; i < visible.length && i < flags.length; i++) visible[i] = flags[i];
        requestLayout();
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth(), h = getHeight();
        if (w <= 0f || h <= 0f) return;

        // Main glass card and a quiet border: no decorative text is allowed to collide with metrics.
        rect.set(0f, 0f, w, h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xEA09090E);
        paint.setShadowLayer(8f * d, 0f, 2f * d, 0x77000000);
        canvas.drawRoundRect(rect, 14f * d, 14f * d, paint);
        paint.clearShadowLayer();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f * d);
        paint.setColor(0x668F83B8);
        canvas.drawRoundRect(rect, 14f * d, 14f * d, paint);
        paint.setStyle(Paint.Style.FILL);

        // Header: icon, title, subtitle, live indicator. Each has its own baseline.
        if (galaxy != null && !galaxy.isRecycled()) {
            float iconSize = 23f * d;
            canvas.save();
            canvas.rotate((SystemClock.uptimeMillis() % 60000L) * 0.006f, 22f * d, 19f * d);
            rect.set(10f * d, 7f * d, 10f * d + iconSize, 7f * d + iconSize);
            paint.setAlpha(245);
            canvas.drawBitmap(galaxy, null, rect, paint);
            paint.setAlpha(255);
            canvas.restore();
        }
        text(canvas, "SYSTEM MONITOR", 40f * d, 19f * d, 11.5f * d, WHITE, true);
        text(canvas, "IMZYY KNOX  •  LIVE PERFORMANCE", 40f * d, 30f * d, 6.5f * d, MUTED, true);
        paint.setColor(0xFF72D6A1);
        canvas.drawCircle(w - 13f * d, 17f * d, 3.2f * d, paint);
        text(canvas, "LIVE", w - 38f * d, 20f * d, 6f * d, 0xFF9EE7BB, true);
        paint.setColor(0x447C7C88);
        canvas.drawRect(10f * d, 37f * d, w - 10f * d, 38f * d, paint);

        String gpuMetricLabel = gpuClockBased ? "GPU CLOCK" : gpu >= 0 ? "GPU LOAD" : !gpuName.isEmpty() ? "GPU MODEL" : "GPU LOAD";
        String[] labels = {"GAME FPS", "DISPLAY", "KNOX".equals(cpuSource) ? "KNOX CPU" : "SYSTEM CPU",
                gpuMetricLabel, "BATTERY", "SOC TEMP", "BAT TEMP", "THERMAL"};
        String[] values = {
                fps >= 0 ? fps + " FPS" : compactStatus(fpsStatus),
                displayHz >= 0 ? displayHz + " Hz" : "--",
                cpu >= 0 ? cpu + "%" : "--",
                gpu >= 0 ? gpu + (gpuClockBased ? "% CLK" : "%") : compactGpuStatus(gpuStatus, gpuName),
                battery >= 0 ? battery + "%" : "--",
                !Float.isNaN(socTemp) ? String.format(java.util.Locale.US, "%.1f°C", socTemp) : "--",
                !Float.isNaN(batteryTemp) ? String.format(java.util.Locale.US, "%.1f°C", batteryTemp) : "--",
                thermalLabel(thermal)
        };

        int shown = 0;
        for (boolean item : visible) if (item) shown++;
        if (shown == 0) {
            text(canvas, "Pilih metrik di KNOX  ›  HOME  ›  MONITOR SETUP", 12f * d,
                    75f * d, 8f * d, MUTED, false);
            if (isAttachedToWindow()) postInvalidateDelayed(700L);
            return;
        }

        int columns = shown <= 3 ? shown : 4;
        int rows = (shown + columns - 1) / columns;
        float gridTop = 42f * d;
        float gridBottom = h - 7f * d;
        float availableH = Math.max(30f * d, gridBottom - gridTop);
        float preferredCellH = 43f * d;
        float cellH = rows == 1 ? Math.min(preferredCellH, availableH)
                : Math.max(37f * d, availableH / rows);
        float contentH = cellH * rows;
        float topStart = gridTop + Math.max(0f, (availableH - contentH) / 2f);
        float cellW = (w - 20f * d) / Math.max(1, columns);
        int visibleIndex = 0;
        for (int i = 0; i < visible.length; i++) {
            if (!visible[i]) continue;
            int row = visibleIndex / columns;
            int col = visibleIndex % columns;
            visibleIndex++;
            float left = 10f * d + col * cellW;
            float top = topStart + row * cellH;
            float right = left + cellW - 3f * d;
            float bottom = Math.min(gridBottom, top + cellH - 2f * d);

            rect.set(left, top, right, bottom);
            paint.setColor(0x17FFFFFF);
            canvas.drawRoundRect(rect, 6f * d, 6f * d, paint);

            text(canvas, labels[i], left + 5f * d, top + 10f * d, 6.2f * d, MUTED, true);
            fitText(canvas, values[i], left + 5f * d, top + 25f * d,
                    10.5f * d, cellW - 12f * d, metricColor(i));
            if (i == 2 || i == 3) {
                drawMiniBars(canvas, left + 5f * d, top + 29f * d,
                        cellW - 13f * d, 6f * d, i == 2 ? historyCpu : historyGpu, d,
                        i == 2 ? PURPLE : CYAN);
            }
        }
        if (isAttachedToWindow()) postInvalidateDelayed(500L);
    }

    private String compactStatus(String value) {
        if (value == null || value.isEmpty()) return "--";
        if (value.contains("PILIH")) return "PILIH GAME";
        if (value.contains("BUKA")) return "BUKA GAME";
        if (value.contains("SHIZUKU")) return "IZIN SHIZUKU";
        if (value.contains("RAM")) return "RAM GUARD";
        if (value.contains("RENDERER")) return "NO DATA";
        return value;
    }

    private String compactGpuStatus(String status, String name) {
        if (name != null && !name.isEmpty()) return name;
        if (status == null || status.isEmpty()) return "NO DATA";
        if ("SHIZUKU".equals(status)) return "NO ACCESS";
        if ("TERKUNCI".equals(status)) return "LOCKED";
        if ("DRIVER".equals(status)) return "NO DRIVER";
        return status;
    }

    private void fitText(Canvas canvas, String value, float x, float baseline, float maxSize, float maxWidth, int color) {
        float size = maxSize;
        paint.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        paint.setTextSize(size);
        while (size > 5.4f * getResources().getDisplayMetrics().density && paint.measureText(value) > maxWidth) {
            size -= 0.4f * getResources().getDisplayMetrics().density;
            paint.setTextSize(size);
        }
        text(canvas, value, x, baseline, size, color, true);
    }

    private void drawMiniBars(Canvas canvas, float x, float y, float width, float height,
                              int[] values, float d, int color) {
        float gap = 1.2f * d;
        float barWidth = Math.max(1f * d, (width - gap * (values.length - 1)) / values.length);
        for (int i = 0; i < values.length; i++) {
            int value = values[(historyIndex + i) % values.length];
            float ratio = value < 0 ? 0.06f : Math.max(0.05f, value / 100f);
            float barHeight = Math.max(1f * d, height * ratio);
            rect.set(x + i * (barWidth + gap), y + height - barHeight,
                    x + i * (barWidth + gap) + barWidth, y + height);
            paint.setColor(value < 0 ? 0x44666670 : color);
            canvas.drawRoundRect(rect, 1f * d, 1f * d, paint);
        }
    }

    private void text(Canvas canvas, String value, float x, float baseline, float size, int color, boolean bold) {
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.create(bold ? "sans-serif-black" : "sans-serif",
                bold ? Typeface.BOLD : Typeface.NORMAL));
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
            default: return "--";
        }
    }
}
