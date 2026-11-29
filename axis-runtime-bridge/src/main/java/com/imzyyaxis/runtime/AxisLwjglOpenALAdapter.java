package com.imzyyaxis.runtime;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/**
 * Initializes the actual LWJGL OpenAL Java/JNI binding inside the Minecraft child JVM.
 * The Android-patched LWJGL classes and liblwjgl_openal.so must be provided by the
 * platform runtime. This adapter intentionally fails closed when either is absent.
 */
public final class AxisLwjglOpenALAdapter implements AutoCloseable {
    private long device;
    private long context;
    private boolean alcCreated;
    private boolean alCreated;
    private String version = "";
    private String error = "";

    public synchronized String open() {
        if (device != 0L && context != 0L) return status(true);
        try {
            loadBindingLibraries();
            Class<?> alc = Class.forName("org.lwjgl.openal.ALC");
            Class<?> alc10 = Class.forName("org.lwjgl.openal.ALC10");
            Class<?> al = Class.forName("org.lwjgl.openal.AL");
            Class<?> al10 = Class.forName("org.lwjgl.openal.AL10");

            alc.getMethod("create").invoke(null);
            alcCreated = true;
            Method openDevice = alc10.getMethod("alcOpenDevice", ByteBuffer.class);
            Object opened = openDevice.invoke(null, new Object[]{null});
            device = ((Long) opened).longValue();
            if (device == 0L) return fail("alcOpenDevice returned a null device");

            Method createAlcCapabilities = findSingleArgumentMethod(alc, "createCapabilities", long.class);
            Object alcCapabilities = createAlcCapabilities.invoke(null, Long.valueOf(device));
            Method createContext = alc10.getMethod("alcCreateContext", long.class, IntBuffer.class);
            context = ((Long) createContext.invoke(null, Long.valueOf(device), null)).longValue();
            if (context == 0L) return fail("alcCreateContext returned a null context");

            Method makeCurrent = alc10.getMethod("alcMakeContextCurrent", long.class);
            Object current = makeCurrent.invoke(null, Long.valueOf(context));
            if (!(current instanceof Boolean) || !((Boolean) current).booleanValue()) {
                return fail("alcMakeContextCurrent returned false");
            }
            Method createAlCapabilities = findSingleArgumentMethod(al, "createCapabilities", alcCapabilities.getClass());
            createAlCapabilities.invoke(null, alcCapabilities);
            alCreated = true;

            int versionToken = al10.getField("AL_VERSION").getInt(null);
            Object versionValue = al10.getMethod("alGetString", int.class).invoke(null, Integer.valueOf(versionToken));
            version = versionValue == null ? "unknown" : String.valueOf(versionValue);
            error = "";
            return status(true);
        } catch (Throwable throwable) {
            return fail(rootMessage(throwable));
        }
    }

    public synchronized String status() {
        return status(device != 0L && context != 0L);
    }

    private String status(boolean open) {
        return "{\"ok\":" + (open ? "true" : "false") + ",\"open\":" + (open ? "true" : "false")
                + ",\"backend\":\"LWJGL-OpenAL-JNI\",\"version\":\"" + escape(version)
                + "\",\"error\":\"" + escape(error) + "\"}";
    }

    private String fail(String reason) {
        error = reason == null || reason.length() == 0 ? "LWJGL OpenAL initialization failed" : reason;
        closeQuietly();
        return status(false);
    }

    private static void loadBindingLibraries() {
        // The module JNI library exposes the generated org.lwjgl.openal native methods.
        // OpenAL Soft itself is a separate shared library and must be loaded first.
        System.loadLibrary("openal");
        System.loadLibrary("lwjgl");
        System.loadLibrary("lwjgl_openal");
    }

    private static Method findSingleArgumentMethod(Class<?> owner, String name, Class<?> parameter)
            throws NoSuchMethodException {
        try {
            return owner.getMethod(name, parameter);
        } catch (NoSuchMethodException missingExact) {
            for (Method method : owner.getMethods()) {
                if (method.getName().equals(name) && method.getParameterTypes().length == 1
                        && method.getParameterTypes()[0].isAssignableFrom(parameter)) return method;
            }
            throw missingExact;
        }
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) current = current.getCause();
        String message = current.getMessage();
        return current.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", " ").replace("\n", " ");
    }

    @Override public synchronized void close() {
        closeQuietly();
    }

    private void closeQuietly() {
        try {
            Class<?> alc10 = Class.forName("org.lwjgl.openal.ALC10");
            if (context != 0L) {
                alc10.getMethod("alcMakeContextCurrent", long.class).invoke(null, Long.valueOf(0L));
                alc10.getMethod("alcDestroyContext", long.class).invoke(null, Long.valueOf(context));
            }
            if (device != 0L) {
                alc10.getMethod("alcCloseDevice", long.class).invoke(null, Long.valueOf(device));
            }
        } catch (Throwable ignored) { }
        try {
            if (alCreated) Class.forName("org.lwjgl.openal.AL").getMethod("destroy").invoke(null);
        } catch (Throwable ignored) { }
        try {
            if (alcCreated) Class.forName("org.lwjgl.openal.ALC").getMethod("destroy").invoke(null);
        } catch (Throwable ignored) { }
        device = 0L;
        context = 0L;
        alCreated = false;
        alcCreated = false;
    }
}
