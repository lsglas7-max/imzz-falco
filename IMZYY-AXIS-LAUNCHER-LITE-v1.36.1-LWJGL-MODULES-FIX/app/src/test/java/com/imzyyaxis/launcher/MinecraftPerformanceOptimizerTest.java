package com.imzyyaxis.launcher;

import java.util.Map;
import java.util.Set;

/** Small host-runnable tests for AXIS automatic Minecraft graphics profiles. */
public final class MinecraftPerformanceOptimizerTest {
    private static final long GB = 1024L * 1024L * 1024L;

    public static void main(String[] args) {
        expect(MinecraftPerformanceOptimizer.Tier.LOW,
                MinecraftPerformanceOptimizer.select(3L * GB, 8, 0, 60));
        expect(MinecraftPerformanceOptimizer.Tier.BALANCED,
                MinecraftPerformanceOptimizer.select(6L * GB, 6, 0, 90));
        MinecraftPerformanceOptimizer.Profile high = MinecraftPerformanceOptimizer.select(8L * GB, 8, 0, 165);
        expect(MinecraftPerformanceOptimizer.Tier.HIGH, high);
        if (high.fpsCap != 165) throw new AssertionError("High-refresh display cap was not selected.");
        expect(MinecraftPerformanceOptimizer.Tier.THERMAL_SAFE,
                MinecraftPerformanceOptimizer.select(8L * GB, 8, MinecraftPerformanceOptimizer.THERMAL_SEVERE, 165));

        Map<String, String> lowOptions = MinecraftPerformanceOptimizer
                .select(3L * GB, 8, 0, 60).options();
        if (!"fast".equals(lowOptions.get("graphics"))) throw new AssertionError("Fast graphics profile missing.");
        if (!"6".equals(lowOptions.get("renderDistance"))) throw new AssertionError("Low render distance missing.");
        if (!"4".equals(lowOptions.get("simulationDistance"))) throw new AssertionError("Low simulation distance missing.");
        if (!"45".equals(lowOptions.get("maxFps"))) throw new AssertionError("Low FPS cap missing.");
        if (!"false".equals(lowOptions.get("ao"))) throw new AssertionError("Ambient occlusion was not disabled.");

        Set<String> managed = MinecraftPerformanceOptimizer.managedOptionKeys();
        if (!managed.containsAll(lowOptions.keySet()) || managed.size() != lowOptions.size()) {
            throw new AssertionError("Restore key set does not match the profile-managed options.");
        }
        System.out.println("MinecraftPerformanceOptimizerTest: PASS");
    }

    private static void expect(MinecraftPerformanceOptimizer.Tier expected,
            MinecraftPerformanceOptimizer.Profile actual) {
        if (actual.tier != expected) throw new AssertionError("Expected " + expected + " but got " + actual.tier);
    }
}
