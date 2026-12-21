package com.imzyyaxis.launcher;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class MinecraftRuntimeProfileTest {
    @Test
    public void prefersMojangDeclaredJavaMajor() throws Exception {
        JSONObject metadata = new JSONObject("{\"javaVersion\":{\"majorVersion\":25}}");
        assertEquals(25, MinecraftRuntimeProfile.requiredJavaMajor("26.1", metadata));
    }

    @Test
    public void resolvesLegacyAndModernFallbackVersions() {
        assertEquals(8, MinecraftRuntimeProfile.fallbackJavaMajor("1.16.5"));
        assertEquals(16, MinecraftRuntimeProfile.fallbackJavaMajor("1.17.1"));
        assertEquals(17, MinecraftRuntimeProfile.fallbackJavaMajor("1.20.4"));
        assertEquals(21, MinecraftRuntimeProfile.fallbackJavaMajor("1.20.5"));
        assertEquals(21, MinecraftRuntimeProfile.fallbackJavaMajor("1.21.11"));
        assertEquals(25, MinecraftRuntimeProfile.fallbackJavaMajor("26.1"));
        assertEquals(8, MinecraftRuntimeProfile.fallbackJavaMajor("b1.7.3"));
        assertEquals(25, MinecraftRuntimeProfile.fallbackJavaMajor("26w48a"));
        assertEquals(21, MinecraftRuntimeProfile.fallbackJavaMajor("24w14a"));
        assertEquals(17, MinecraftRuntimeProfile.fallbackJavaMajor("23w13a"));
        assertEquals(0, MinecraftRuntimeProfile.fallbackJavaMajor("21w37a"));
        assertEquals(0, MinecraftRuntimeProfile.fallbackJavaMajor("27.1"));
        assertEquals(0, MinecraftRuntimeProfile.fallbackJavaMajor("27w01a"));
    }

    @Test
    public void parsesLegacyAndModernRuntimeVersionStrings() {
        assertEquals(8, MinecraftRuntimeProfile.parseRuntimeMajor("1.8.0_412"));
        assertEquals(17, MinecraftRuntimeProfile.parseRuntimeMajor("17.0.12+7"));
        assertEquals(21, MinecraftRuntimeProfile.parseRuntimeMajor("21.0.5"));
        assertEquals(25, MinecraftRuntimeProfile.parseRuntimeMajor("25-ea"));
    }

    @Test
    public void selectsExactMatchingRuntime() throws Exception {
        JSONArray installed = new JSONArray()
                .put(new JSONObject().put("id", "java17").put("javaMajor", 17))
                .put(new JSONObject().put("id", "java21").put("javaMajor", 21));
        assertEquals("java21", MinecraftRuntimeProfile.findExactRuntime(installed, 21).optString("id"));
        assertNull(MinecraftRuntimeProfile.findExactRuntime(installed, 25));
        assertNotNull(MinecraftRuntimeProfile.findExactRuntime(installed, 17));
    }

    @Test
    public void onlySelectsBionicRuntimeForAndroidExecution() throws Exception {
        JSONArray installed = new JSONArray()
                .put(new JSONObject().put("id", "linux-java21").put("javaMajor", 21))
                .put(new JSONObject().put("id", "bionic-java21").put("javaMajor", 21)
                        .put("bionicCompatible", true).put("bionicInterpreter", "/system/bin/linker64"))
                .put(new JSONObject().put("id", "verified-java21").put("javaMajor", 21)
                        .put("bionicCompatible", true).put("bionicInterpreter", "/system/bin/linker64")
                        .put("executionVerified", true));
        assertEquals("bionic-java21", MinecraftRuntimeProfile.findExactBionicRuntime(installed, 21, false).optString("id"));
        assertEquals("verified-java21", MinecraftRuntimeProfile.findExactBionicRuntime(installed, 21, true).optString("id"));
        assertNull(MinecraftRuntimeProfile.findExactBionicRuntime(installed, 17, false));
    }

}
