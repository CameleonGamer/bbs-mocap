package com.bbsmocap.client.network;

import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import org.junit.jupiter.api.*;

import javax.net.ssl.*;
import java.io.*;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(value = 25, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class SmartphoneLanServerTest {

    private final SmartphoneLanServer server = SmartphoneLanServer.getInstance();
    private final List<Socket> sockets = new ArrayList<>();

    @BeforeEach void start() {
        this.server.start();
        assertTrue(this.server.isRunning(), this.server.getLastError());
    }

    @AfterEach void stop() throws Exception {
        for (Socket s : this.sockets) s.close();
        this.server.stop();
        long end = System.currentTimeMillis() + 3000;
        while (phone() != null && System.currentTimeMillis() < end) Thread.sleep(10);
    }

    private static MocapDevice phone() {
        return MocapDeviceManager.getInstance().getAllDevices().stream()
            .filter(d -> d.getCategory() == MocapDevice.DeviceCategory.SMARTPHONE_LAN).findFirst().orElse(null);
    }

    private static MocapDevice awaitPhone(boolean present) throws Exception {
        long end = System.currentTimeMillis() + 3000;
        while ((phone() != null) != present && System.currentTimeMillis() < end) Thread.sleep(10);
        assertEquals(present, phone() != null);
        return phone();
    }

    /** Le certificat est auto-signé par le serveur testé, en local : rien à vérifier côté client. */
    private SSLSocket tls() throws Exception {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[] {new X509ExtendedTrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String a) {}
            public void checkServerTrusted(X509Certificate[] c, String a) {}
            public void checkClientTrusted(X509Certificate[] c, String a, Socket s) {}
            public void checkServerTrusted(X509Certificate[] c, String a, Socket s) {}
            public void checkClientTrusted(X509Certificate[] c, String a, SSLEngine e) {}
            public void checkServerTrusted(X509Certificate[] c, String a, SSLEngine e) {}
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        }}, new SecureRandom());
        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket("127.0.0.1", URI.create(this.server.getLanUrl()).getPort());
        this.sockets.add(s);
        s.setSoTimeout(9000);
        s.startHandshake();
        return s;
    }

    private String upgrade(Socket s, String extraHeaders) throws Exception {
        int port = s.getPort();
        s.getOutputStream().write(("GET /ws HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n" + extraHeaders + "\r\n").getBytes());
        s.getOutputStream().flush();
        StringBuilder head = new StringBuilder();
        int b;
        while (head.indexOf("\r\n\r\n") < 0 && (b = s.getInputStream().read()) >= 0) head.append((char) b);
        return head.toString().split("\r\n")[0];
    }

    private static void sendText(Socket s, String text) throws IOException {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream f = new ByteArrayOutputStream();
        f.write(0x81);
        f.write(0x80 | 126);
        f.write(data.length >>> 8);
        f.write(data.length);
        f.write(new byte[4]);
        f.write(data);
        s.getOutputStream().write(f.toByteArray());
        s.getOutputStream().flush();
    }

    @Test void idlePhoneIsKeptAliveByPings() throws Exception {
        Socket s = tls();
        assertTrue(upgrade(s, "").contains("101"));
        assertEquals(0x89, s.getInputStream().read(), "ping frame");
    }

    @Test void stopClosesConnectedPhones() throws Exception {
        Socket s = tls();
        upgrade(s, "");
        awaitPhone(true);
        this.server.stop();
        s.setSoTimeout(3000);
        int read;
        try { read = s.getInputStream().read(); } catch (java.net.SocketTimeoutException e) { throw e; } catch (IOException e) { read = -1; }
        assertEquals(-1, read);
        awaitPhone(false);
    }

    @Test void restartFreesThePort() {
        this.server.stop();
        this.server.start();
        assertTrue(this.server.isRunning(), this.server.getLastError());
    }

    @Test void foreignWebsiteCannotOpenTheSocket() throws Exception {
        assertFalse(upgrade(tls(), "Origin: https://evil.example\r\n").contains("101"));
    }

    @Test void ownPageCanOpenTheSocket() throws Exception {
        Socket s = tls();
        assertTrue(upgrade(s, "Origin: https://127.0.0.1:" + s.getPort() + "\r\n").contains("101"));
    }

    @Test void endlessHeaderIsCutOff() throws Exception {
        Socket s = tls();
        byte[] chunk = new byte[16384];
        Arrays.fill(chunk, (byte) 'a');
        boolean closed = false;
        try {
            for (int i = 0; i < 64; i++) s.getOutputStream().write(chunk);
            s.setSoTimeout(1000);
            closed = s.getInputStream().read() < 0;
        } catch (java.net.SocketTimeoutException e) {
            // toujours ouvert : le serveur continue d'accumuler
        } catch (IOException e) {
            closed = true;
        }
        assertTrue(closed, "server keeps buffering the header");
    }

    @Test void connectionsAreLimited() throws Exception {
        List<Socket> open = new ArrayList<>();
        int port = URI.create(this.server.getLanUrl()).getPort();
        for (int i = 0; i < 80; i++) { Socket s = new Socket("127.0.0.1", port); open.add(s); this.sockets.add(s); }
        Thread.sleep(300);
        long threads = Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("bbsmocap-lan-client")).count();
        assertTrue(threads <= 32, threads + " client threads");
    }

    @Test void phoneValuesAreSanitized() throws Exception {
        Socket s = tls();
        upgrade(s, "");
        MocapDevice device = awaitPhone(true);
        StringBuilder lenses = new StringBuilder();
        for (int i = 0; i < 100; i++) lenses.append(i == 0 ? "" : ",").append("{\"id\":\"l").append(i).append("\",\"label\":\"x\"}");
        sendText(s, "{\"type\":\"caps\",\"name\":\"" + "N".repeat(5000) + "\",\"zoomMin\":9,\"zoomMax\":2,\"zoom\":-5,\"facing\":\"bad\",\"lenses\":[" + lenses + "]}");
        long end = System.currentTimeMillis() + 3000;
        while (!device.getDeviceName().contains("N") && System.currentTimeMillis() < end) Thread.sleep(10);
        assertTrue(device.getDeviceName().length() < 80, "name length " + device.getDeviceName().length());
        var c = device.getConfig();
        assertTrue(c.getFloat("zoom_min", 0) <= c.getFloat("zoom_max", 0), "zoom range");
        assertTrue(c.getFloat("zoom", -1) >= c.getFloat("zoom_min", 0), "zoom");
        assertTrue(c.getStringList("lens_ids").size() <= 16, "lens count");
        assertEquals("environment", c.getString("camera_facing", ""));
    }

    @Test void certificateIsAcceptableForIos() throws Exception {
        X509Certificate cert = (X509Certificate) tls().getSession().getPeerCertificates()[0];
        long days = (cert.getNotAfter().getTime() - cert.getNotBefore().getTime()) / 86_400_000L;
        assertTrue(days <= 825, days + " days");
        assertEquals(List.of("1.3.6.1.5.5.7.3.1"), cert.getExtendedKeyUsage());
        assertNotNull(cert.getSubjectAlternativeNames());
        cert.verify(cert.getPublicKey());
    }
}
