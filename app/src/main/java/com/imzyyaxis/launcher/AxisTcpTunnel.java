package com.imzyyaxis.launcher;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

import org.json.JSONObject;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Binary TCP stream tunnel carried by authenticated WSS sessions to AXIS's relay. */
final class AxisTcpTunnel {
    private static final int OPEN = 1;
    private static final int DATA = 2;
    private static final int CLOSE = 3;
    private static final int OPEN_OK = 4;
    private static final int OPEN_ERROR = 5;
    private static final int CHUNK = 16 * 1024;

    private AxisTcpTunnel() { }

    private static OkHttpClient client() {
        return new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    static HostTunnel startHost(String websocketUrl, String authToken, int localGamePort) throws Exception {
        if (localGamePort < 1 || localGamePort > 65535) throw new IllegalArgumentException("Port game lokal tidak valid.");
        HostTunnel tunnel = new HostTunnel(websocketUrl, authToken, localGamePort);
        try {
            tunnel.start();
            return tunnel;
        } catch (Exception error) {
            tunnel.close();
            throw error;
        }
    }

    static GuestTunnel startGuest(String websocketUrl, String authToken) throws Exception {
        GuestTunnel tunnel = new GuestTunnel(websocketUrl, authToken);
        tunnel.start();
        return tunnel;
    }

    static final class HostTunnel implements Closeable {
        private final String url;
        private final String authToken;
        private final int gamePort;
        private final OkHttpClient client = client();
        private final Map<Integer, Socket> streams = new ConcurrentHashMap<>();
        private final CountDownLatch ready = new CountDownLatch(1);
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private volatile WebSocket webSocket;
        private volatile String failure = "";

        HostTunnel(String url, String authToken, int gamePort) {
            this.url = url; this.authToken = authToken; this.gamePort = gamePort;
        }

        void start() throws Exception {
            Request request = new Request.Builder().url(url).header("Authorization", "Bearer " + authToken).build();
            webSocket = client.newWebSocket(request, new WebSocketListener() {
                @Override public void onOpen(WebSocket socket, Response response) { }
                @Override public void onMessage(WebSocket socket, String text) {
                    try {
                        JSONObject message = new JSONObject(text);
                        if ("HOST_READY".equals(message.optString("type"))) ready.countDown();
                        else if ("ERROR".equals(message.optString("type"))) {
                            failure = message.optString("message", "Relay host error.");
                            ready.countDown();
                        }
                    } catch (Exception ignored) { }
                }
                @Override public void onMessage(WebSocket socket, ByteString bytes) { handleFrame(bytes.toByteArray()); }
                @Override public void onFailure(WebSocket socket, Throwable error, Response response) {
                    failure = error.getMessage() == null ? "Relay connection failed." : error.getMessage();
                    ready.countDown();
                    closeStreams();
                }
                @Override public void onClosed(WebSocket socket, int code, String reason) { closeStreams(); }
            });
            if (!ready.await(12, TimeUnit.SECONDS)) throw new IOException("Relay tidak menjawab sebagai host dalam 12 detik.");
            if (!failure.isEmpty()) throw new IOException(failure);
            Thread keepalive = new Thread(() -> {
                while (!closed.get()) {
                    try { Thread.sleep(15000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                    WebSocket active = webSocket;
                    if (active != null && !closed.get()) active.send("{\"type\":\"PING\"}");
                }
            }, "axis-relay-keepalive");
            keepalive.setDaemon(true);
            keepalive.start();
        }

        private void handleFrame(byte[] frame) {
            if (frame.length < 5) return;
            ByteBuffer buffer = ByteBuffer.wrap(frame);
            int type = buffer.get() & 0xff;
            int id = buffer.getInt();
            if (id == 0) return;
            if (type == OPEN) {
                if (streams.containsKey(id)) { send(frame(OPEN_ERROR, id, new byte[0])); return; }
                Socket socket = new Socket();
                try {
                    socket.connect(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), gamePort), 5000);
                    socket.setTcpNoDelay(true);
                    streams.put(id, socket);
                    send(frame(OPEN_OK, id, new byte[0]));
                    startReader(id, socket);
                } catch (IOException e) {
                    closeQuietly(socket);
                    send(frame(OPEN_ERROR, id, new byte[0]));
                }
            } else if (type == DATA) {
                Socket socket = streams.get(id);
                if (socket == null || socket.isClosed()) return;
                try {
                    OutputStream output = socket.getOutputStream();
                    output.write(frame, 5, frame.length - 5);
                    output.flush();
                } catch (IOException e) { closeStream(id); }
            } else if (type == CLOSE || type == OPEN_ERROR) {
                closeStream(id);
            }
        }

        private void startReader(int id, Socket socket) {
            Thread reader = new Thread(() -> {
                byte[] chunk = new byte[CHUNK];
                try (InputStream input = socket.getInputStream()) {
                    int count;
                    while (!closed.get() && (count = input.read(chunk)) >= 0) {
                        if (count == 0) continue;
                        byte[] payload = new byte[count];
                        System.arraycopy(chunk, 0, payload, 0, count);
                        if (!send(frame(DATA, id, payload))) break;
                    }
                } catch (IOException ignored) {
                } finally {
                    send(frame(CLOSE, id, new byte[0]));
                    closeStream(id);
                }
            }, "axis-relay-host-stream-" + id);
            reader.setDaemon(true);
            reader.start();
        }

        private boolean send(byte[] frame) {
            WebSocket active = webSocket;
            return active != null && !closed.get() && active.send(ByteString.of(frame));
        }

        private void closeStream(int id) { closeQuietly(streams.remove(id)); }
        private void closeStreams() {
            for (Integer id : streams.keySet()) closeStream(id);
        }
        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            closeStreams();
            if (webSocket != null) webSocket.close(1000, "Host stopped");
            client.dispatcher().executorService().shutdown();
            client.connectionPool().evictAll();
        }
    }

