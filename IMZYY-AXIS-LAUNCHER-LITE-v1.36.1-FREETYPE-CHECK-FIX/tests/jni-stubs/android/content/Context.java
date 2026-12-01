package android.content;

import java.io.File;

public class Context {
    public File getFilesDir() { return new File("."); }
    public File getCacheDir() { return new File("."); }
    public Object startService(Intent intent) { return null; }
}
