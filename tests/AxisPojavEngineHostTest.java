package com.imzyyaxis.launcher;

import android.app.Activity;
import android.view.Surface;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Host-side lifecycle tests for the engine-only Pojav/Amethyst Surface adapter. */
public final class AxisPojavEngineHostTest {
    private static final class FakePlatform implements AxisPojavEngineHost.Platform {
        final List<String> calls = new ArrayList<>();
        boolean acceptSurface = true;
        boolean failWindowSetup;
        boolean failActivityBind;
        @Override public boolean setNativeSurface(Surface surface) { calls.add("native+" + surface.isValid()); return acceptSurface; }
        @Override public void clearNativeSurface() { calls.add("native-"); }
        @Override public void setLinkerSearchPath(String path) { calls.add("linker:" + path); }
        @Override public void bindActivity(Activity activity) { calls.add("activity+"); if (failActivityBind) throw new IllegalStateException("simulated partial Activity bind failure"); }
        @Override public void ensureBridgeLoaded() { calls.add("bridge!"); }
        @Override public void setupBridgeWindow(Surface surface) { calls.add("window+"); if (failWindowSetup) throw new IllegalStateException("simulated partial native window failure"); }
        @Override public void releaseBridgeWindow() { calls.add("window-"); }
        @Override public void sendWindowSize(int width, int height) { calls.add("size:" + width + "x" + height); }
        @Override public void sendCursorPosition(float x, float y) { calls.add("cursor:" + x + "," + y); }
        @Override public void releaseModifiers() { calls.add("modifiers-"); }
        @Override public void unbindActivity(Activity activity) { calls.add("activity-"); }
    }

    public static void main(String[] args) throws Exception {
        initializationOrdersNativeSurfaceAndPojavBridge();
        resizeUpdatesTheGameWindowOnlyWhenBound();
        surfaceCanBeReboundAfterAndroidRecreation();
        failedNativeSurfaceDoesNotMarkTheEngineReady();
        invalidSurfaceIsRejectedBeforeNativeMutation();
        partialWindowSetupFailureRollsBackNativeResources();
        partialActivityBindFailureRollsBackNativeResources();
        closeIsIdempotentAndReleasesEveryOwnedResource();
        System.out.println("AxisPojavEngineHostTest: PASS (8 cases)");
    }

    private static void initializationOrdersNativeSurfaceAndPojavBridge() throws Exception {
        FakePlatform platform = new FakePlatform();
        AxisPojavEngineHost host = new AxisPojavEngineHost(platform);
        check(host.initialize(new Activity(), new Surface(), "/app/lib:/jre/lib", 1280, 720), "init");
        eq(platform.calls.subList(0, 5), Arrays.asList("native+true", "linker:/app/lib:/jre/lib", "activity+", "bridge!", "window+"), "Pojav init order");
        check(host.isBridgeReady() && host.isSurfaceBound(), "bridge should be ready");
        check(platform.calls.contains("size:1280x720"), "initial size missing");
        check(platform.calls.contains("cursor:640.0,360.0"), "initial cursor missing");
        host.close();
    }

    private static void resizeUpdatesTheGameWindowOnlyWhenBound() throws Exception {
        FakePlatform platform = new FakePlatform();
        AxisPojavEngineHost host = new AxisPojavEngineHost(platform);
        host.onSurfaceSizeChanged(900, 500);
        check(platform.calls.isEmpty(), "resize before attach must not call JNI");
        host.initialize(new Activity(), new Surface(), "/native", 900, 500);
        host.onSurfaceSizeChanged(1600, 900);
        check(platform.calls.contains("size:1600x900"), "updated size missing");
        host.close();
    }

    private static void surfaceCanBeReboundAfterAndroidRecreation() throws Exception {
        FakePlatform platform = new FakePlatform();
        AxisPojavEngineHost host = new AxisPojavEngineHost(platform);
        host.initialize(new Activity(), new Surface(), "/native", 800, 600);
        host.onSurfaceDestroyed();
        check(host.isBridgeReady() && !host.isSurfaceBound(), "destroy should preserve runtime bridge but unbind surface");
        check(host.rebindSurface(new Surface(), 1920, 1080), "rebind should work");
        check(host.isSurfaceBound(), "replacement surface should be bound");
        check(platform.calls.contains("size:1920x1080"), "replacement surface dimensions missing");
        host.close();
    }

