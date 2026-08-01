package com.bbsmocap.client.network;

import com.bbsmocap.client.devices.SmartphoneMocapDevice;
import com.bbsmocap.common.BBSMocapAddon;
import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.data.DataParser;
import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.data.types.MapType;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Embedded single-port HTTPS + HTTP-redirect + RFC 6455 WebSocket LAN server
 * allowing smartphones to stream camera frames and receive remote lens/zoom/facing
 * commands without installing a separate native app.
 */
public class SmartphoneLanServer {

    private static final String WS_MAGIC = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final SmartphoneLanServer INSTANCE = new SmartphoneLanServer();

    private final AtomicInteger sessionCounter = new AtomicInteger(1);

    private volatile boolean running;
    private volatile String lastError = "";
    private Thread acceptThread;
    private ServerSocket serverSocket;
    private SSLContext sslContext;
    private InetAddress lanAddress;
    private int port;
    private boolean[][] qrMatrix;

    private SmartphoneLanServer() {}

    public static SmartphoneLanServer getInstance() {
        return INSTANCE;
    }

    public synchronized void start() {
        if (this.running) {
            return;
        }

        this.lanAddress = resolveLanAddress();
        this.port = BBSMocapAddon.getSmartphonePort();

        try {
            this.lastError = "";
            this.sslContext = SelfSignedCertGenerator.createSslContext(this.lanAddress);
            this.serverSocket = new ServerSocket(this.port);
            this.running = true;
            this.qrMatrix = QrCodeGenerator.encode(this.getLanUrl());

            this.acceptThread = new Thread(this::acceptLoop, "bbsmocap-lan-server");
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();
        } catch (Exception e) {
            e.printStackTrace();
            this.lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            this.running = false;
        }
    }

    public synchronized void stop() {
        this.running = false;
        if (this.serverSocket != null) {
            try {
                this.serverSocket.close();
            } catch (IOException ignored) {}
            this.serverSocket = null;
        }
    }

    public boolean isRunning() {
        return this.running;
    }

    public String getLastError() {
        return this.lastError;
    }

    public String getLanUrl() {
        String ip = this.lanAddress != null ? this.lanAddress.getHostAddress() : "127.0.0.1";
        return "https://" + ip + ":" + this.port + "/";
    }

    public boolean[][] getQrMatrix() {
        if (this.qrMatrix == null) {
            try {
                this.qrMatrix = QrCodeGenerator.encode(this.getLanUrl());
            } catch (Exception ignored) {}
        }
        return this.qrMatrix;
    }

    private void acceptLoop() {
        while (this.running && this.serverSocket != null) {
            try {
                Socket raw = this.serverSocket.accept();
                Thread t = new Thread(() -> this.handleConnection(raw), "bbsmocap-lan-client");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                if (this.running) {
                    e.printStackTrace();
                }
            }
        }
    }

    private void handleConnection(Socket rawSocket) {
        try {
            rawSocket.setSoTimeout(30000);
            BufferedInputStream peekIn = new BufferedInputStream(rawSocket.getInputStream(), 8192);
            peekIn.mark(4);
            int firstByte = peekIn.read();
            if (firstByte < 0) {
                rawSocket.close();
                return;
            }
            peekIn.reset();

            // 0x16 = TLS ClientHello record; plain HTTP starts with ASCII method ('G', 'P', ...)
            if (firstByte == 0x16 && this.sslContext != null) {
                SSLSocket tls = (SSLSocket) this.sslContext.getSocketFactory()
                    .createSocket(rawSocket, peekIn, true);
                tls.setUseClientMode(false);
                tls.startHandshake();
                this.serveHttpOrWebSocket(tls, new BufferedInputStream(tls.getInputStream(), 8192), tls.getOutputStream());
            } else {
                // Plain HTTP request -> redirect immediately to HTTPS so getUserMedia() works
                String url = this.getLanUrl();
                String resp = "HTTP/1.1 302 Found\r\nLocation: " + url + "\r\nConnection: close\r\nContent-Length: 0\r\n\r\n";
                rawSocket.getOutputStream().write(resp.getBytes(StandardCharsets.US_ASCII));
                rawSocket.getOutputStream().flush();
                rawSocket.close();
            }
        } catch (Exception ignored) {
            try {
                rawSocket.close();
            } catch (IOException ignored2) {}
        }
    }

