package com.bbsmocap.client.devices;

import org.opencv.core.Mat;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/**
 * Capture device for built-in laptop webcams, external USB webcams, and other
 * compatible OpenCV video capture devices.
 */
public class WebcamMocapDevice extends VideoCaptureDeviceBase {

    private final int index;
    private volatile boolean pendingResolutionUpdate;
    private volatile boolean pendingHardwareUpdate;

    public WebcamMocapDevice(int index, String label, DeviceCategory category) {
        super("video_" + index, label, category);
        this.index = index;
        this.config.set("resolution", "640x480");
        this.config.set("exposure", -5.0f);
        this.config.set("gain", 0.5f);
        this.config.set("auto_focus", true);
        this.config.set("white_balance", 4500.0f);
    }

    public int getIndex() {
        return this.index;
    }

    public void setResolution(String res) {
        this.config.set("resolution", res);
        this.pendingResolutionUpdate = true;
        this.invalidateEnvironmentCapture();
    }

    public void markHardwareDirty() {
        this.pendingHardwareUpdate = true;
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

        this.workerThread = new Thread(this::captureLoop, "bbsmocap-video-" + this.index);
        this.workerThread.setDaemon(true);
        this.workerThread.start();
        return true;
    }

    @Override
    public void disconnect() {
        this.running = false;
        Thread thread = this.workerThread;
        if (thread != null) {
            try {
                thread.join(2500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        this.workerThread = null;
        this.closeEstimator();
        this.invalidateEnvironmentCapture();
        this.status = DeviceStatus.DISCONNECTED;
        this.lastPose = null;
    }

    private void captureLoop() {
        VideoCapture capture = null;
        try {
            capture = openCapture(this.index);
            if (!capture.isOpened()) {
                this.fail("Cannot open video device " + this.index);
                return;
            }

            this.applyResolution(capture);
            this.applyHardwareProps(capture);

            if (!this.initModels()) {
                return;
            }

            this.status = DeviceStatus.STREAMING;
            Mat frame = new Mat();

            while (this.running) {
                if (this.pendingResolutionUpdate) {
                    this.pendingResolutionUpdate = false;
                    this.applyResolution(capture);
                }
                if (this.pendingHardwareUpdate) {
                    this.pendingHardwareUpdate = false;
                    this.applyHardwareProps(capture);
                }

                if (!capture.read(frame) || frame.empty()) {
                    try {
                        Thread.sleep(10L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }

                this.processFrame(frame, null, 0, 0);
            }
            frame.release();
        } catch (Exception e) {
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

    private void applyResolution(VideoCapture capture) {
        String res = this.config.getString("resolution", "640x480");
        int w = 640;
        int h = 480;
        if ("1280x720".equals(res)) {
            w = 1280;
            h = 720;
        } else if ("1920x1080".equals(res)) {
            w = 1920;
            h = 1080;
        }
        capture.set(Videoio.CAP_PROP_FRAME_WIDTH, w);
        capture.set(Videoio.CAP_PROP_FRAME_HEIGHT, h);
        capture.set(Videoio.CAP_PROP_FPS, Math.max(15, this.config.getInt("capture_fps", 30)));
    }

    private void applyHardwareProps(VideoCapture capture) {
        try {
            capture.set(Videoio.CAP_PROP_EXPOSURE, this.config.getFloat("exposure", -5.0f));
            capture.set(Videoio.CAP_PROP_GAIN, this.config.getFloat("gain", 0.5f) * 255.0);
            capture.set(Videoio.CAP_PROP_AUTOFOCUS, this.config.getBoolean("auto_focus", true) ? 1.0 : 0.0);
            capture.set(Videoio.CAP_PROP_WB_TEMPERATURE, this.config.getFloat("white_balance", 4500.0f));
        } catch (Exception ignored) {
        }
    }

    private static VideoCapture openCapture(int index) {
        String os = System.getProperty("os.name", "").toLowerCase();
        VideoCapture cap;
        if (os.contains("win")) {
            cap = new VideoCapture(index, Videoio.CAP_DSHOW);
            if (cap.isOpened()) {
                return cap;
            }
            cap.release();
            cap = new VideoCapture(index, Videoio.CAP_MSMF);
            if (cap.isOpened()) {
                return cap;
            }
            cap.release();
        }
        return new VideoCapture(index);
    }
}
