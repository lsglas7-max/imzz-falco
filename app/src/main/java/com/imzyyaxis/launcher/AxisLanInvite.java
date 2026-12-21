package com.imzyyaxis.launcher;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;

/** UDP invite-code discovery for peers on the same IPv4 broadcast domain. */
final class AxisLanInvite {
    static final int DISCOVERY_PORT = 39777;
    private static final String REQUEST_PREFIX = "AXIS_DISCOVER|";
    private static final String RESPONSE_PREFIX = "AXIS_FOUND|";

    private AxisLanInvite() { }

    static Host startHost(String inviteCode, int gamePort) throws IOException {
        String normalized = AxisInviteCode.normalizeLan(inviteCode);
        validatePort(gamePort);
        if (normalized.isEmpty()) throw new IllegalArgumentException("Kode undangan LAN tidak valid.");
        return new Host(normalized, gamePort);
    }

    static ResolvedInvite resolve(String inviteCode, int timeoutMs) throws IOException {
        String normalized = AxisInviteCode.normalizeLan(inviteCode);
        if (normalized.isEmpty()) throw new IllegalArgumentException("Format kode undangan LAN harus AX-XXXXXX.");
        if (timeoutMs < 500 || timeoutMs > 15000) throw new IllegalArgumentException("Timeout LAN di luar batas.");
        byte[] bytes = (REQUEST_PREFIX + normalized).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        long deadline = System.currentTimeMillis() + timeoutMs;
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(350);
            for (InetAddress broadcast : getBroadcastAddresses()) {
                try {
                    socket.send(new DatagramPacket(bytes, bytes.length, broadcast, DISCOVERY_PORT));
                } catch (IOException ignored) {
                    // Try the remaining active network interfaces.
                }
            }
            try {
                InetAddress limitedBroadcast = InetAddress.getByName("255.255.255.255");
                socket.send(new DatagramPacket(bytes, bytes.length, limitedBroadcast, DISCOVERY_PORT));
            } catch (IOException ignored) {
                // Interface-directed broadcasts may still have succeeded.
            }
            byte[] receiveBuffer = new byte[256];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket packet = new DatagramPacket(receiveBuffer, receiveBuffer.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException timeout) {
                    continue;
                }
                String response = new String(packet.getData(), packet.getOffset(), packet.getLength(),
                        java.nio.charset.StandardCharsets.US_ASCII);
                String[] fields = response.split("\\|", -1);
                if (fields.length != 3 || !RESPONSE_PREFIX.equals(fields[0] + "|")) continue;
                if (!normalized.equals(fields[1])) continue;
                int port;
                try { port = Integer.parseInt(fields[2]); } catch (NumberFormatException e) { continue; }
                if (port < 1 || port > 65535 || !(packet.getAddress() instanceof Inet4Address)
                        || (!packet.getAddress().isSiteLocalAddress() && !packet.getAddress().isLinkLocalAddress())) continue;
                return new ResolvedInvite(packet.getAddress(), port);
            }
        }
        throw new IOException("Kode LAN tidak ditemukan. Pastikan kedua perangkat di Wi-Fi yang sama dan host masih aktif.");
    }

    private static InetAddress[] getBroadcastAddresses() throws SocketException {
        java.util.LinkedHashSet<InetAddress> found = new java.util.LinkedHashSet<>();
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        while (interfaces != null && interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            if (!network.isUp() || network.isLoopback()) continue;
            for (InterfaceAddress item : network.getInterfaceAddresses()) {
                InetAddress broadcast = item.getBroadcast();
                if (item.getAddress() instanceof Inet4Address && broadcast != null) found.add(broadcast);
            }
        }
        return found.toArray(new InetAddress[0]);
    }

    private static void validatePort(int port) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port Minecraft harus 1–65535.");
    }

    static final class ResolvedInvite {
        final InetAddress address;
        final int port;
        ResolvedInvite(InetAddress address, int port) { this.address = address; this.port = port; }
        String addressText() { return address.getHostAddress(); }
    }

    static final class Host implements Closeable {
        private final DatagramSocket socket;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final Thread thread;

        Host(String code, int gamePort) throws IOException {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new java.net.InetSocketAddress(DISCOVERY_PORT));
            thread = new Thread(() -> receive(code, gamePort), "axis-lan-invite-host");
            thread.setDaemon(true);
            thread.start();
        }

        private void receive(String code, int gamePort) {
            byte[] buffer = new byte[256];
            while (running.get()) {
                DatagramPacket request = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(request);
                    String value = new String(request.getData(), request.getOffset(), request.getLength(),
                            java.nio.charset.StandardCharsets.US_ASCII);
                    if (!(REQUEST_PREFIX + code).equals(value)) continue;
                    byte[] response = (RESPONSE_PREFIX + code + "|" + gamePort)
                            .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                    socket.send(new DatagramPacket(response, response.length, request.getAddress(), request.getPort()));
                } catch (SocketException e) {
                    if (running.get()) close();
                } catch (IOException ignored) {
                    // A malformed or unreachable peer must not stop the host beacon.
                }
            }
        }

        @Override public void close() {
            if (!running.getAndSet(false)) return;
            socket.close();
            thread.interrupt();
        }
    }
}
