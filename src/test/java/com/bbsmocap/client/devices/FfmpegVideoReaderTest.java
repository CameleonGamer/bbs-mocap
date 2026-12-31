package com.bbsmocap.client.devices;

import com.bbsmocap.common.devices.MocapDevice.DeviceStatus;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencv.core.Core;
import org.opencv.core.Mat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class FfmpegVideoReaderTest {
    @TempDir static Path dir;

    @BeforeAll static void ffmpegIsInstalled() {
        OpenCVNativeLoader.load();
        try {
            new ProcessBuilder("ffmpeg", "-version").redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
        } catch (Exception e) {
            assumeTrue(false, "FFmpeg is not installed");
        }
    }

    private static String make(String name, String source, String... options) throws Exception {
        String path = dir.resolve(name).toString();
        List<String> cmd = new ArrayList<>(List.of("ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i", source));
        cmd.addAll(List.of(options));
        cmd.add(path);
        assertEquals(0, new ProcessBuilder(cmd).inheritIO().start().waitFor());
        return path;
    }

    private static int countFrames(VideoReader reader) {
        Mat frame = new Mat();
        int n = 0;
        while (reader.read(frame)) n++;
        return n;
    }

    @Test
    void readsMp4InColorAndRewinds() throws Exception {
        String path = make("video rouge.mp4", "color=red:s=320x240:r=25:d=2", "-pix_fmt", "yuv420p");
        try (VideoReader reader = new FfmpegVideoReader("ffmpeg", path)) {
            assertEquals(25, reader.getFps(), 0.01);
            assertEquals(50, reader.getFrameCount(), 1);
            Mat frame = new Mat();
            assertTrue(reader.read(frame));
            assertEquals(320, frame.cols());
            assertEquals(240, frame.rows());
            double[] bgr = Core.mean(frame).val;
            assertTrue(bgr[0] < 15 && bgr[1] < 15 && bgr[2] > 240, "BGR " + bgr[0] + " " + bgr[1] + " " + bgr[2]);
            assertTrue(reader.skip());
            assertEquals(2, reader.getPosition());
            assertEquals(48, countFrames(reader));
            reader.rewind();
            assertEquals(0, reader.getPosition());
            assertEquals(50, countFrames(reader));
        }
    }

    @Test
    void readsMkvMovAndFastOrOddVideos() throws Exception {
        for (String name : new String[] {"a.mkv", "a.mov"}) {
            try (VideoReader reader = new FfmpegVideoReader("ffmpeg", make(name, "testsrc=s=320x240:r=30:d=1"))) {
                assertEquals(30, countFrames(reader), name);
            }
        }
        String odd = make("odd.mkv", "testsrc=s=321x241:r=120:d=1", "-c:v", "ffv1");
        try (VideoReader reader = new FfmpegVideoReader("ffmpeg", odd)) {
            Mat frame = new Mat();
            assertTrue(reader.read(frame));
            assertEquals(320, frame.cols());
            assertEquals(60, reader.getFps(), 0.01);
            assertEquals(60, 1 + countFrames(reader), 1);
        }
    }

    @Test
    void failuresAreToldApart() throws Exception {
        Path text = Files.writeString(dir.resolve("text.mp4"), "not a video");
        var unreadable = assertThrows(java.io.IOException.class, () -> new FfmpegVideoReader("ffmpeg", text.toString()));
        assertFalse(unreadable instanceof FfmpegVideoReader.MissingException);
        assertThrows(FfmpegVideoReader.MissingException.class,
            () -> new FfmpegVideoReader(dir.resolve("no-ffmpeg").toString(), text.toString()));
    }

    private static VideoFileMocapDevice device(String path, String ffmpeg) {
        VideoFileMocapDevice device = new VideoFileMocapDevice() {
            @Override protected boolean initModels() { return true; }
            @Override protected String findFfmpeg() { return ffmpeg; }
        };
        device.setVideoPath(path);
        return device;
    }

    private static void awaitStatus(VideoFileMocapDevice device, DeviceStatus status) throws Exception {
        for (int i = 0; i < 1000 && device.getStatus() != status; i++) Thread.sleep(5);
        assertEquals(status, device.getStatus());
    }

    @Test
    void deviceLoopsAnMp4AndLeavesNoProcess() throws Exception {
        long before = ProcessHandle.current().children().count();
        VideoFileMocapDevice device = device(make("loop.mp4", "testsrc=s=320x240:r=30:d=0.5", "-pix_fmt", "yuv420p"), "ffmpeg");
        device.connect();
        awaitStatus(device, DeviceStatus.STREAMING);
        assertEquals(500, device.getDurationMs(), 40);
        Thread.sleep(1500);
        assertEquals(DeviceStatus.STREAMING, device.getStatus());
        device.disconnect();
        device.awaitWorkerEnd(3000);
        Thread.sleep(200);
        assertEquals(before, ProcessHandle.current().children().count());
    }

    @Test
    void missingFfmpegIsExplained() throws Exception {
        Path text = Files.writeString(dir.resolve("needs.mp4"), "x");
        VideoFileMocapDevice device = device(text.toString(), dir.resolve("no-ffmpeg").toString());
        device.connect();
        awaitStatus(device, DeviceStatus.ERROR);
    }
}
