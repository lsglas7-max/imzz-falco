package com.imzyyknox.gameturbo;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Persisted periodic job: third safety net that brings the floating window back after process death or reboot. */
public class ServiceRecoveryJob extends JobService {
    @Override public boolean onStartJob(JobParameters params) {
        try { ServiceRecovery.ensureRunning(getApplicationContext()); }
        catch (Throwable error) { CrashGuard.record(getApplicationContext(), "recovery-job", error); }
        return false; // finished; nothing runs in the background
    }

    @Override public boolean onStopJob(JobParameters params) { return true; }
}
