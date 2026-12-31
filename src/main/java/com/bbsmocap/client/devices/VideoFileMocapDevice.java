package com.bbsmocap.client.devices;

import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.opencv.core.Mat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Offline Video-to-Mocap capture device reading local .mp4 / .mov / .avi / .mkv / .webm
 * files with OpenCV, or with the FFmpeg of BBS when OpenCV cannot, and running the exact same NVIDIA Maxine / BlazePose 3D
 * pipeline and FloorDetector as live cameras.
 */
public class VideoFileMocapDevice extends VideoCaptureDeviceBase {

    public static final String DEVICE_ID = "video_file_0";

    private volatile boolean paused;
    private volatile boolean ended;
    private volatile String playingPath = "";
    private boolean ffmpegMissing;
    private volatile boolean restartRequested;
    private volatile boolean reloadVideoRequested;
    private volatile long currentFrameIndex;
    private volatile long totalFrames;
    private volatile double videoFps = 30.0;
    private final AtomicBoolean pickerOpen = new AtomicBoolean(false);

    public VideoFileMocapDevice() {
        super(DEVICE_ID, "Video File (.mp4/.mkv)", DeviceCategory.VIDEO_FILE);
        this.config.set("video_path", "");
        this.config.set("loop", true);
        this.config.set("playback_speed", 1.0f);
    }

    public static void ensureRegistered() {
        MocapDeviceManager manager = MocapDeviceManager.getInstance();
        if (manager.getDevice(DEVICE_ID) == null) {
            manager.registerDevice(new VideoFileMocapDevice());
        }
    }

    public static Path getDefaultVideosDir() {
        try {
            return FabricLoader.getInstance().getConfigDir().resolve("bbsmocap").resolve("videos");
        } catch (Throwable ignored) {
            return Path.of("config", "bbsmocap", "videos");
        }
    }

    @Override
    public boolean requiresEnvironmentCapture() {
        return false;
    }

    public String getVideoPath() {
        return this.config.getString("video_path", "");
    }

    public void setVideoPath(String path) {
        String clean = path != null ? path.trim() : "";
        if (!clean.equals(this.getVideoPath())) {
            this.config.set("video_path", clean);
            // Called on every key press in the path field: keep playing until it names another file
            if (isExistingFile(clean) && !clean.equals(this.playingPath)) {
                this.reloadVideoRequested = true;
            }
        }
    }

    public boolean isPaused() {
        return this.paused;
    }

    public void setPaused(boolean paused) {
        this.paused = paused;
    }

    public void togglePaused() {
        this.paused = !this.paused;
    }

    public void restart() {
        this.restartRequested = true;
        if (this.ended) {
            this.paused = false;
        }
    }

    public boolean isLooping() {
        return this.config.getBoolean("loop", true);
    }

    public void setLooping(boolean loop) {
        this.config.set("loop", loop);
    }

    public float getPlaybackSpeed() {
        return Math.max(0.25f, Math.min(2.0f, this.config.getFloat("playback_speed", 1.0f)));
    }

    public void setPlaybackSpeed(float speed) {
        this.config.set("playback_speed", Math.max(0.25f, Math.min(2.0f, speed)));
    }

    public float getProgressRatio() {
        long total = this.totalFrames;
        return total > 0 ? Math.max(0.0f, Math.min(1.0f, (float) this.currentFrameIndex / (float) total)) : 0.0f;
    }

    public long getCurrentTimeMs() {
        double fps = Math.max(1.0, this.videoFps);
        return Math.round((this.currentFrameIndex / fps) * 1000.0);
    }

    public long getDurationMs() {
        double fps = Math.max(1.0, this.videoFps);
        return Math.round((this.totalFrames / fps) * 1000.0);
    }

    public boolean isPickerOpen() {
        return this.pickerOpen.get();
    }

    /**
     * Opens a native OS file picker asynchronously so GLFW/Swing UI never stalls.
     */
    public void browseVideoAsync() {
        if (!this.pickerOpen.compareAndSet(false, true)) {
            return;
        }
        Thread t = new Thread(() -> {
            try {
                Path defDir = getDefaultVideosDir();
                try {
                    Files.createDirectories(defDir);
                } catch (Exception ignored) {
                }
                String initial = this.getVideoPath();
                if (initial.isEmpty()) {
                    initial = defDir.toAbsolutePath().toString() + java.io.File.separator;
                }
                String chosen;
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    PointerBuffer filters = stack.mallocPointer(5);
                    filters.put(stack.UTF8("*.mp4"));
                    filters.put(stack.UTF8("*.mov"));
                    filters.put(stack.UTF8("*.avi"));
                    filters.put(stack.UTF8("*.mkv"));
                    filters.put(stack.UTF8("*.webm"));
                    filters.flip();
                    chosen = TinyFileDialogs.tinyfd_openFileDialog(
                        "Select Mocap Video",
                        initial,
                        filters,
                        "Video Files (*.mp4, *.mov, *.avi, *.mkv, *.webm)",
                        false
                    );
                }
                if (chosen != null && !chosen.isBlank()) {
                    this.setVideoPath(chosen);
                }
            } catch (Throwable ignored) {
            } finally {
                this.pickerOpen.set(false);
            }
        }, "bbsmocap-video-picker");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public boolean connect() {
        if (this.isConnected() || this.status == DeviceStatus.CONNECTING) {
            return true;
        }
        String pathStr = this.getVideoPath();
        if (!isExistingFile(pathStr)) {
            this.rejectConnectionWith("video_missing");
            return false;
        }

        this.environmentCaptured = true;
        this.environmentCapturing = false;
        this.environmentCaptureProgress = 1.0f;
        this.paused = false;
        this.reloadVideoRequested = false;
        this.restartRequested = false;
        this.ended = false;
        this.playingPath = "";
        return this.startWorker("bbsmocap-video-file", this::videoLoop);
    }

