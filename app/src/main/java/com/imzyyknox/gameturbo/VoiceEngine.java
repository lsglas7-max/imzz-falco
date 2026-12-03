package com.imzyyknox.gameturbo;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Process;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mesin voice changer. Dua mode:
 * - LIVE: mikrofon -> efek real-time -> keluaran audio (earphone / Bluetooth / speaker). Jeda sekitar 30 ms.
 * - REKAM: rekam lalu putar ulang dengan efek (durasi tetap, bukan sekadar mempercepat/memperlambat).
 * Efek memakai pitch shifter delay-line dua kepala (durasi tidak berubah), ring modulator, dan echo.
 * Android tidak mengizinkan aplikasi biasa menggantikan input mikrofon aplikasi lain (game / telepon).
 */
final class VoiceEngine {
    static final int RATE = 22050;       // rekam & putar ulang
    static final int LIVE_RATE = 44100;  // live: 44100 Hz dijamin didukung semua perangkat

    static final String[] FX_NAME = {"NORMAL", "FEMALE", "MALE", "CHILD", "ROBOT", "MONSTER", "ALIEN", "ECHO"};
    private static final float[] FX_PITCH = {1f, 1.26f, .79f, 1.5f, 1f, .63f, 1.18f, 1f};
    private static final float[] FX_RING = {0f, 0f, 0f, 0f, 50f, 0f, 95f, 0f};
    private static final boolean[] FX_ECHO = {false, false, false, false, false, true, false, true};

    /** Pengolah efek per sampel. Satu instance dipakai satu aliran audio. */
    static final class Fx {
        private final int rate, dl, n;
        private final float[] buf, echo;
        private int w, ei;
        private float d1;
        private double ph;
        volatile float pitch = 1f, ringHz = 0f;
        volatile boolean echoOn = false;

        Fx(int rate) {
            this.rate = rate;
            this.dl = Math.round(rate * 0.045f);   // jendela crossfade ~45 ms
            this.n = dl * 4 + 8;
            this.buf = new float[n];
            this.echo = new float[Math.round(rate * 0.22f) + 1];
        }

        /** fx di luar 0..7 berarti pitch bebas (custom). */
        void set(int fx, float custom) {
            if (fx < 0 || fx >= FX_NAME.length) { pitch = custom; ringHz = 0f; echoOn = false; }
            else { pitch = FX_PITCH[fx]; ringHz = FX_RING[fx]; echoOn = FX_ECHO[fx]; }
        }

        private float read(float delay) {
            float pos = w - delay;
            if (pos < 0) pos += n;
            int i0 = (int) pos;
            if (i0 >= n) i0 = n - 1;
            float fr = pos - i0;
            int i1 = i0 + 1;
            if (i1 >= n) i1 = 0;
            return buf[i0] * (1f - fr) + buf[i1] * fr;
        }

        float process(float x) {
            buf[w] = x;
            float p = pitch, out;
            if (Math.abs(p - 1f) < 0.005f) {
                out = x;
            } else {
                float d2 = d1 + dl * 0.5f;
                if (d2 >= dl) d2 -= dl;
                float s = (float) Math.sin(Math.PI * d1 / dl);
                float g1 = s * s, g2 = 1f - g1;
                out = g1 * read(d1) + g2 * read(d2);
                d1 += 1f - p;
                if (d1 >= dl) d1 -= dl; else if (d1 < 0) d1 += dl;
            }
            w++;
            if (w >= n) w = 0;
            float rh = ringHz;
            if (rh > 0f) {
                ph += 2.0 * Math.PI * rh / rate;
                if (ph > 2.0 * Math.PI) ph -= 2.0 * Math.PI;
                out *= 0.3f + 0.7f * (float) Math.sin(ph);
            }
            if (echoOn) {
                float e = echo[ei];
                float y = out + e * 0.45f;
                echo[ei] = out + e * 0.38f;
                ei++;
                if (ei >= echo.length) ei = 0;
                out = y;
            }
            return out;
        }
    }

    private static short toShort(float y) {
        if (y > 1f) y = 1f; else if (y < -1f) y = -1f;
        return (short) (y * 32767f);
    }

    // ------------------------------------------------------------ rekam & putar ulang
    private final AtomicBoolean recording = new AtomicBoolean(false);
    private final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
    private AudioRecord recorder;
    private AudioTrack track;

    boolean isRecording() { return recording.get(); }
    boolean hasAudio() { synchronized (pcm) { return pcm.size() >= 2048; } }
    int seconds() { synchronized (pcm) { return pcm.size() / 2 / RATE; } }

