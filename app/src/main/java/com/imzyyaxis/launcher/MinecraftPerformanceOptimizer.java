package com.imzyyaxis.launcher;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Selects a conservative Minecraft options.txt profile from device resources.
 * This is a pre-launch settings optimizer, not a live FPS controller: Minecraft
 * reads these options when its client starts and applies them when a world opens.
 */
final class MinecraftPerformanceOptimizer {
    static final int THERMAL_NONE = 0;
    static final int THERMAL_LIGHT = 1;
    static final int THERMAL_MODERATE = 2;
    static final int THERMAL_SEVERE = 3;
    static final int THERMAL_CRITICAL = 4;

    enum Tier { LOW, BALANCED, HIGH, THERMAL_SAFE }

    static final class Profile {
        final Tier tier;
        final int fpsCap;
        final int renderDistance;
        final int simulationDistance;
        final float entityDistanceScaling;
        final int mipmapLevels;

        Profile(Tier tier, int fpsCap, int renderDistance, int simulationDistance,
                float entityDistanceScaling, int mipmapLevels) {
            this.tier = tier;
            this.fpsCap = fpsCap;
            this.renderDistance = renderDistance;
            this.simulationDistance = simulationDistance;
            this.entityDistanceScaling = entityDistanceScaling;
            this.mipmapLevels = mipmapLevels;
        }

        Map<String, String> options() {
            Map<String, String> values = new LinkedHashMap<>();
            values.put("renderDistance", Integer.toString(renderDistance));
            values.put("simulationDistance", Integer.toString(simulationDistance));
            values.put("graphics", "fast");
            values.put("particles", "1");
            values.put("maxFps", Integer.toString(fpsCap));
            values.put("entityDistanceScaling", Float.toString(entityDistanceScaling));
            values.put("mipmapLevels", Integer.toString(mipmapLevels));
            values.put("biomeBlendRadius", "0");
            values.put("enableVsync", "true");
            values.put("ao", "false");
            values.put("entityShadows", "false");
            return Collections.unmodifiableMap(values);
        }

        String label() {
            switch (tier) {
                case THERMAL_SAFE: return "Thermal Safe";
                case LOW: return "Low Device";
                case HIGH: return "High Performance";
                default: return "Balanced";
            }
        }
    }

    private MinecraftPerformanceOptimizer() { }

    static java.util.Set<String> managedOptionKeys() {
        return new java.util.LinkedHashSet<>(new Profile(Tier.BALANCED, 60, 8, 5, 0.65f, 1).options().keySet());
    }

    static Profile select(long totalRamBytes, int cpuCores, int thermalStatus, float displayRefreshHz) {
        long ram = Math.max(0L, totalRamBytes);
        int cores = Math.max(1, cpuCores);
        int refresh = displayRefreshHz >= 165.0f ? 165
                : displayRefreshHz >= 144.0f ? 144
                : displayRefreshHz >= 120.0f ? 120
                : displayRefreshHz >= 90.0f ? 90 : 60;

        if (thermalStatus >= THERMAL_SEVERE) {
            return new Profile(Tier.THERMAL_SAFE, 30, 5, 3, 0.45f, 0);
        }
        if (thermalStatus >= THERMAL_MODERATE) {
            return new Profile(Tier.THERMAL_SAFE, 45, 6, 4, 0.50f, 0);
        }
        if (ram < 4L * 1024L * 1024L * 1024L || cores <= 4) {
            return new Profile(Tier.LOW, 45, 6, 4, 0.50f, 0);
        }
        if (ram < 7L * 1024L * 1024L * 1024L || cores <= 6) {
            return new Profile(Tier.BALANCED, 60, 8, 5, 0.65f, 1);
        }
        return new Profile(Tier.HIGH, refresh, 10, 6, 0.75f, 2);
    }
}