    @Override
    public void disconnect() {
        this.stopWorker();
        this.calibration.reset();
        this.environmentCaptured = false;
        this.paused = false;
    }

    private void videoLoop() {
        VideoReader capture = null;
        try {
            capture = openCurrentVideo();
            if (capture == null) {
                this.failUnreadable();
                return;
            }
            if (!this.initModels()) {
                return;
            }

            if (!this.beginStreaming()) {
                return;
            }
            Mat frame = new Mat();
            Mat heldFrame = new Mat();
            long nextFrameNs = 0L;

            while (this.isCurrentWorker()) {
                if (this.reloadVideoRequested) {
                    this.reloadVideoRequested = false;
                    capture.close();
                    String previousPath = this.playingPath;
                    capture = openCurrentVideo();
                    if (!this.playingPath.equals(previousPath)) {
                        this.resetTracking();
                    }
                    if (capture == null) {
                        this.failUnreadable();
                        break;
                    }
                    heldFrame.release();
                    if (this.ended) {
                        this.ended = false;
                        this.paused = false;
                    }
                    nextFrameNs = 0L;
                }

                // Resuming a finished video plays it again from the start
                if (this.restartRequested || (this.ended && !this.paused)) {
                    this.restartRequested = false;
                    this.ended = false;
                    nextFrameNs = 0L;
                    capture.rewind();
                    this.currentFrameIndex = 0L;
                }

                if (this.paused) {
                    if (!heldFrame.empty()) {
                        this.processFrame(heldFrame, null, 0, 0);
                    }
                    nextFrameNs = 0L;
                    Thread.sleep(35L);
                    continue;
                }

                if (!capture.read(frame)) {
                    // Reopened rather than rewound: some containers have no frame count or cannot seek
                    if (this.isLooping() && this.currentFrameIndex > 0) {
                        this.reloadVideoRequested = true;
                        continue;
                    } else {
                        this.ended = true;
                        this.paused = true;
                        Thread.sleep(35L);
                        continue;
                    }
                }

                this.currentFrameIndex = capture.getPosition();
                frame.copyTo(heldFrame);
                this.processFrame(frame, null, 0, 0);

                // Recordings are timed by the wall clock, so playback must keep the video's real speed:
                // wait when ahead, skip frames when inference or a high frame rate puts us behind.
                long now = System.nanoTime();
                long intervalNs = (long) (1_000_000_000.0 / (this.videoFps * this.getPlaybackSpeed()));
                nextFrameNs = (nextFrameNs == 0L ? now : nextFrameNs) + intervalNs;
                while (nextFrameNs + intervalNs < now && this.isCurrentWorker() && capture.skip()) {
                    nextFrameNs += intervalNs;
                }
                long waitMs = (nextFrameNs - System.nanoTime()) / 1_000_000L;
                if (waitMs > 0L) {
                    Thread.sleep(waitMs);
                }
            }

            frame.release();
            heldFrame.release();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (capture != null) {
                capture.close();
            }
        }
    }

    private void failUnreadable() {
        if (this.ffmpegMissing) {
            this.failWith("video_need_ffmpeg", this.getVideoPath());
        } else {
            this.failWith("video_open", this.getVideoPath());
        }
    }

    /** The FFmpeg program to use, as set up in BBS. */
    protected String findFfmpeg() {
        return FfmpegVideoReader.findProgram();
    }

    /** java.io.File, unlike Path.of(), accepts any typed text without throwing. */
    private static boolean isExistingFile(String path) {
        return !path.isEmpty() && new File(path).isFile();
    }

    private VideoReader openCurrentVideo() {
        this.ffmpegMissing = false;
        // The field may hold a half-typed path when the current video loops
        String path = isExistingFile(this.getVideoPath()) ? this.getVideoPath() : this.playingPath;
        if (!isExistingFile(path)) {
            return null;
        }
        this.playingPath = path;
        VideoReader reader = VideoReader.OpenCv.open(path);
        if (reader == null) {
            try {
                reader = new FfmpegVideoReader(this.findFfmpeg(), path);
            } catch (FfmpegVideoReader.MissingException e) {
                this.ffmpegMissing = true;
                return null;
            } catch (IOException e) {
                return null;
            }
        }
        double fps = reader.getFps();
        this.videoFps = (fps > 1.0 && fps <= 240.0) ? fps : 30.0;
        this.totalFrames = reader.getFrameCount();
        this.currentFrameIndex = 0L;
        return reader;
    }
}
