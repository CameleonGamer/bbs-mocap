package com.bbsmocap.client.devices;

import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.DeviceConfig;
import com.bbsmocap.common.devices.MocapDevice;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Microsoft Kinect (Xbox 360) capture device using libfreenect.
 *
 * Provides RGB video stream for pose estimation, plus optional depth
 * data for enhanced tracking. Works on Windows, Linux, and macOS.
 */
public class KinectMocapDevice extends MocapDevice {

    private final DeviceConfig config;

    private volatile Thread captureThread;
    private volatile boolean running;
    private volatile PoseEstimator estimator;
    private volatile String errorMessage;

    private volatile byte[] previewBytes;
    private volatile int previewVersion;

    private volatile boolean calibrated;
    private volatile boolean backgroundRequested;

    private volatile double motorAngle = 0.0;

    private static boolean libraryLoaded = false;
    private static boolean libraryAvailable = false;

    static {
        loadNativeLibrary();
    }

    public KinectMocapDevice() {
        super("kinect_0", "Kinect Xbox 360", MocapDevice.DeviceType.USB_SENSOR);
        this.config = new DeviceConfig();
        this.config.set("tilt", 0.0f);
        this.config.set("led_mode", 0);
    }

    public String getErrorMessage() {
        return this.errorMessage;
    }

    public boolean isCalibrated() {
        return this.calibrated;
    }

    public boolean isDownloadingModel() {
        return this.status == DeviceStatus.CONNECTING && this.estimator == null && this.errorMessage == null;
    }

    public int getPreviewVersion() {
        return this.previewVersion;
    }

    public boolean getPreviewBytes(byte[] target) {
        byte[] current = this.previewBytes;
        if (current == null || target.length != current.length) {
            return false;
        }
        System.arraycopy(current, 0, target, 0, current.length);
        return true;
    }

    public void setMotorAngle(double angle) {
        this.motorAngle = Math.max(-27, Math.min(27, angle));
        if (this.running) {
            setTiltNative(this.motorAngle);
        }
    }

    public double getMotorAngle() {
        return this.motorAngle;
    }

    @Override
    public boolean connect() {
        if (this.isConnected()) {
            return true;
        }

        if (!libraryAvailable) {
            this.fail("Kinect native library not available");
            return false;
        }

        this.status = DeviceStatus.CONNECTING;
        this.errorMessage = null;
        this.running = true;

        this.captureThread = new Thread(this::captureLoop, "bbsmocap-kinect");
        this.captureThread.setDaemon(true);
        this.captureThread.start();

        return true;
    }

