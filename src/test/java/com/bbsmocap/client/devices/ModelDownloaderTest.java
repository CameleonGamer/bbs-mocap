package com.bbsmocap.client.devices;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ModelDownloaderTest {
    @TempDir Path dir;

    private void download(int announced, int sent, Path target) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                try (Socket s = server.accept()) {
                    s.getInputStream().read(new byte[4096]);
                    s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + announced + "\r\nConnection: close\r\n\r\n").getBytes());
                    s.getOutputStream().write(new byte[sent]);
                    s.getOutputStream().flush();
                } catch (Exception ignored) {}
            });
            t.setDaemon(true);
            t.start();
            var m = ModelDownloader.class.getDeclaredMethod("downloadFile", String.class, Path.class, ModelDownloader.ProgressListener.class);
            m.setAccessible(true);
            m.invoke(null, "http://127.0.0.1:" + server.getLocalPort() + "/m.onnx", target, null);
        }
    }

    @Test
    void truncatedDownloadIsNotInstalled() {
        Path target = dir.resolve("m.onnx");
        assertThrows(Exception.class, () -> download(100_000, 40_000, target));
        assertFalse(Files.exists(target));
        assertEquals(0, dir.toFile().list().length, "no temporary file left");
    }

    @Test
    void completeDownloadIsInstalled() throws Exception {
        Path target = dir.resolve("m.onnx");
        download(100_000, 100_000, target);
        assertEquals(100_000, Files.size(target));
    }
}
