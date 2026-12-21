package com.imzyyaxis.launcher;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.net.URLStreamHandlerFactory;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Host-only integration test for the real downloader using a deterministic HTTPS handler. */
public final class MojangRangeResumeIntegrationTest {
    private static byte[] payload;
    private static String mode;
    private static final AtomicInteger requestCount = new AtomicInteger();
    private static final AtomicInteger bodyReadCount = new AtomicInteger();
    private static final AtomicReference<String> lastRange = new AtomicReference<>("");

    private static final class FakeHttpsConnection extends HttpURLConnection {
        private String range;
        private int responseCode;
        private String contentRange;
        private long contentLength;

        FakeHttpsConnection(URL url) { super(url); }

        private void prepare() {
            if (responseCode != 0) return;
            range = getRequestProperty("Range");
            requestCount.incrementAndGet();
            lastRange.set(range == null ? "<none>" : range);
            if (range == null) {
                responseCode = HTTP_OK;
                contentLength = payload.length;
            } else if ("NO_RANGE".equals(mode)) {
                responseCode = HTTP_OK;
                contentLength = payload.length;
            } else {
                int offset = Integer.parseInt(range.substring(6, range.length() - 1));
                responseCode = HTTP_PARTIAL;
                contentRange = "bytes " + offset + "-" + (payload.length - 1) + "/" + payload.length;
                contentLength = payload.length - offset;
            }
        }

        @Override public int getResponseCode() { prepare(); return responseCode; }
        @Override public String getHeaderField(String name) {
            prepare();
            return "Content-Range".equalsIgnoreCase(name) ? contentRange : null;
        }
        @Override public long getContentLengthLong() { prepare(); return contentLength; }
        @Override public InputStream getInputStream() {
            prepare();
            bodyReadCount.incrementAndGet();
            if (range == null && !"HASH_MISMATCH".equals(mode)) {
                return new ByteArrayInputStream(Arrays.copyOf(payload, 256 * 1024));
            }
            if (range == null) return new ByteArrayInputStream(payload);
            if ("NO_RANGE".equals(mode)) return new ByteArrayInputStream(payload);
            int offset = Integer.parseInt(range.substring(6, range.length() - 1));
            return new ByteArrayInputStream(Arrays.copyOfRange(payload, offset, payload.length));
        }
        @Override public void disconnect() { }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }

    private static void installHttpsHandler() {
        URL.setURLStreamHandlerFactory(new URLStreamHandlerFactory() {
            @Override public URLStreamHandler createURLStreamHandler(String protocol) {
                if (!"https".equals(protocol)) return null;
                return new URLStreamHandler() {
                    @Override protected URLConnection openConnection(URL url) {
                        return new FakeHttpsConnection(url);
                    }
                };
            }
        });
    }

    private static void reset(String nextMode) {
        mode = nextMode;
        requestCount.set(0);
        bodyReadCount.set(0);
        lastRange.set("");
    }

    private static String sha1(byte[] bytes) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-1").digest(bytes);
        StringBuilder result = new StringBuilder();
        for (byte value : hash) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }

    private static void download(File target, String expectedHash) throws Exception {
        MojangGameInstaller installer = new MojangGameInstaller(progress -> { });
        Method method = MojangGameInstaller.class.getDeclaredMethod("downloadVerified",
                String.class, File.class, String.class, long.class);
        method.setAccessible(true);
        try {
            method.invoke(installer, "https://libraries.minecraft.net/axis-range-test.bin",
                    target, expectedHash, (long) payload.length);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw error;
        }
    }

    private static File temporaryTarget(String suffix) throws Exception {
        File root = Files.createTempDirectory("axis-range-" + suffix).toFile();
        root.deleteOnExit();
        return new File(root, "artifact.jar");
    }

    private static void testInterruptedTransferResumesAutomatically() throws Exception {
        reset("RESUME");
        File target = temporaryTarget("auto");
        String expectedHash = sha1(payload);
        download(target, expectedHash);
        if (!target.isFile() || target.length() != payload.length
                || !expectedHash.equals(sha1(Files.readAllBytes(target.toPath())))) {
            throw new AssertionError("resumed artifact did not pass size/SHA-1 verification");
        }
        if (requestCount.get() != 2 || !lastRange.get().equals("bytes=262144-")) {
            throw new AssertionError("retry did not resume from byte 262144: " + requestCount + " / " + lastRange);
        }
        System.out.println("PASS: interrupted 1 MiB transfer resumed from byte 262144 and SHA-1 verified.");
    }

    private static void testServerWithoutRangeDoesNotRestartPayload() throws Exception {
        reset("NO_RANGE");
        File target = temporaryTarget("no-range");
        String expectedHash = sha1(payload);
        try {
            download(target, expectedHash);
            throw new AssertionError("non-Range server should be rejected after an interrupted transfer");
        } catch (IllegalStateException expected) {
            if (!expected.getMessage().contains("tidak mendukung HTTP Range")) throw expected;
        }
        File partial = new File(target.getParentFile(), target.getName() + ".axis-part");
        if (requestCount.get() != 2 || bodyReadCount.get() != 1 || partial.exists() || target.exists()) {
            throw new AssertionError("non-Range server was allowed to restart/re-read payload or left an unresumable partial file");
        }
        System.out.println("PASS: server without Range is stopped before the second body; unusable partial is removed for a fresh estimate.");
    }

    private static void testChecksumMismatchIsNeverRetried() throws Exception {
        reset("HASH_MISMATCH");
        File target = temporaryTarget("bad-hash");
        String badHash = "0000000000000000000000000000000000000000";
        try {
            download(target, badHash);
            throw new AssertionError("bad SHA-1 should fail");
        } catch (SecurityException expected) {
            if (!expected.getMessage().contains("Checksum SHA-1")) throw expected;
        }
        File partial = new File(target.getParentFile(), target.getName() + ".axis-part");
        if (requestCount.get() != 1 || target.exists() || partial.exists()) {
            throw new AssertionError("checksum failure retried or retained an untrusted file");
        }
        System.out.println("PASS: SHA-1 mismatch stops after one request and deletes the untrusted partial file.");
    }

    public static void main(String[] args) throws Exception {
        installHttpsHandler();
        payload = new byte[1024 * 1024];
        new Random(1234567L).nextBytes(payload);
        testInterruptedTransferResumesAutomatically();
        testServerWithoutRangeDoesNotRestartPayload();
        testChecksumMismatchIsNeverRetried();
    }
}
