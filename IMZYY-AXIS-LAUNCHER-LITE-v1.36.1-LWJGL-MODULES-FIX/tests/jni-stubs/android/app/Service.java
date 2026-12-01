package android.app;

import android.content.Context;
import android.content.Intent;
import android.os.IBinder;

public class Service extends Context {
    public static final int START_NOT_STICKY = 2;
    public int onStartCommand(Intent intent, int flags, int startId) { return START_NOT_STICKY; }
    public void stopSelf(int startId) { }
    public IBinder onBind(Intent intent) { return null; }
}
