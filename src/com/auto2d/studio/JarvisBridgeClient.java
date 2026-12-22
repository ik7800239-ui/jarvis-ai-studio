package com.auto2d.studio;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLSocketFactory;

/**
 * Lightweight RFC 6455 WebSocket client with zero third-party dependencies linking Jarvis APK to Termux.
 */
public class JarvisBridgeClient {

    public interface Listener {
        void onConnected();
        void onMessage(String text);
        void onDisconnected(String reason);
    }

    private final Listener listener;
    private final boolean autoReconnect;
    private final SecureRandom random = new SecureRandom();
    private final ExecutorService writeExecutor = Executors.newSingleThreadExecutor();
    private volatile boolean running = false;
    private volatile boolean connected = false;
    private volatile String serverUrl;
    private volatile long retryDelayMs = 3000L;
    private Socket socket;
    private OutputStream outStream;
    private Thread readThread;

    public JarvisBridgeClient(String serverUrl, Listener listener) {
        this(serverUrl, true, listener);
    }

    public JarvisBridgeClient(String serverUrl, boolean autoReconnect, Listener listener) {
        this.serverUrl = serverUrl;
        this.autoReconnect = autoReconnect;
        this.listener = listener;
    }

    public boolean isConnected() {
        return connected;
    }

    public void setServerUrl(String newUrl) {
        this.serverUrl = newUrl;
        this.retryDelayMs = 3000L;
        reconnect();
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        retryDelayMs = 3000L;
        readThread = new Thread(this::connectionLoop, "JarvisWsThread");
        readThread.start();
    }

    public synchronized void stop() {
        running = false;
        closeSocket();
        if (readThread != null) {
            readThread.interrupt();
        }
        if (!autoReconnect) {
            writeExecutor.shutdownNow();
        }
    }

    public void reconnect() {
        retryDelayMs = 3000L;
        closeSocket();
        if (readThread != null) {
            readThread.interrupt();
        }
    }

    public void sendPing() {
        if (!connected || writeExecutor.isShutdown()) return;
        try {
            writeExecutor.execute(() -> {
                try {
                    sendFrame(0x9, new byte[0]);
                } catch (IOException e) {
                    closeSocket();
                }
            });
        } catch (Exception ignored) {}
    }

    public void sendText(final String text) {
        if (!connected || text == null || writeExecutor.isShutdown()) return;
        try {
            writeExecutor.execute(() -> {
                try {
                    sendFrame(0x1, text.getBytes(StandardCharsets.UTF_8));
                } catch (IOException e) {
                    closeSocket();
                }
            });
        } catch (Exception ignored) {}
    }

    private void connectionLoop() {
        while (running) {
            boolean notifiedDisconnect = false;
            try {
                String closeReason = connectAndRead();
                if (closeReason != null && (connected || !autoReconnect)) {
                    connected = false;
                    notifiedDisconnect = true;
                    listener.onDisconnected(closeReason);
                }
            } catch (Exception e) {
                if (connected || !autoReconnect) {
                    connected = false;
                    notifiedDisconnect = true;
                    listener.onDisconnected(e.getMessage() != null ? e.getMessage() : "Disconnected");
                }
            }
            if (!notifiedDisconnect && connected) {
                connected = false;
                listener.onDisconnected("Closed");
            }
            closeSocket();
            if (!running || !autoReconnect) {
                running = false;
                break;
            }
            try {
                Thread.sleep(retryDelayMs);
                boolean isLocal = serverUrl != null && (serverUrl.contains("127.0.0.1") || serverUrl.contains("localhost"));
                retryDelayMs = Math.min(isLocal ? 6000L : 25000L, retryDelayMs * 2L);
            } catch (InterruptedException ignored) {
                if (!running) break;
            }
        }
    }

