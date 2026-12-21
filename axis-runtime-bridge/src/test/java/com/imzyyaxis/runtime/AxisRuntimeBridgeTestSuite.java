package com.imzyyaxis.runtime;

/** Runs the deterministic JVM-side tests included in the child runtime bridge. */
public final class AxisRuntimeBridgeTestSuite {
    private AxisRuntimeBridgeTestSuite() { }

    public static void main(String[] args) throws Exception {
        AxisLwjglEventConsumerTest.main(new String[0]);
        AxisAndroidGameLoopTest.main(new String[0]);
        AxisLwjglOpenALAdapterTest.main(new String[0]);
        AxisTouchControllerTest.main(new String[0]);
        System.out.println("AXIS Runtime Bridge test suite passed");
    }
}