    private static void failedNativeSurfaceDoesNotMarkTheEngineReady() throws Exception {
        FakePlatform platform = new FakePlatform();
        platform.acceptSurface = false;
        AxisPojavEngineHost host = new AxisPojavEngineHost(platform);
        boolean failed = false;
        try { host.initialize(new Activity(), new Surface(), "/native", 640, 480); }
        catch (IllegalStateException expected) { failed = true; }
        check(failed && !host.isBridgeReady(), "failed native Surface must fail closed");
        check(!platform.calls.contains("window+"), "GLFW bridge must not bind after native Surface fails");
        host.close();
    }

    private static void invalidSurfaceIsRejectedBeforeNativeMutation() throws Exception {
        FakePlatform platform = new FakePlatform();
        AxisPojavEngineHost host = new AxisPojavEngineHost(platform);
        boolean failed = false;
        try { host.initialize(new Activity(), new Surface(false), "/native", 640, 480); }
        catch (IllegalStateException expected) { failed = true; }
        check(failed && platform.calls.isEmpty(), "invalid Android Surface must be rejected before JNI");
    }

    private static void partialWindowSetupFailureRollsBackNativeResources() throws Exception {
        FakePlatform platform = new FakePlatform();
        platform.failWindowSetup = true;
        AxisPojavEngineHost host = new AxisPojavEngineHost(platform);
        boolean failed = false;
        try { host.initialize(new Activity(), new Surface(), "/native", 640, 480); }
        catch (IllegalStateException expected) { failed = true; }
        check(failed && !host.isBridgeReady() && !host.isSurfaceBound(), "partial setup failure must not leave ready state");
        check(count(platform.calls, "window-") == 1, "partial bridge window must be released");
        check(count(platform.calls, "native-") == 1, "native Surface must be cleared after partial setup failure");
        check(count(platform.calls, "activity-") == 1, "Activity must be unbound after partial setup failure");
        host.close();
    }

    private static void partialActivityBindFailureRollsBackNativeResources() throws Exception {
        FakePlatform platform = new FakePlatform();
        platform.failActivityBind = true;
        AxisPojavEngineHost host = new AxisPojavEngineHost(platform);
        boolean failed = false;
        try { host.initialize(new Activity(), new Surface(), "/native", 640, 480); }
        catch (IllegalStateException expected) { failed = true; }
        check(failed && !host.isBridgeReady(), "partial Activity bind failure must not leave bridge ready");
        check(count(platform.calls, "activity-") == 1, "partially bound Activity must be unbound");
        check(count(platform.calls, "native-") == 1, "native Surface must be cleared after Activity bind failure");
        check(!platform.calls.contains("bridge!") && !platform.calls.contains("window+"), "bridge must not load after Activity bind failure");
        host.close();
    }

    private static void closeIsIdempotentAndReleasesEveryOwnedResource() throws Exception {
        FakePlatform platform = new FakePlatform();
        AxisPojavEngineHost host = new AxisPojavEngineHost(platform);
        host.initialize(new Activity(), new Surface(), "/native", 640, 480);
        host.close();
        host.close();
        eq(count(platform.calls, "window-"), 1, "bridge window release count");
        eq(count(platform.calls, "native-"), 1, "native surface clear count");
        eq(count(platform.calls, "modifiers-"), 1, "modifier release count");
        eq(count(platform.calls, "activity-"), 1, "activity unbind count");
        check(!host.isBridgeReady() && !host.isSurfaceBound(), "close should reset all state");
    }

    private static int count(List<String> values, String target) {
        int result = 0;
        for (String value : values) if (target.equals(value)) result++;
        return result;
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static void eq(Object actual, Object expected, String message) {
        if (!expected.equals(actual)) throw new AssertionError(message + ": " + actual + " != " + expected);
    }
}
