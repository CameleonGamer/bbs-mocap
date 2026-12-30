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
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Embedded single-port HTTPS + HTTP-redirect + RFC 6455 WebSocket LAN server
 * allowing smartphones to stream camera frames and receive remote lens/zoom/facing
 * commands without installing a separate native app.
 */
public class SmartphoneLanServer {

    private static final String WS_MAGIC = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final SmartphoneLanServer INSTANCE = new SmartphoneLanServer();

    private static final int MAX_CONNECTIONS = 32;
    private static final int MAX_LINE_LENGTH = 8192;
    private static final int MAX_HEADERS = 100;
    private static final int MAX_LENSES = 16;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final long PING_INTERVAL_MS = 5000L;

    private static final String COOKIE = "bbsmocap";

    /** Pairing secret, new at each game start and only shown in the QR code URL. */
    private final String pairingToken = createToken();
    private final AtomicInteger sessionCounter = new AtomicInteger(1);
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();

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

            ServerSocket server = this.serverSocket;
            this.acceptThread = new Thread(() -> this.acceptLoop(server), "bbsmocap-lan-server");
            this.acceptThread.setDaemon(true);
            this.acceptThread.start();
        } catch (Exception e) {
            e.printStackTrace();
            this.lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            this.stop();
        }
    }

    public synchronized void stop() {
        this.running = false;
        this.qrMatrix = null;
        if (this.serverSocket != null) {
            try {
                this.serverSocket.close();
            } catch (IOException ignored) {}
            this.serverSocket = null;
        }
        for (Socket client : this.clients) {
            closeQuietly(client);
        }
    }

    public boolean isRunning() {
        return this.running;
    }

    public String getLastError() {
        return this.lastError;
    }

    private static String createToken() {
        // No look-alike characters, as the URL may be typed by hand; 12 characters = 59 bits
        String alphabet = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder token = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            token.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return token.toString();
    }

    private boolean isPairingToken(String candidate) {
        return candidate != null && MessageDigest.isEqual(
            candidate.getBytes(StandardCharsets.UTF_8), this.pairingToken.getBytes(StandardCharsets.UTF_8)
        );
    }

    /** Value of a "name=value" entry in a query string or a Cookie header. */
    private static String findValue(String entries, String separator, String name) {
        for (String entry : entries.split(separator)) {
            String trimmed = entry.trim();
            if (trimmed.startsWith(name + "=")) {
                return trimmed.substring(name.length() + 1);
            }
        }
        return null;
    }

    private static void sendForbidden(Socket socket, OutputStream out, boolean french) throws IOException {
        byte[] body = (french
            ? "Scannez le QR code affiché dans BBS Mocap pour connecter ce téléphone."
            : "Scan the QR code shown in BBS Mocap to connect this phone.").getBytes(StandardCharsets.UTF_8);
        out.write(("HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: "
            + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
        socket.close();
    }

    /** Pairing URL for the QR code: it contains the secret token. */
    public String getLanUrl() {
        return this.getBaseUrl() + "?t=" + this.pairingToken;
    }

    private String getBaseUrl() {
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

    private void acceptLoop(ServerSocket server) {
        while (!server.isClosed()) {
            try {
                Socket raw = server.accept();
                if (this.clients.size() >= MAX_CONNECTIONS) {
                    closeQuietly(raw);
                    continue;
                }
                this.clients.add(raw);
                if (server.isClosed()) {
                    // stop() may have closed the known clients just before this one was added
                    closeQuietly(raw);
                }
                Thread t = new Thread(() -> {
                    try {
                        this.handleConnection(raw);
                    } finally {
                        closeQuietly(raw);
                        this.clients.remove(raw);
                    }
                }, "bbsmocap-lan-client");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                if (!server.isClosed()) {
                    e.printStackTrace();
                    try {
                        Thread.sleep(200L);
                    } catch (InterruptedException interrupted) {
                        return;
                    }
                }
            }
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {}
    }

    private void handleConnection(Socket rawSocket) {
        try {
            rawSocket.setSoTimeout(10000);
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
                // (without the token, which a plain HTTP visitor has not proven to know)
                String url = this.getBaseUrl();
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
        String host = null;
        String origin = null;
        String cookies = "";
        boolean french = false;
        int headerCount = 0;
        boolean upgradeWs = false;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            if (++headerCount > MAX_HEADERS) {
                throw new IOException("Too many headers");
            }
            int colon = line.indexOf(':');
            if (colon > 0) {
                String name = line.substring(0, colon).trim().toLowerCase();
                String val = line.substring(colon + 1).trim();
                if ("sec-websocket-key".equals(name)) {
                    wsKey = val;
                } else if ("host".equals(name)) {
                    host = val;
                } else if ("origin".equals(name)) {
                    origin = val;
                } else if ("accept-language".equals(name)) {
                    // Browsers list the preferred language first
                    french = val.toLowerCase().startsWith("fr");
                } else if ("cookie".equals(name)) {
                    cookies = val;
                } else if ("upgrade".equals(name) && val.toLowerCase().contains("websocket")) {
                    upgradeWs = true;
                }
            }
        }

        // The cookie set with the page covers a WebSocket opened without the token in its URL
        int query = path.indexOf('?');
        if (!this.isPairingToken(query < 0 ? null : findValue(path.substring(query + 1), "&", "t"))
            && !this.isPairingToken(findValue(cookies, ";", COOKIE))) {
            sendForbidden(socket, out, french);
            return;
        }

        if (upgradeWs && wsKey != null && path.startsWith("/ws")) {
            // Browsers always send Origin: another website must not drive this server
            if (origin != null && !origin.equalsIgnoreCase("https://" + host)) {
                sendForbidden(socket, out, french);
                return;
            }
            this.handleWebSocket(socket, in, out, wsKey);
            return;
        }

        byte[] html = loadMobileWebApp();
        String headers = "HTTP/1.1 200 OK\r\n"
            + "Content-Type: text/html; charset=utf-8\r\n"
            + "Cache-Control: no-store\r\n"
            + "Referrer-Policy: no-referrer\r\n"
            + "Set-Cookie: " + COOKIE + "=" + this.pairingToken + "; Secure; HttpOnly; SameSite=Strict; Path=/\r\n"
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

        socket.setTcpNoDelay(true);
        // An idle phone answers our pings, so silence means that it is really gone
        socket.setSoTimeout(READ_TIMEOUT_MS);

        DataInputStream din = new DataInputStream(in);
        java.io.ByteArrayOutputStream fragBuf = new java.io.ByteArrayOutputStream(65536);
        int fragOpcode = -1;
        try {
            MocapDeviceManager.getInstance().registerDevice(device);
            session.start(deviceId);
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
            session.close();
            closeQuietly(socket);
            MocapDeviceManager.getInstance().unregisterDevice(deviceId);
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
                String label = cleanText(map.getString("name", "Phone"), 48);
                float zoomMin = cleanZoom(map.getFloat("zoomMin", 1.0f), 0.1f, 1.0f);
                float zoomMax = cleanZoom(map.getFloat("zoomMax", 4.0f), zoomMin, zoomMin);
                float zoom = Math.min(zoomMax, cleanZoom(map.getFloat("zoom", 1.0f), zoomMin, zoomMin));
                String facing = "user".equals(map.getString("facing", "")) ? "user" : "environment";
                boolean torch = map.getBool("torch", false);

                List<String> lensIds = new ArrayList<>();
                List<String> lensLabels = new ArrayList<>();
                ListType lenses = map.getList("lenses");
                if (lenses != null) {
                    for (BaseType item : lenses) {
                        if (item.isMap() && lensIds.size() < MAX_LENSES) {
                            MapType lm = item.asMap();
                            lensIds.add(cleanText(lm.getString("id", ""), 256));
                            lensLabels.add(cleanText(lm.getString("label", "Lens"), 48));
                        }
                    }
                }
                device.updateReportedCapabilities(label, lensIds, lensLabels, zoomMin, zoomMax, zoom, facing, torch);
            }
        } catch (Exception ignored) {
        }
    }

    private static String cleanText(String value, int maxLength) {
        String clean = value.replaceAll("\\p{Cntrl}", "");
        return clean.length() > maxLength ? clean.substring(0, maxLength) : clean;
    }

    private static float cleanZoom(float value, float min, float fallback) {
        return Float.isFinite(value) ? Math.max(min, Math.min(100.0f, value)) : fallback;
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
                if (buf.size() >= MAX_LINE_LENGTH) {
                    throw new IOException("Header line too long");
                }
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

    /**
     * Outgoing side of a phone connection. Commands come from the render thread, so they are only
     * queued here and written by a dedicated thread: a stalled phone must not freeze the game.
     */
    public static class ClientSession {
        private record Frame(int opcode, byte[] payload) {}

        private final OutputStream out;
        private final BlockingQueue<Frame> outgoing = new LinkedBlockingQueue<>(64);
        private volatile Thread writer;

        ClientSession(OutputStream out) {
            this.out = out;
        }

        void start(String name) {
            Thread thread = new Thread(this::writeLoop, "bbsmocap-lan-writer-" + name);
            thread.setDaemon(true);
            this.writer = thread;
            thread.start();
        }

        void close() {
            Thread thread = this.writer;
            if (thread != null) {
                thread.interrupt();
            }
        }

        public void sendCommand(String json) {
            this.outgoing.offer(new Frame(0x1, json.getBytes(StandardCharsets.UTF_8)));
        }

        void sendPong(byte[] payload) {
            this.outgoing.offer(new Frame(0xA, payload));
        }

        private void writeLoop() {
            long nextPing = System.currentTimeMillis() + PING_INTERVAL_MS;
            try {
                while (true) {
                    long wait = nextPing - System.currentTimeMillis();
                    Frame frame = wait > 0L ? this.outgoing.poll(wait, TimeUnit.MILLISECONDS) : null;
                    if (frame != null) {
                        this.sendFrame(frame.opcode(), frame.payload());
                    } else {
                        this.sendFrame(0x9, new byte[0]);
                        nextPing = System.currentTimeMillis() + PING_INTERVAL_MS;
                    }
                }
            } catch (InterruptedException | IOException ignored) {
                // Connection over: the reading thread cleans up
            }
        }

        private void sendFrame(int opcode, byte[] payload) throws IOException {
            // Assembled first: every write() on a TLS stream is a separate record
            ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 10);
            frame.write(0x80 | opcode);
            int len = payload.length;
            if (len < 126) {
                frame.write(len);
            } else if (len < 65536) {
                frame.write(126);
                frame.write((len >>> 8) & 0xFF);
                frame.write(len & 0xFF);
            } else {
                frame.write(127);
                for (int i = 7; i >= 0; i--) {
                    frame.write((len >>> (i * 8)) & 0xFF);
                }
            }
            frame.write(payload);
            this.out.write(frame.toByteArray());
            this.out.flush();
        }
    }
}
