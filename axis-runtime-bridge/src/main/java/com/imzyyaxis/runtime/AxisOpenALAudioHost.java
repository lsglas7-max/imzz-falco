package com.imzyyaxis.runtime;

/** OpenAL Soft Android host that runs inside the child Bionic JVM process. */
public final class AxisOpenALAudioHost implements AutoCloseable {
    private final AxisLwjglOpenALAdapter lwjgl = new AxisLwjglOpenALAdapter();
    public static final class AudioStatus {
        public final boolean ok;
        public final boolean open;
        public final String device;
        public final String version;
        public final String error;

        private AudioStatus(boolean ok, boolean open, String device, String version, String error) {
            this.ok = ok;
            this.open = open;
            this.device = device;
            this.version = version;
            this.error = error;
        }

        static AudioStatus parse(String json) {
            boolean ok = json != null && json.contains("\"ok\":true");
            boolean open = json != null && json.contains("\"open\":true");
            String device = field(json, "device");
            String version = field(json, "version");
            String error = field(json, "error");
            return new AudioStatus(ok, open, device, version, error);
        }
        private static String field(String json, String name) {
            if (json == null) return "";
            String token = "\"" + name + "\":\"";
            int start = json.indexOf(token);
            if (start < 0) return "";
            start += token.length();
            int end = json.indexOf('"', start);
            return end < 0 ? "" : json.substring(start, end);
        }
    }

    public AudioStatus open() { return AudioStatus.parse(lwjgl.open()); }
    public AudioStatus status() { return AudioStatus.parse(lwjgl.status()); }
    @Override public void close() { lwjgl.close(); }
}
