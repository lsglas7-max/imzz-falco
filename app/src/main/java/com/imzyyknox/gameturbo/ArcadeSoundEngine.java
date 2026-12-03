package com.imzyyknox.gameturbo;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import java.util.HashSet;
import java.util.Set;

/** Four original, locally bundled arcade sound effects. No network or microphone access. */
final class ArcadeSoundEngine {
    private final SoundPool pool;
    private final int[] samples = new int[4];
    private final Set<Integer> loaded = new HashSet<>();
    private boolean released;

    ArcadeSoundEngine(Context context) {
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        pool = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build();
        pool.setOnLoadCompleteListener((soundPool, sampleId, status) -> {
            if (status == 0) synchronized (loaded) { loaded.add(sampleId); }
        });
        samples[0] = pool.load(context, R.raw.arcade_chrome, 1);
        samples[1] = pool.load(context, R.raw.arcade_plasma, 1);
        samples[2] = pool.load(context, R.raw.arcade_aurora, 1);
        samples[3] = pool.load(context, R.raw.arcade_pixel, 1);
    }

    void play(int skin) {
        if (released) return;
        int index = Math.max(0, Math.min(3, skin));
        int sample = samples[index];
        boolean ready;
        synchronized (loaded) { ready = loaded.contains(sample); }
        if (ready && sample != 0) pool.play(sample, 0.88f, 0.88f, 1, 0, 1f);
    }

    void release() {
        if (released) return;
        released = true;
        try { pool.release(); } catch (Throwable ignored) { }
        synchronized (loaded) { loaded.clear(); }
    }
}