    private void serveHttpOrWebSocket(Socket socket, BufferedInputStream in, OutputStream out) throws Exception {
        String requestLine = readLine(in);
        if (requestLine == null || requestLine.isEmpty()) {
            socket.close();
            return;
        }

        String path = "/";
        String[] parts = requestLine.split(" ");
        if (parts.length >= 2) {
            path = parts[1];
        }

        String wsKey = null;
        boolean upgradeWs = false;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String name = line.substring(0, colon).trim().toLowerCase();
                String val = line.substring(colon + 1).trim();
                if ("sec-websocket-key".equals(name)) {
                    wsKey = val;
                } else if ("upgrade".equals(name) && val.toLowerCase().contains("websocket")) {
                    upgradeWs = true;
                }
            }
        }

        if (upgradeWs && wsKey != null && path.startsWith("/ws")) {
            this.handleWebSocket(socket, in, out, wsKey);
            return;
        }

        byte[] html = loadMobileWebApp();
        String headers = "HTTP/1.1 200 OK\r\n"
            + "Content-Type: text/html; charset=utf-8\r\n"
            + "Cache-Control: no-store\r\n"
            + "Content-Length: " + html.length + "\r\n"
            + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(html);
        out.flush();
        socket.close();
    }

    private void handleWebSocket(Socket socket, InputStream in, OutputStream out, String wsKey) throws Exception {
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        byte[] digest = sha1.digest((wsKey + WS_MAGIC).getBytes(StandardCharsets.US_ASCII));
        String accept = Base64.getEncoder().encodeToString(digest);

        String handshake = "HTTP/1.1 101 Switching Protocols\r\n"
            + "Upgrade: websocket\r\n"
            + "Connection: Upgrade\r\n"
            + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
        out.write(handshake.getBytes(StandardCharsets.US_ASCII));
        out.flush();

        int num = this.sessionCounter.getAndIncrement();
        String deviceId = "smartphone_" + num;
        String remoteIp = socket.getInetAddress() != null ? socket.getInetAddress().getHostAddress() : "LAN";
        ClientSession session = new ClientSession(out);
        SmartphoneMocapDevice device = new SmartphoneMocapDevice(deviceId, "Smartphone (" + remoteIp + ")", session);

        MocapDeviceManager.getInstance().registerDevice(device);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(20000);

        DataInputStream din = new DataInputStream(in);
        java.io.ByteArrayOutputStream fragBuf = new java.io.ByteArrayOutputStream(65536);
        int fragOpcode = -1;
        try {
            while (this.running && !socket.isClosed()) {
                int b0 = din.read();
                if (b0 < 0) {
                    break;
                }
                int b1 = din.read();
                if (b1 < 0) {
                    break;
                }

                boolean fin = (b0 & 0x80) != 0;
                int opcode = b0 & 0x0F;
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7F;
                if (len == 126) {
                    len = din.readUnsignedShort();
                } else if (len == 127) {
                    len = din.readLong();
                }

                if (len < 0 || len > 8_000_000L) {
                    break;
                }

                byte[] maskKey = new byte[4];
                if (masked) {
                    din.readFully(maskKey);
                }

                byte[] payload = new byte[(int) len];
                din.readFully(payload);
                if (masked) {
                    for (int i = 0; i < payload.length; i++) {
                        payload[i] ^= maskKey[i & 3];
                    }
                }

                // Control frames (Close/Ping/Pong) may interleave fragmented data frames
                if (opcode == 0x8) { // Close
                    break;
                } else if (opcode == 0x9) { // Ping -> Pong
                    session.sendPong(payload);
                    continue;
                } else if (opcode == 0xA) { // Pong
                    continue;
                }

                // Reassemble RFC 6455 fragmented WebSocket messages (critical for HD JPEGs!)
                byte[] completePayload;
                int effectiveOpcode;
                if (opcode == 0x0) {
                    if (fragOpcode < 0) {
                        continue;
                    }
                    if (fragBuf.size() + payload.length > 8_000_000) {
                        fragBuf.reset();
                        fragOpcode = -1;
                        continue;
                    }
                    fragBuf.write(payload);
                    if (!fin) {
                        continue;
                    }
                    completePayload = fragBuf.toByteArray();
                    effectiveOpcode = fragOpcode;
                    fragBuf.reset();
                    fragOpcode = -1;
                } else if (!fin) {
                    fragOpcode = opcode;
                    fragBuf.reset();
                    fragBuf.write(payload);
                    continue;
                } else {
                    completePayload = payload;
                    effectiveOpcode = opcode;
                }

                if (effectiveOpcode == 0x1) { // Text JSON capabilities/heartbeat
                    String msg = new String(completePayload, StandardCharsets.UTF_8);
                    this.handlePhoneJson(device, msg);
                } else if (effectiveOpcode == 0x2) { // Binary JPEG frame
                    // Drop truncated/corrupt payloads missing JPEG SOI (FF D8) or EOI (FF D9)
                    if (completePayload.length >= 4
                        && (completePayload[0] & 0xFF) == 0xFF
                        && (completePayload[1] & 0xFF) == 0xD8
                        && (completePayload[completePayload.length - 2] & 0xFF) == 0xFF
                        && (completePayload[completePayload.length - 1] & 0xFF) == 0xD9) {
                        device.pushIncomingJpeg(completePayload);
                    }
                }
            }
        } catch (EOFException ignored) {
        } finally {
            MocapDeviceManager.getInstance().unregisterDevice(deviceId);
            try {
                socket.close();
            } catch (IOException ignored) {}
        }
    }

    private void handlePhoneJson(SmartphoneMocapDevice device, String json) {
        try {
            BaseType parsed = DataParser.parse(json);
            if (parsed == null || !parsed.isMap()) {
                return;
            }
            MapType map = parsed.asMap();
            String type = map.getString("type", "");
            if ("hello".equals(type) || "caps".equals(type)) {
                String label = map.getString("name", "Phone");
                float zoomMin = map.getFloat("zoomMin", 1.0f);
                float zoomMax = map.getFloat("zoomMax", 4.0f);
                float zoom = map.getFloat("zoom", 1.0f);
                String facing = map.getString("facing", "environment");
                boolean torch = map.getBool("torch", false);

                List<String> lensIds = new ArrayList<>();
                List<String> lensLabels = new ArrayList<>();
                ListType lenses = map.getList("lenses");
                if (lenses != null) {
                    for (BaseType item : lenses) {
                        if (item.isMap()) {
                            MapType lm = item.asMap();
                            lensIds.add(lm.getString("id", ""));
                            lensLabels.add(lm.getString("label", "Lens"));
                        }
                    }
                }
                device.updateReportedCapabilities(label, lensIds, lensLabels, zoomMin, zoomMax, zoom, facing, torch);
            }
        } catch (Exception ignored) {
        }
    }

    private static byte[] loadMobileWebApp() {
        try (InputStream is = SmartphoneLanServer.class.getResourceAsStream("/assets/bbsmocap/web/smartphone.html")) {
            if (is != null) {
                return is.readAllBytes();
            }
        } catch (IOException ignored) {}
        return "<html><body><h1>BBS Mocap WebApp missing</h1></body></html>".getBytes(StandardCharsets.UTF_8);
    }

    private static String readLine(BufferedInputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                buf.write(b);
            }
        }
        if (b == -1 && buf.size() == 0) {
            return null;
        }
        return buf.toString(StandardCharsets.US_ASCII);
    }

    private static InetAddress resolveLanAddress() {
        try (DatagramSocket s = new DatagramSocket()) {
            s.connect(InetAddress.getByName("192.0.2.1"), 80);
            InetAddress local = s.getLocalAddress();
            if (local instanceof Inet4Address && !local.isLoopbackAddress()) {
                return local;
            }
        } catch (Exception ignored) {}

        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress()) {
                        return addr;
                    }
                }
            }
        } catch (Exception ignored) {}

        return InetAddress.getLoopbackAddress();
    }

    public static class ClientSession {
        private final OutputStream out;

        ClientSession(OutputStream out) {
            this.out = out;
        }

        public synchronized void sendCommand(String json) {
            try {
                sendFrame(0x1, json.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {}
        }

        synchronized void sendPong(byte[] payload) {
            try {
                sendFrame(0xA, payload);
            } catch (IOException ignored) {}
        }

        private void sendFrame(int opcode, byte[] payload) throws IOException {
            this.out.write(0x80 | opcode);
            int len = payload.length;
            if (len < 126) {
                this.out.write(len);
            } else if (len < 65536) {
                this.out.write(126);
                this.out.write((len >>> 8) & 0xFF);
                this.out.write(len & 0xFF);
            } else {
                this.out.write(127);
                for (int i = 7; i >= 0; i--) {
                    this.out.write((len >>> (i * 8)) & 0xFF);
                }
            }
            this.out.write(payload);
            this.out.flush();
        }
    }
}
