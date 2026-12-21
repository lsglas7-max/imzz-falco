package com.imzyyaxis.runtime;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;

/** Host regression test for selecting LWJGL JNI bindings independently from GLES renderers. */
public final class AxisGameBootstrapLibraryConfigTest {
    private AxisGameBootstrapLibraryConfigTest() { }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("axis-lwjgl-native-config").toFile();
        File gl = new File(root, "liblwjgl_opengl.so");
        File al = new File(root, "libopenal.so");
        try {
            writeFixture(gl);
            writeFixture(al);
            AxisGameBootstrap.configureLwjglNativeProperties(root);
            assertProperty("org.lwjgl.opengl.libname", gl.getCanonicalPath());
            assertProperty("org.lwjgl.openal.libname", al.getCanonicalPath());
            assertProperty("org.lwjgl.librarypath", root.getCanonicalPath());

            if (System.getProperty("org.lwjgl.opengl.libname").contains("gl4es")
                    || System.getProperty("org.lwjgl.opengl.libname").contains("mobileglues")) {
                throw new AssertionError("A GLES renderer was incorrectly selected as the LWJGL OpenGL JNI binding");
            }
            System.out.println("AXIS LWJGL OpenGL/OpenAL binding path test passed");
        } finally {
            gl.delete();
            al.delete();
            root.delete();
        }
    }

    private static void writeFixture(File file) throws Exception {
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(new byte[8192]);
        }
    }

    private static void assertProperty(String name, String expected) {
        String actual = System.getProperty(name);
        if (!expected.equals(actual)) {
            throw new AssertionError(name + " expected " + expected + " but was " + actual);
        }
    }
}
