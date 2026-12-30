package com.bbsmocap.client.devices;

import com.bbsmocap.common.devices.MocapDevice.DeviceStatus;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.videoio.VideoWriter;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class VideoDeviceLifecycleTest {
    @TempDir static Path dir;
    private static String video;

    @BeforeAll static void createVideo() {
        OpenCVNativeLoader.load();
        video = write("clip.avi", 30, 30);
    }

    private static String write(String name, double fps, int frames) {
        String path = dir.resolve(name).toString();
        VideoWriter writer = new VideoWriter(path, VideoWriter.fourcc('M', 'J', 'P', 'G'), fps, new Size(64, 48));
        assertTrue(writer.isOpened());
        Mat frame = new Mat(48, 64, CvType.CV_8UC3, new Scalar(90, 90, 90));
        for (int i = 0; i < frames; i++) writer.write(frame);
        writer.release();
        return path;
    }

    private static void await(BooleanSupplier condition, String what) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (!condition.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < end, "timeout: " + what);
            Thread.sleep(5);
        }
    }

    private static class Device extends VideoFileMocapDevice {
        final AtomicInteger inits = new AtomicInteger();
        volatile CountDownLatch gate = new CountDownLatch(0);
        volatile Throwable failure;

        Device(String path) { this.config.set("video_path", path); this.config.set("loop", false); }

        @Override protected boolean initModels() {
            this.inits.incrementAndGet();
            try { this.gate.await(); } catch (InterruptedException ignored) {}
            if (this.failure instanceof Error e) throw e;
            return true;
        }
    }

    @Test
    void connectingTwiceStartsOneWorker() throws Exception {
        Device device = new Device(video);
        device.gate = new CountDownLatch(1);
        device.connect();
        await(() -> device.inits.get() == 1, "first init");
        device.connect();
        Thread.sleep(200);
        device.gate.countDown();
        assertEquals(1, device.inits.get());
        device.disconnect();
    }

    @Test
    void disconnectWhileLoadingIsImmediateAndFinal() throws Exception {
        Device device = new Device(video);
        device.gate = new CountDownLatch(1);
        device.connect();
        await(() -> device.inits.get() == 1, "init");
        long start = System.nanoTime();
        device.disconnect();
        long ms = (System.nanoTime() - start) / 1_000_000;
        device.gate.countDown();
        Thread.sleep(300);
        assertEquals(DeviceStatus.DISCONNECTED, device.getStatus());
        assertTrue(ms < 500, "render thread blocked for " + ms + " ms");
    }

    @Test
    void failureAfterDisconnectIsIgnored() throws Exception {
        Device device = new Device(video);
        device.gate = new CountDownLatch(1);
        device.failure = new UnsatisfiedLinkError("late");
        device.connect();
        await(() -> device.inits.get() == 1, "init");
        device.disconnect();
        device.gate.countDown();
        device.awaitWorkerEnd(3000);
        assertFalse(device.isWorkerAlive());
        assertEquals(DeviceStatus.DISCONNECTED, device.getStatus());
    }

    @Test
    void reconnectAfterSlowDisconnectStreams() throws Exception {
        Device device = new Device(video);
        device.gate = new CountDownLatch(1);
        device.connect();
        await(() -> device.inits.get() == 1, "init");
        device.disconnect();
        device.connect();
        device.gate.countDown();
        await(device::isStreaming, "streaming");
        assertEquals(2, device.inits.get());
        device.disconnect();
        assertEquals(DeviceStatus.DISCONNECTED, device.getStatus());
    }

    @Test
    void nativeErrorIsReportedAsDeviceError() throws Exception {
        Device device = new Device(video);
        device.failure = new UnsatisfiedLinkError("missing library");
        device.connect();
        await(() -> device.getStatus() == DeviceStatus.ERROR, "error status");
        assertTrue(String.valueOf(device.getErrorMessage()).contains("missing library"));
    }

    @Test
    void invalidPathIsAnErrorNotAnException() {
        Device device = new Device("bad\0path.mp4");
        assertFalse(assertDoesNotThrow(device::connect));
        assertEquals(DeviceStatus.ERROR, device.getStatus());
    }

    @Test
    void restartAfterTheEndPlaysAgain() throws Exception {
        Device device = new Device(write("short.avi", 30, 6));
        device.connect();
        await(device::isPaused, "end of video");
        device.restart();
        await(() -> !device.isPaused(), "playing again");
        device.disconnect();
    }

    @Test
    void highFrameRateVideoPlaysInRealTime() throws Exception {
        Device device = new Device(write("fast.avi", 120, 240));
        device.connect();
        await(device::isStreaming, "streaming");
        long start = System.currentTimeMillis();
        await(device::isPaused, "end");
        long ms = System.currentTimeMillis() - start;
        device.disconnect();
        assertTrue(ms > 1500 && ms < 2600, "2 s video took " + ms + " ms");
    }

    @Test
    void typingAPathKeepsTheCurrentVideoPlaying() throws Exception {
        Device device = new Device(write("typing.avi", 30, 15));
        String next = write("typed.avi", 30, 90);
        device.setLooping(true);
        device.connect();
        await(device::isStreaming, "streaming");
        // Texte partiel gardé plus longtemps que la vidéo (0,5 s) : la boucle doit aussi survivre
        for (String typed : new String[] {"", "/", next.substring(0, next.length() - 3)}) {
            device.setVideoPath(typed);
            assertEquals(typed, device.getVideoPath());
            Thread.sleep(300);
            assertTrue(device.isStreaming(), "typed: " + typed + " -> " + device.getStatus());
        }
        assertEquals(500, device.getDurationMs(), 40);
        device.setVideoPath(next);
        await(() -> device.getDurationMs() > 2500, "new video");
        assertTrue(device.isStreaming());
        device.disconnect();
    }
}
