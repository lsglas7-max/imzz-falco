package git.artdeell.dnbootstrap.glfw;

import java.nio.ByteBuffer;

/** Opaque cursor data object used by the Android GLFW JNI callbacks. */
public final class GLFWCursor {
    public final ByteBuffer pixels;
    public final int width;
    public final int height;
    public final int hotspotX;
    public final int hotspotY;

    public GLFWCursor(ByteBuffer pixels, int width, int height, int hotspotX, int hotspotY) {
        this.pixels = pixels;
        this.width = width;
        this.height = height;
        this.hotspotX = hotspotX;
        this.hotspotY = hotspotY;
    }
}
