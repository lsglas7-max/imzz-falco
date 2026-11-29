package com.imzyyaxis.desktop;

import org.junit.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class DesktopPlatformTest {
    @Test public void detectsWindowsX64() {
        DesktopPlatform value = DesktopPlatform.from("Windows 11", "amd64");
        assertEquals(DesktopPlatform.OperatingSystem.WINDOWS, value.operatingSystem());
        assertEquals(DesktopPlatform.Architecture.X86_64, value.architecture());
        assertEquals("windows", value.osKey());
        assertEquals("64", value.architectureToken());
    }

    @Test public void detectsLinuxArm64() {
        DesktopPlatform value = DesktopPlatform.from("Linux", "aarch64");
        assertEquals("linux", value.osKey());
        assertEquals("64", value.architectureToken());
    }

    @Test public void resolvesNativeClassifierWithArchitectureToken() {
        DesktopPlatform value = DesktopPlatform.from("Windows 11", "amd64");
        Map<String, String> mapping = new LinkedHashMap<String, String>();
        mapping.put("windows", "natives-windows-${arch}");
        Map<String, Object> classifiers = new LinkedHashMap<String, Object>();
        classifiers.put("natives-windows-64", new Object());
        assertEquals("natives-windows-64", value.selectNativeClassifier(mapping, classifiers));
    }

    @Test public void rejectsUnknownOperatingSystem() {
        try {
            DesktopPlatform.from("Plan 9", "x86_64");
            fail("Unknown OS must be rejected.");
        } catch (IllegalArgumentException expected) { }
    }
}