    /** Mengembalikan null kalau berhasil, atau pesan error. */
    String start() {
        if (recording.get()) return null;
        if (live.get()) stopLive();
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) { recorder.release(); recorder = null; return "Mikrofon tidak tersedia"; }
            synchronized (pcm) { pcm.reset(); }
            recording.set(true);
            final AudioRecord r = recorder;
            r.startRecording();
            new Thread(() -> {
                short[] buf = new short[2048];
                while (recording.get()) {
                    int n = r.read(buf, 0, buf.length);
                    if (n > 0) synchronized (pcm) { for (int i = 0; i < n; i++) { pcm.write(buf[i] & 255); pcm.write((buf[i] >> 8) & 255); } }
                }
            }).start();
            return null;
        } catch (Exception e) { recording.set(false); return "Gagal membuka mikrofon: " + e.getMessage(); }
    }

    void stop() {
        recording.set(false);
        try { if (recorder != null) { recorder.stop(); recorder.release(); } } catch (Exception ignored) { }
        recorder = null;
    }

    void stopPlay() {
        try { if (track != null) { track.pause(); track.flush(); track.release(); } } catch (Exception ignored) { }
        track = null;
    }

    /** Putar rekaman dengan efek fxIdx (0..7, selain itu pakai pitch custom). Null bila berhasil, atau pesan error. */
    String play(int fxIdx, float customPitch) {
        if (recording.get()) stop();
        byte[] raw; synchronized (pcm) { raw = pcm.toByteArray(); }
        if (raw.length < 2048) return "Rekam suara dulu";
        try {
            int count = raw.length / 2;
            Fx f = new Fx(RATE);
            f.set(fxIdx, customPitch);
            int extra = f.echoOn ? RATE / 2 : 0;
            short[] out = new short[count + extra];
            for (int i = 0; i < out.length; i++) {
                float x = 0f;
                if (i < count) x = (short) ((raw[i * 2] & 255) | (raw[i * 2 + 1] << 8)) / 32768f;
                out[i] = toShort(f.process(x));
            }
            stopPlay();
            track = new AudioTrack(AudioManager.STREAM_MUSIC, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, out.length * 2, AudioTrack.MODE_STATIC);
            track.write(out, 0, out.length);
            track.play();
            return null;
        } catch (Exception e) { return "Playback gagal: " + e.getMessage(); }
    }

    // ------------------------------------------------------------ LIVE
    private final AtomicBoolean live = new AtomicBoolean(false);
    private volatile Fx liveFx;
    private volatile float liveGain = 1.0f;
    private Thread liveThread;
    private AudioRecord liveRec;
    private AudioTrack liveTrack;

    boolean isLive() { return live.get(); }

    /** Ganti efek saat LIVE sedang jalan (langsung terdengar). */
    void setLive(int fxIdx, float customPitch) {
        Fx f = liveFx;
        if (f != null) f.set(fxIdx, customPitch);
    }

    void setGain(float g) { liveGain = Math.max(0.2f, Math.min(2.5f, g)); }

    /** true bila ada earphone kabel/Bluetooth/USB. Tanpa itu, LIVE lewat speaker bisa berdengung. */
    static boolean hasHeadset(Context c) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_USB_DEVICE) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    /** Mulai LIVE. Mengembalikan null bila berhasil, atau pesan error. */
    String startLive(int fxIdx, float customPitch) {
        if (live.get()) { setLive(fxIdx, customPitch); return null; }
        if (recording.get()) stop();
        stopPlay();
        try {
            final int chunk = 512; // sekitar 11 ms per blok
            int rmin = AudioRecord.getMinBufferSize(LIVE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            final AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.MIC, LIVE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(rmin, chunk * 4));
            if (r.getState() != AudioRecord.STATE_INITIALIZED) { r.release(); return "Mikrofon tidak tersedia (dipakai aplikasi lain?)"; }
            int tmin = AudioTrack.getMinBufferSize(LIVE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            final AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(LIVE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(Math.max(tmin, chunk * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build();
            final Fx f = new Fx(LIVE_RATE);
            f.set(fxIdx, customPitch);
            liveFx = f; liveRec = r; liveTrack = t;
            live.set(true);
            r.startRecording();
            t.play();
            liveThread = new Thread(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
                short[] in = new short[chunk], out = new short[chunk];
                while (live.get()) {
                    int got = r.read(in, 0, chunk);
                    if (got < 0) break;
                    if (got == 0) continue;
                    float g = liveGain;
                    for (int i = 0; i < got; i++) out[i] = toShort(f.process(in[i] / 32768f) * g);
                    t.write(out, 0, got);
                }
            }, "imzyy-live");
            liveThread.start();
            return null;
        } catch (Throwable e) {
            live.set(false);
            releaseLive();
            return "LIVE gagal: " + e.getMessage();
        }
    }

    void stopLive() {
        live.set(false);
        Thread th = liveThread;
        liveThread = null;
        if (th != null) { try { th.join(400); } catch (InterruptedException ignored) { } }
        releaseLive();
    }

    private void releaseLive() {
        liveFx = null;
        try { if (liveRec != null) liveRec.stop(); } catch (Exception ignored) { }
        try { if (liveRec != null) liveRec.release(); } catch (Exception ignored) { }
        try { if (liveTrack != null) { liveTrack.pause(); liveTrack.flush(); } } catch (Exception ignored) { }
        try { if (liveTrack != null) liveTrack.release(); } catch (Exception ignored) { }
        liveRec = null;
        liveTrack = null;
    }

    void release() { stop(); stopPlay(); stopLive(); }
}
