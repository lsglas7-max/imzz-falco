package com.imzyyaxis.launcher;

import android.content.Context;
import java.io.File;

final class AxisNativeLibraries {
    private AxisNativeLibraries() { }
    static File directory(Context context) { return context.getFilesDir(); }
}