    static final class GuestTunnel implements Closeable {
        private final String url;
        private final String authToken;
        private final OkHttpClient client = client();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final Map<Socket, WebSocket> active = new ConcurrentHashMap<>();
        private ServerSocket serverSocket;
        private Thread acceptThread;
        private int localPort;

        GuestTunnel(String url, String authToken) { this.url = url; this.authToken = authToken; }

        void start() throws IOException {
            serverSocket = new ServerSocket(0, 12, InetAddress.getByName("127.0.0.1"));
            localPort = serverSocket.getLocalPort();
            acceptThread = new Thread(this::acceptLoop, "axis-relay-local-proxy");
            acceptThread.setDaemon(true);
            acceptThread.start();
        }

        int getLocalPort() { return localPort; }

        private void acceptLoop() {
            while (!closed.get()) {
                try {
                    Socket socket = serverSocket.accept();
                    socket.setTcpNoDelay(true);
                    Thread worker = new Thread(() -> bridge(socket), "axis-relay-guest-stream");
                    worker.setDaemon(true);
                    worker.start();
                } catch (IOException e) {
                    if (!closed.get()) close();
                    break;
                }
            }
        }

        private void bridge(Socket local) {
            int streamId = new Random().nextInt(Integer.MAX_VALUE - 1) + 1;
            CountDownLatch ready = new CountDownLatch(1);
            CountDownLatch opened = new CountDownLatch(1);
            AtomicBoolean denied = new AtomicBoolean(false);
            AtomicBoolean done = new AtomicBoolean(false);
            Request request = new Request.Builder().url(url).header("Authorization", "Bearer " + authToken).build();
            WebSocket socket = client.newWebSocket(request, new WebSocketListener() {
                @Override public void onMessage(WebSocket webSocket, String text) {
                    try {
                        JSONObject message = new JSONObject(text);
                        String type = message.optString("type");
                        if ("GUEST_READY".equals(type)) ready.countDown();
                        else if ("ERROR".equals(type)) {
                            denied.set(true); ready.countDown(); opened.countDown(); closeQuietly(local);
                        }
                    } catch (Exception ignored) { }
                }
                @Override public void onMessage(WebSocket webSocket, ByteString data) {
                    byte[] frame = data.toByteArray();
                    if (frame.length < 5) return;
                    ByteBuffer buffer = ByteBuffer.wrap(frame);
                    int type = buffer.get() & 0xff;
                    int id = buffer.getInt();
                    if (id != streamId) return;
                    if (type == OPEN_OK) { opened.countDown(); return; }
                    if (type == OPEN_ERROR) { denied.set(true); opened.countDown(); closeQuietly(local); return; }
                    if (type == DATA) {
                        try {
                            OutputStream output = local.getOutputStream();
                            output.write(frame, 5, frame.length - 5);
                            output.flush();
                        } catch (IOException e) { closeQuietly(local); }
                    } else if (type == CLOSE) {
                        closeQuietly(local);
                    }
                }
                @Override public void onFailure(WebSocket webSocket, Throwable error, Response response) {
                    denied.set(true); ready.countDown(); opened.countDown(); closeQuietly(local);
                }
                @Override public void onClosed(WebSocket webSocket, int code, String reason) { closeQuietly(local); }
            });
            active.put(local, socket);
            try {
                if (!ready.await(12, TimeUnit.SECONDS) || denied.get()) return;
                socket.send(ByteString.of(frame(OPEN, streamId, new byte[0])));
                if (!opened.await(12, TimeUnit.SECONDS) || denied.get()) return;
                byte[] chunk = new byte[CHUNK];
                InputStream input = local.getInputStream();
                int count;
                while (!closed.get() && !local.isClosed() && (count = input.read(chunk)) >= 0) {
                    if (count == 0) continue;
                    byte[] payload = new byte[count];
                    System.arraycopy(chunk, 0, payload, 0, count);
                    if (!socket.send(ByteString.of(frame(DATA, streamId, payload)))) break;
                }
            } catch (Exception ignored) {
            } finally {
                if (done.compareAndSet(false, true)) socket.send(ByteString.of(frame(CLOSE, streamId, new byte[0])));
                socket.close(1000, "Guest stream closed");
                active.remove(local);
                closeQuietly(local);
            }
        }

        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) { }
            for (Map.Entry<Socket, WebSocket> entry : active.entrySet()) {
                closeQuietly(entry.getKey());
                entry.getValue().close(1000, "Guest tunnel stopped");
            }
            active.clear();
            client.dispatcher().executorService().shutdown();
            client.connectionPool().evictAll();
        }
    }

    private static byte[] frame(int type, int streamId, byte[] payload) {
        ByteBuffer buffer = ByteBuffer.allocate(5 + payload.length);
        buffer.put((byte) type).putInt(streamId).put(payload);
        return buffer.array();
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) return;
        try { socket.close(); } catch (IOException ignored) { }
    }
}
