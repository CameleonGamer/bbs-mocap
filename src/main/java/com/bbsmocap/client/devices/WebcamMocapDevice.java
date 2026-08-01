package com.bbsmocap.client.devices;

import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.DeviceConfig;
import com.bbsmocap.common.devices.MocapDevice;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

import java.util.ArrayList;
import java.util.List;

/**
 * Real webcam capture device.
 *
 * Opens the webcam with OpenCV (DirectShow), runs pose estimation on a
 * dedicated thread and exposes the resulting skeleton as a MocapPose.
 * Also captures the environment (background) during calibration.
 */
public class WebcamMocapDevice extends MocapDevice {

    private final int index;
    private final DeviceConfig config;

    private final Mat previewFrame = new Mat();
    private final Object previewLock = new Object();
    private boolean hasPreview;

    private volatile byte[] previewBytes;
    private volatile int previewVersion;

    private volatile Thread captureThread;
    private volatile boolean running;
    private volatile PoseEstimator estimator;
    private volatile String errorMessage;
    private volatile float modelProgress;

    private volatile boolean calibrated;
    private volatile boolean backgroundRequested;

    public WebcamMocapDevice(int index) {
        super("webcam_" + index, "Webcam " + index, DeviceType.USB_SENSOR);
        this.index = index;
        this.config = new DeviceConfig();

        this.config.set("brightness", 0.5f);
        this.config.set("contrast", 0.5f);
        this.config.set("saturation", 0.5f);
    }

    public int getIndex() {
        return this.index;
    }

    public String getErrorMessage() {
        return this.errorMessage;
    }

    public float getModelProgress() {
        return this.modelProgress;
    }

    public boolean isCalibrated() {
        return this.calibrated;
    }

    public boolean isDownloadingModel() {
        return this.status == DeviceStatus.CONNECTING && this.estimator == null && this.errorMessage == null;
    }

    /**
     * Copies the latest preview frame (RGBA, reduced size) for rendering.
     */
    public boolean getPreviewFrame(Mat target) {
        synchronized (this.previewLock) {
            if (!this.hasPreview) {
                return false;
            }

            this.previewFrame.copyTo(target);
            return true;
        }
    }

    public int getPreviewVersion() {
        return this.previewVersion;
    }

    /**
     * Copies the latest preview frame as raw RGBA bytes (320x240x4).
     */
    public boolean getPreviewBytes(byte[] target) {
        byte[] current = this.previewBytes;
        if (current == null || target.length != current.length) {
            return false;
        }

        System.arraycopy(current, 0, target, 0, current.length);
        return true;
    }

    @Override
    public boolean connect() {
        if (this.isConnected()) {
            return true;
        }

        OpenCVNativeLoader.load();

        this.status = DeviceStatus.CONNECTING;
        this.errorMessage = null;
        this.running = true;

        this.captureThread = new Thread(this::captureLoop, "bbsmocap-webcam-" + this.index);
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

        synchronized (this.previewLock) {
            this.hasPreview = false;
            this.previewFrame.release();
        }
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
        VideoCapture capture = null;

        try {
            capture = new VideoCapture(this.index, Videoio.CAP_DSHOW);
            if (!capture.isOpened()) {
                capture.release();
                capture = new VideoCapture(this.index, Videoio.CAP_MSMF);
            }
            if (!capture.isOpened()) {
                capture.release();
                capture = new VideoCapture(this.index);
            }

            if (!capture.isOpened()) {
                this.fail("Cannot open webcam " + this.index);
                return;
            }

            capture.set(Videoio.CAP_PROP_FRAME_WIDTH, 640);
            capture.set(Videoio.CAP_PROP_FRAME_HEIGHT, 480);

            if (!ModelDownloader.isModelPresent()) {
                ModelDownloader.download((progress) -> this.modelProgress = progress);
            }

            this.estimator = new PoseEstimator(ModelDownloader.getModelPath());
            this.status = DeviceStatus.STREAMING;

            Mat frame = new Mat();
            Mat rgba = new Mat();
            Mat small = new Mat();
            float[] stats = new float[2];

            byte[] previewBuffer = new byte[PREVIEW_WIDTH * PREVIEW_HEIGHT * 4];

            long lastFrameTime = System.currentTimeMillis();
            long lastConfigApply = System.currentTimeMillis();
            int frameCounter = 0;

            while (this.running) {
                if (!capture.read(frame) || frame.empty()) {
                    continue;
                }

                long now = System.currentTimeMillis();
                frameCounter++;
                if (now - lastFrameTime >= 1000) {
                    this.fps = frameCounter;
                    frameCounter = 0;
                    lastFrameTime = now;
                }

                if (now - lastConfigApply >= 1000) {
                    lastConfigApply = now;
                    this.applyCameraSettings(capture);
                }

                if (this.backgroundRequested) {
                    this.backgroundRequested = false;
                    this.calibrated = true;
                }

                MocapPose pose = new MocapPose();
                boolean detected = this.estimator.detect(frame, pose, this.lostJoints, stats);

                this.processingTime = stats[1];
                this.trackingQuality = stats[0];

                if (detected) {
                    pose.setTimestamp(System.currentTimeMillis());
                    this.updatePose(pose);
                } else {
                    this.lostJoints.clear();
                    this.lostJoints.addAll(LOST_ALL);
                }

                Imgproc.resize(frame, small, new Size(PREVIEW_WIDTH, PREVIEW_HEIGHT));
                Imgproc.cvtColor(small, rgba, Imgproc.COLOR_BGR2RGBA);
                rgba.get(0, 0, previewBuffer);
                this.previewBytes = previewBuffer;
                this.previewVersion++;

                synchronized (this.previewLock) {
                    rgba.copyTo(this.previewFrame);
                    this.hasPreview = true;
                }
            }

            frame.release();
            rgba.release();
            small.release();
        } catch (Exception e) {
            System.out.println("[bbsmocap] Webcam " + this.index + " capture loop error: " + e);
            e.printStackTrace();
            this.fail(e.getMessage());
        } finally {
            if (capture != null) {
                capture.release();
            }

            if (this.running) {
                this.running = false;
                this.status = DeviceStatus.ERROR;
            }
        }
    }

    private void applyCameraSettings(VideoCapture capture) {
        try {
            capture.set(Videoio.CAP_PROP_BRIGHTNESS, this.config.getFloat("brightness", 0.5f) * 255.0);
            capture.set(Videoio.CAP_PROP_CONTRAST, this.config.getFloat("contrast", 0.5f) * 255.0);
            capture.set(Videoio.CAP_PROP_SATURATION, this.config.getFloat("saturation", 0.5f) * 255.0);
        } catch (Exception ignored) {
        }
    }

    private void fail(String message) {
        this.errorMessage = message;
        this.status = DeviceStatus.ERROR;
        this.running = false;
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
}
