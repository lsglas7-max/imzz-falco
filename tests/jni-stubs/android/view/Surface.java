package android.view;

/** Minimal compile-time stand-in for android.view.Surface in host JVM smoke tests. */
public final class Surface {
    private final boolean valid;
    public Surface() { this(true); }
    public Surface(boolean valid) { this.valid = valid; }
    public boolean isValid() { return valid; }
}