    private String connectAndRead() throws Exception {
        URI uri = URI.create(serverUrl.trim());
        boolean useSsl = "wss".equalsIgnoreCase(uri.getScheme());
        String host = uri.getHost();
        int explicitPort = uri.getPort();
        int port = explicitPort > 0 ? explicitPort : (useSsl ? 443 : 80);
        String path = (uri.getRawPath() == null || uri.getRawPath().isEmpty()) ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();

        Socket plain = new Socket();
        plain.setKeepAlive(true);
        plain.connect(new InetSocketAddress(host, port), 9000);
        plain.setSoTimeout(12000);
        if (useSsl) {
            javax.net.ssl.SSLSocket ssl = (javax.net.ssl.SSLSocket)
                ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, port, true);
            ssl.setUseClientMode(true);
            ssl.setSoTimeout(12000);
            ssl.startHandshake();
            socket = ssl;
        } else {
            socket = plain;
        }
        socket.setTcpNoDelay(true);
        outStream = socket.getOutputStream();
        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));

        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String wsKey = Base64.getEncoder().encodeToString(nonce);

        String hostHeader = ((useSsl && port == 443) || (!useSsl && port == 80))
            ? host
            : (host + ":" + port);
        StringBuilder req = new StringBuilder();
        req.append("GET ").append(path).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(hostHeader).append("\r\n");
        req.append("Upgrade: websocket\r\n");
        req.append("Connection: Upgrade\r\n");
        req.append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n");
        req.append("Sec-WebSocket-Version: 13\r\n\r\n");
        outStream.write(req.toString().getBytes(StandardCharsets.UTF_8));
        outStream.flush();

        String statusLine = readHttpLine(in);
        if (statusLine == null || !statusLine.contains("101")) {
            throw new IOException("Handshake failed: " + statusLine);
        }

        String acceptExpected = computeAcceptKey(wsKey);
        boolean acceptOk = false;
        String line;
        while ((line = readHttpLine(in)) != null && !line.isEmpty()) {
            if (line.toLowerCase().startsWith("sec-websocket-accept:")) {
                String val = line.substring(line.indexOf(':') + 1).trim();
                acceptOk = acceptExpected.equals(val);
            }
        }
        if (!acceptOk) {
            throw new IOException("Invalid Sec-WebSocket-Accept header");
        }
        try {
            socket.setSoTimeout(autoReconnect ? 0 : 48000);
        } catch (Exception ignored) {}

        connected = true;
        retryDelayMs = 3000L;
        listener.onConnected();

        ByteArrayOutputStream fragmentBuffer = new ByteArrayOutputStream();
        while (running && connected) {
            int b1 = in.readUnsignedByte();
            int b2 = in.readUnsignedByte();
            boolean fin = (b1 & 0x80) != 0;
            int opcode = b1 & 0x0F;
            boolean masked = (b2 & 0x80) != 0;
            long len = b2 & 0x7F;

            if (len == 126) len = in.readUnsignedShort();
            else if (len == 127) len = in.readLong();
            if (len < 0 || len > 8 * 1024 * 1024) throw new IOException("Invalid frame length: " + len);

            byte[] maskKey = null;
            if (masked) {
                maskKey = new byte[4];
                in.readFully(maskKey);
            }

            byte[] payload = new byte[(int) len];
            if (len > 0) in.readFully(payload);
            if (masked && maskKey != null) {
                for (int i = 0; i < payload.length; i++) payload[i] ^= maskKey[i % 4];
            }

            if (opcode == 0x8) {
                int code = (payload.length >= 2) ? (((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF)) : 1000;
                String reason = (payload.length > 2) ? new String(payload, 2, payload.length - 2, StandardCharsets.UTF_8) : "Closed";
                return "WS " + code + ": " + reason;
            }
            else if (opcode == 0x9) sendFrame(0xA, payload);
            else if (opcode == 0xA) {
                // Keepalive Pong acknowledged cleanly
            }
            else if (opcode == 0x1 || opcode == 0x2 || opcode == 0x0) {
                fragmentBuffer.write(payload);
                if (fin) {
                    String message = fragmentBuffer.toString(StandardCharsets.UTF_8);
                    fragmentBuffer.reset();
                    listener.onMessage(message);
                }
            }
        }
        return null;
    }

    private synchronized void sendFrame(int opcode, byte[] data) throws IOException {
        if (outStream == null) return;
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(0x80 | (opcode & 0x0F));

        int len = data.length;
        if (len <= 125) {
            frame.write(0x80 | len);
        } else if (len <= 65535) {
            frame.write(0x80 | 126);
            frame.write((len >> 8) & 0xFF);
            frame.write(len & 0xFF);
        } else {
            frame.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) frame.write((int) ((len >> (8 * i)) & 0xFF));
        }

        byte[] mask = new byte[4];
        random.nextBytes(mask);
        frame.write(mask);

        byte[] maskedData = new byte[len];
        for (int i = 0; i < len; i++) maskedData[i] = (byte) (data[i] ^ mask[i % 4]);
        frame.write(maskedData);

        outStream.write(frame.toByteArray());
        outStream.flush();
    }

    private String readHttpLine(DataInputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int prev = -1;
        int cur;
        while ((cur = in.read()) != -1) {
            if (cur == '\n') {
                byte[] bytes = buf.toByteArray();
                int end = (prev == '\r' && bytes.length > 0) ? bytes.length - 1 : bytes.length;
                return new String(bytes, 0, end, StandardCharsets.UTF_8);
            }
            buf.write(cur);
            prev = cur;
        }
        return null;
    }

    private String computeAcceptKey(String key) throws Exception {
        String combined = key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        return Base64.getEncoder().encodeToString(sha1.digest(combined.getBytes(StandardCharsets.UTF_8)));
    }

    private synchronized void closeSocket() {
        connected = false;
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) {}
            socket = null;
            outStream = null;
        }
    }
}
