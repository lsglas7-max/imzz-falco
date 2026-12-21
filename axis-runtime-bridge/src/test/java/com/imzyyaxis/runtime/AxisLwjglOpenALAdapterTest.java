package com.imzyyaxis.runtime;

/** Verifies that the adapter fails closed when Android-patched LWJGL modules are absent. */
public final class AxisLwjglOpenALAdapterTest {
    private AxisLwjglOpenALAdapterTest() { }

    public static void main(String[] args) {
        AxisLwjglOpenALAdapter adapter = new AxisLwjglOpenALAdapter();
        try {
            String result = adapter.open();
            if (result == null || !result.contains("\"ok\":false") || !result.contains("\"open\":false")) {
                throw new AssertionError("Missing LWJGL OpenAL modules must return a closed/failed status.");
            }
            if (!result.contains("\"backend\":\"LWJGL-OpenAL-Soft\"")) {
                throw new AssertionError("LWJGL OpenAL adapter identity is missing from diagnostic status.");
            }
            if (!result.contains("\"error\":\"")) {
                throw new AssertionError("Adapter failure status must include an actionable error field.");
            }
        } finally {
            adapter.close();
        }
        System.out.println("AXIS LWJGL OpenAL adapter fail-closed test passed");
    }
}
