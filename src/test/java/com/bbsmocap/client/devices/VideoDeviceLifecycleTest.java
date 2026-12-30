package com.bbsmocap.client.devices;

import com.bbsmocap.client.vision.FloorDetector;
import com.bbsmocap.client.vision.PoseEstimator;
import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.MocapDevice.DeviceStatus;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.videoio.VideoWriter;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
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
        return write(name, fps, frames, 64);
    }

    private static String write(String name, double fps, int frames, int width) {
        String path = dir.resolve(name).toString();
        VideoWriter writer = new VideoWriter(path, VideoWriter.fourcc('M', 'J', 'P', 'G'), fps, new Size(width, 48));
        assertTrue(writer.isOpened());
        Mat frame = new Mat(48, width, CvType.CV_8UC3, new Scalar(90, 90, 90));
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

        Device(String path) { this.config.set("video_path", path); this.config.set("loop", false); this.environmentCaptured = true; }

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

    /** Note les images reçues (par largeur) et les remises à zéro. */
    private static class SpyEstimator implements PoseEstimator {
        final List<String> events = new CopyOnWriteArrayList<>();

        @Override public boolean estimate(Mat frame, Mat mask, short[] depth, int depthW, int depthH,
                                          FloorDetector floor, MocapPose out, float[] stats) {
            this.events.add("frame " + frame.cols());
            return false;
        }
        @Override public void resetTracking() { this.events.add("reset"); }
        @Override public String getEngineDisplayName() { return "spy"; }
        @Override public void close() {}
    }

    @Test
    void anotherVideoStartsWithFreshTrackingButLoopingDoesNot() throws Exception {
        Device device = new Device(write("first.avi", 30, 8));
        SpyEstimator spy = new SpyEstimator();
        device.estimator = spy;
        device.setLooping(true);
        device.connect();
        await(() -> spy.events.size() > 20, "two loops");
        assertFalse(spy.events.contains("reset"), "looping must keep the reference");

        FloorDetector floor = device.calibration.getFloorDetector();
        Vector3f hip = new Vector3f(0, 0.9f, 0);
        floor.updateAndComputeGroundedPelvisY(hip, new Vector3f(), 0.9f, true, 2, 240, 480);
        assertTrue(floor.hasVerticalBaseline());

        device.setVideoPath(write("second.avi", 30, 60, 80));
        await(() -> spy.events.contains("frame 80"), "second video");
        int reset = spy.events.indexOf("reset");
        assertTrue(reset > spy.events.lastIndexOf("frame 64"), "reset after the last old frame: " + spy.events);
        assertTrue(reset < spy.events.indexOf("frame 80"), "reset before the first new frame: " + spy.events);
        assertFalse(floor.hasVerticalBaseline());
        device.disconnect();
    }

    /** Téléphone tourné pendant la capture : les positions en pixels de l'ancien format ne valent plus rien. */
    @Test
    void aNewFrameSizeStartsWithFreshTracking() throws Exception {
        Device device = new Device(video);
        SpyEstimator spy = new SpyEstimator();
        device.estimator = spy;
        device.config.set("capture_fps", 60);
        for (int[] size : new int[][] {{64, 48}, {64, 48}, {48, 64}, {48, 64}}) {
            Thread.sleep(20); // au-delà de la limite de cadence
            device.processPreparedFrame(new Mat(size[1], size[0], CvType.CV_8UC3, new Scalar(90, 90, 90)), null, 0, 0, false);
        }
        assertEquals(List.of("frame 64", "frame 64", "reset", "frame 48", "frame 48"), spy.events);
    }
}