    @Override
    public void disconnect() {
        this.running = false;

        Thread thread = this.captureThread;
        if (thread != null) {
            try {
                thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        this.captureThread = null;

        PoseEstimator estimator = this.estimator;
        this.estimator = null;
        if (estimator != null) {
            try {
                estimator.close();
            } catch (Exception ignored) {
            }
        }

        this.status = DeviceStatus.DISCONNECTED;
        this.previewBytes = null;
    }

    @Override
    public MocapPose pollData() {
        return this.isStreaming() ? this.lastPose : null;
    }

    @Override
    public boolean calibrate() {
        this.backgroundRequested = true;
        return true;
    }

    @Override
    public boolean needsCalibration() {
        return !this.calibrated;
    }

    @Override
    public DeviceConfig getConfig() {
        return this.config;
    }

    private void captureLoop() {
        if (!initNative()) {
            this.fail("Failed to initialize Kinect");
            return;
        }

        try {
            setTiltNative(this.motorAngle);
            setLedNative((int) this.config.getFloat("led_mode", 0));

            if (!ModelDownloader.isModelPresent()) {
                ModelDownloader.download((progress) -> {});
            }

            this.estimator = new PoseEstimator(ModelDownloader.getModelPath());
            this.status = DeviceStatus.STREAMING;

            int width = 640;
            int height = 480;
            byte[] rgbBuffer = new byte[width * height * 3];
            byte[] previewBuffer = new byte[PREVIEW_WIDTH * PREVIEW_HEIGHT * 4];

            long lastFrameTime = System.currentTimeMillis();
            int frameCounter = 0;

            while (this.running) {
                if (!grabFrameNative(rgbBuffer)) {
                    continue;
                }

                long now = System.currentTimeMillis();
                frameCounter++;
                if (now - lastFrameTime >= 1000) {
                    this.fps = frameCounter;
                    frameCounter = 0;
                    lastFrameTime = now;
                }

                if (this.backgroundRequested) {
                    this.backgroundRequested = false;
                    this.calibrated = true;
                }

                MocapPose pose = new MocapPose();
                float[] stats = new float[2];

                boolean detected = this.detectFromRgb(rgbBuffer, width, height, pose, stats);

                this.processingTime = stats[1];
                this.trackingQuality = stats[0];

                if (detected) {
                    pose.setTimestamp(System.currentTimeMillis());
                    this.updatePose(pose);
                } else {
                    this.lostJoints.clear();
                    this.lostJoints.addAll(LOST_ALL);
                }

                this.generatePreview(rgbBuffer, width, height, previewBuffer);
                this.previewBytes = previewBuffer;
                this.previewVersion++;
            }

        } catch (Exception e) {
            System.out.println("[bbsmocap] Kinect capture loop error: " + e);
            e.printStackTrace();
            this.fail(e.getMessage());
        } finally {
            shutdownNative();
            if (this.running) {
                this.running = false;
                this.status = DeviceStatus.ERROR;
            }
        }
    }

    private boolean detectFromRgb(byte[] rgb, int width, int height, MocapPose pose, float[] stats) {
        long start = System.nanoTime();

        try {
            org.opencv.core.Mat frame = new org.opencv.core.Mat(height, width, org.opencv.core.CvType.CV_8UC3);
            frame.put(0, 0, rgb);

            boolean result = this.estimator.detect(frame, pose, this.lostJoints, stats);
            frame.release();

            return result;
        } catch (Exception e) {
            stats[0] = 0;
            stats[1] = (System.nanoTime() - start) / 1_000_000.0f;
            return false;
        }
    }

    private void generatePreview(byte[] rgb, int width, int height, byte[] preview) {
        int pw = PREVIEW_WIDTH;
        int ph = PREVIEW_HEIGHT;

        for (int py = 0; py < ph; py++) {
            int sy = py * height / ph;
            for (int px = 0; px < pw; px++) {
                int sx = px * width / pw;

                int srcIdx = (sy * width + sx) * 3;
                int dstIdx = (py * pw + px) * 4;

                preview[dstIdx + 0] = rgb[srcIdx + 0];
                preview[dstIdx + 1] = rgb[srcIdx + 1];
                preview[dstIdx + 2] = rgb[srcIdx + 2];
                preview[dstIdx + 3] = (byte) 255;
            }
        }
    }

    private void fail(String message) {
        this.errorMessage = message;
        this.status = DeviceStatus.ERROR;
        this.running = false;
    }

    private static void loadNativeLibrary() {
        try {
            String os = System.getProperty("os.name").toLowerCase();
            String arch = System.getProperty("os.arch").toLowerCase();

            String libName;
            if (os.contains("win")) {
                libName = "freenect";
            } else if (os.contains("mac")) {
                libName = "freenect";
            } else if (os.contains("nix") || os.contains("nux")) {
                libName = "freenect";
            } else {
                libraryAvailable = false;
                return;
            }

            System.loadLibrary(libName);
            libraryLoaded = true;
            libraryAvailable = true;
            System.out.println("[bbsmocap] Kinect native library loaded");

        } catch (UnsatisfiedLinkError e) {
            System.out.println("[bbsmocap] Kinect native library not found: " + e.getMessage());
            libraryAvailable = false;
        }
    }

    public static boolean isLibraryAvailable() {
        return libraryAvailable;
    }

    private static final List<String> LOST_ALL = createLostAll();

    public static final int PREVIEW_WIDTH = 320;
    public static final int PREVIEW_HEIGHT = 240;

    private static List<String> createLostAll() {
        List<String> joints = new ArrayList<>();
        joints.add("root");
        joints.add("spine");
        joints.add("chest");
        joints.add("neck");
        joints.add("head");
        joints.add("left_shoulder");
        joints.add("left_arm");
        joints.add("left_forearm");
        joints.add("right_shoulder");
        joints.add("right_arm");
        joints.add("right_forearm");
        joints.add("left_hip");
        joints.add("left_thigh");
        joints.add("left_shin");
        joints.add("right_hip");
        joints.add("right_thigh");
        joints.add("right_shin");
        return joints;
    }

    private static native boolean initNative();
    private static native void shutdownNative();
    private static native boolean grabFrameNative(byte[] rgbBuffer);
    private static native void setTiltNative(double angle);
    private static native void setLedNative(int mode);
}
