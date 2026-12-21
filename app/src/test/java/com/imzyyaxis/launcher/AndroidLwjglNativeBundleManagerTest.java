package com.imzyyaxis.launcher;

import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AndroidLwjglNativeBundleManagerTest {
    @Test
    public void androidPlatformLibrariesAreNotRequiredAsLwjglJniModules() {
        Set<String> metadataModules = new LinkedHashSet<>(Arrays.asList(
                "core", "glfw", "opengl", "openal", "jemalloc", "nanovg", "stb", "tinyfd", "vma"));

        Set<String> nativeRequirements = AndroidLwjglNativeBundleManager
                .nativeBundleRequiredModules(3, metadataModules);

        assertTrue(nativeRequirements.contains("core"));
        assertTrue(nativeRequirements.contains("opengl"));
        assertFalse(nativeRequirements.contains("jemalloc"));
        assertTrue(nativeRequirements.contains("stb"));
        assertTrue(nativeRequirements.contains("nanovg"));
        assertTrue(nativeRequirements.contains("tinyfd"));
        assertTrue(nativeRequirements.contains("vma"));
        assertFalse(nativeRequirements.contains("glfw"));
        assertFalse(nativeRequirements.contains("openal"));
    }
}
