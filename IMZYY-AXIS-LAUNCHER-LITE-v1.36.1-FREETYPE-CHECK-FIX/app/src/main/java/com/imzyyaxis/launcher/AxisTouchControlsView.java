package com.imzyyaxis.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import com.imzyyaxis.runtime.AxisTouchController;

/** Native multi-touch overlay for Minecraft-style movement, camera and action inputs. */
final class AxisTouchControlsView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AxisTouchController controller;
    private final float density;

    AxisTouchControlsView(Context context) {
        this(context, (type, code, x, y, value, pointerId) ->
                AxisNativeEngine.dispatchGameInput(type, code, x, y, value, pointerId).optBoolean("ok", false));
    }

    AxisTouchControlsView(Context context, AxisTouchController.InputSink inputSink) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        controller = new AxisTouchController(inputSink);
        setClickable(true);
        setFocusable(true);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("AXIS touch input test overlay. Left joystick emits movement keys, right side emits relative mouse motion, and action circles emit key and mouse button events through the AXIS IPC bridge.");
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width > 0 && height > 0) controller.resize(width, height);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        drawJoystick(canvas);
        AxisTouchController.Button[] buttons = AxisTouchController.buttons();
        for (AxisTouchController.Button button : buttons) drawButton(canvas, button);
        paint.setColor(0x88FFFFFF);
        paint.setTextSize(10f * density);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        canvas.drawText("MOVE", AxisTouchController.joystickCenterX(getWidth()) - 18f * density,
                AxisTouchController.joystickCenterY(getHeight()) + AxisTouchController.joystickRadius(getWidth(), getHeight()) + 20f * density, paint);
        canvas.drawText("DRAG TO LOOK", getWidth() * 0.42f, getHeight() * 0.94f, paint);
    }

    private void drawJoystick(Canvas canvas) {
        float centerX = AxisTouchController.joystickCenterX(getWidth());
        float centerY = AxisTouchController.joystickCenterY(getHeight());
        float radius = AxisTouchController.joystickRadius(getWidth(), getHeight());
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x33202A38);
        canvas.drawCircle(centerX, centerY, radius * 1.18f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * density);
        paint.setColor(0x99FFFFFF);
        canvas.drawCircle(centerX, centerY, radius, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66FFFFFF);
        canvas.drawCircle(centerX, centerY, radius * 0.30f, paint);
        paint.setColor(0x99FFFFFF);
        paint.setTextSize(13f * density);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        canvas.drawText("+", centerX - 4f * density, centerY + 5f * density, paint);
    }

    private void drawButton(Canvas canvas, AxisTouchController.Button button) {
        float centerX = getWidth() * button.x;
        float centerY = getHeight() * button.y;
        float radius = AxisTouchController.buttonRadius(getWidth(), getHeight());
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x77303A4A);
        canvas.drawCircle(centerX, centerY, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f * density);
        paint.setColor(0xBBFFFFFF);
        canvas.drawCircle(centerX, centerY, radius, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextSize(10f * density);
        canvas.drawText(button.label, centerX, centerY + 3.5f * density, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        final int action = event.getActionMasked();
        final int actionIndex = event.getActionIndex();
        if (action == MotionEvent.ACTION_CANCEL) {
            controller.onPointer(AxisTouchController.ACTION_CANCEL, -1, 0, 0);
            invalidate();
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            controller.onPointer(action == MotionEvent.ACTION_DOWN
                    ? AxisTouchController.ACTION_DOWN : AxisTouchController.ACTION_POINTER_DOWN,
                    event.getPointerId(actionIndex), event.getX(actionIndex), event.getY(actionIndex));
            invalidate();
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            for (int index = 0; index < event.getPointerCount(); index++) {
                controller.onPointer(AxisTouchController.ACTION_MOVE,
                        event.getPointerId(index), event.getX(index), event.getY(index));
            }
            invalidate();
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            controller.onPointer(action == MotionEvent.ACTION_UP
                    ? AxisTouchController.ACTION_UP : AxisTouchController.ACTION_POINTER_UP,
                    event.getPointerId(actionIndex), event.getX(actionIndex), event.getY(actionIndex));
            invalidate();
            return true;
        }
        return true;
    }

    void releaseAllInputs() {
        controller.releaseAll();
        invalidate();
    }
}
