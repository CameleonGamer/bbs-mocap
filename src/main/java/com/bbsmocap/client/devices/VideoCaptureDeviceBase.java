package com.bbsmocap.client.devices;

import com.bbsmocap.client.vision.BlazePose3DEstimator;
import com.bbsmocap.client.vision.EnvironmentCalibration;
import com.bbsmocap.client.vision.FloorDetector;
import com.bbsmocap.client.vision.NvidiaMaxinePoseEstimator;
import com.bbsmocap.client.vision.PoseEstimator;
import com.bbsmocap.common.BBSMocapAddon;
import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.DeviceConfig;
import com.bbsmocap.common.devices.MocapDevice;
import mchorse.bbs_mod.l10n.L10n;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/**
 * Shared real-time video capture + 3D BlazePose inference + environment calibration
 * base class for Webcam, Kinect Xbox 360, Smartphone LAN, and other USB devices.
 */
public abstract class VideoCaptureDeviceBase extends MocapDevice {

    protected final DeviceConfig config = new DeviceConfig();
    protected final EnvironmentCalibration calibration = new EnvironmentCalibration();

    protected volatile boolean running;
    protected volatile Thread workerThread;
    protected volatile PoseEstimator estimator;
    private final Object estimatorLock = new Object();
    private final Object lifecycleLock = new Object();
    /** Last started worker, kept after disconnect() until it has released the camera and the models. */
    private volatile Thread lastWorker;
    private volatile LocalizedError localizedError;

    /** Resolved when displayed: L10n is not meant to be used from the capture threads. */
    private record LocalizedError(String key, Object[] args) {}
    protected volatile boolean reloadRequested;
    protected volatile boolean pendingNeutralZero;
    protected volatile boolean neutralCalibrated;
    protected volatile long neutralCalibratedAtMs;
    protected volatile boolean downloadingModel;
    protected volatile float modelProgress;
    private int consecutiveMissedDetections;

    private final Object primaryLock = new Object();
    private final byte[] primaryPreviewBytes = new byte[PREVIEW_WIDTH * PREVIEW_HEIGHT * 4];
    private volatile int primaryPreviewVersion;

    private final Object secondaryLock = new Object();
    private final byte[] secondaryPreviewBytes = new byte[PREVIEW_WIDTH * PREVIEW_HEIGHT * 4];
    private volatile int secondaryPreviewVersion;

    private long fpsWindowStartMs;
    private int fpsFrameCount;
    private long lastInferenceNs;
    private int trackedWidth;
    private int trackedHeight;

    protected VideoCaptureDeviceBase(String deviceId, String deviceName, DeviceCategory category) {
        super(deviceId, deviceName, category);
        this.config.set("capture_fps", BBSMocapAddon.getDefaultFps());
        this.config.set("brightness", 0.5f);
        this.config.set("contrast", 0.5f);
        this.config.set("saturation", 0.5f);
        this.config.set("mirror_horizontal", false);
    }

    /**
     * Starts the capture thread. Only one can own the device: a new worker first waits for the
     * previous one to end, so disconnect() never has to block the render thread.
     */
    protected final boolean startWorker(String name, Runnable loop) {
        synchronized (this.lifecycleLock) {
            if (this.isConnected() || this.status == DeviceStatus.CONNECTING) {
                return true;
            }
            Thread previous = this.lastWorker;
            Thread worker = new Thread(() -> this.runWorker(previous, loop), name);
            worker.setDaemon(true);
            this.errorMessage = null;
            this.localizedError = null;
            this.running = true;
            this.workerThread = worker;
            this.lastWorker = worker;
            this.status = DeviceStatus.CONNECTING;
            worker.start();
            return true;
        }
    }

    private void runWorker(Thread previous, Runnable loop) {
        try {
            if (previous != null) {
                previous.join();
            }
            if (!OpenCVNativeLoader.load()) {
                this.failWith("opencv");
            } else if (this.isCurrentWorker()) {
                loop.run();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception | LinkageError e) {
            e.printStackTrace();
            this.fail(e.getMessage() != null ? e.getMessage() : e.toString());
        } finally {
            this.closeEstimator();
            synchronized (this.lifecycleLock) {
                if (this.isCurrentWorker()) {
                    this.running = false;
                    this.status = DeviceStatus.ERROR;
                }
            }
        }
    }

    /** False as soon as the calling worker was disconnected or replaced: it must then stop. */
    protected final boolean isCurrentWorker() {
        return this.running && this.workerThread == Thread.currentThread();
    }

    /** Switches to STREAMING unless the device was disconnected while loading. */
    protected final boolean beginStreaming() {
        synchronized (this.lifecycleLock) {
            if (!this.isCurrentWorker()) {
                return false;
            }
            this.status = DeviceStatus.STREAMING;
            return true;
        }
    }

    /** Signals the worker to stop and returns immediately; the worker releases its own resources. */
    protected final void stopWorker() {
        synchronized (this.lifecycleLock) {
            this.running = false;
            this.workerThread = null;
            this.status = DeviceStatus.DISCONNECTED;
            this.lastPose = null;
        }
        this.resetNeutralCalibration();
    }

    /** True while a worker, even a disconnected one, may still hold the camera. */
    public final boolean isWorkerAlive() {
        Thread worker = this.lastWorker;
        return worker != null && worker.isAlive();
    }

    public final void awaitWorkerEnd(long timeoutMs) {
        Thread worker = this.lastWorker;
        if (worker != null && worker != Thread.currentThread()) {
            try {
                worker.join(Math.max(1L, timeoutMs));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public DeviceConfig getConfig() {
        return this.config;
    }

    @Override
    public boolean isDownloadingModel() {
        return this.downloadingModel;
    }

    @Override
    public float getModelDownloadProgress() {
        return this.modelProgress;
    }

    @Override
    public boolean calibrateEnvironment() {
        if (!this.isConnected()) {
            return false;
        }
        this.environmentCaptured = false;
        this.environmentCapturing = true;
        this.environmentCaptureProgress = 0.0f;
        this.calibration.beginCapture();

        long deadline = System.currentTimeMillis() + 8000L;
        while (this.running && this.calibration.isCapturing() && System.currentTimeMillis() < deadline) {
            this.environmentCaptureProgress = this.calibration.getProgress();
            try {
                Thread.sleep(40L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        this.environmentCapturing = false;
        this.environmentCaptured = this.calibration.isCaptured();
        if (!this.environmentCaptured) {
            this.calibration.reset();
        }
        this.environmentCaptureProgress = this.environmentCaptured ? 1.0f : 0.0f;
        return this.environmentCaptured;
    }

    @Override
    public void invalidateEnvironmentCapture() {
        super.invalidateEnvironmentCapture();
        this.calibration.reset();
    }

    @Override
    public MocapPose pollData() {
        // Real video devices push freshly inferred frames directly via pushCapturedPose().
        return null;
    }

    public void reloadAiEngine() {
        this.reloadRequested = true;
    }

    @Override
    public void requestNeutralCalibration() {
        this.pendingNeutralZero = true;
        synchronized (this.estimatorLock) {
            if (this.estimator != null) {
                this.estimator.requestNeutralCalibration();
                this.pendingNeutralZero = false;
                this.neutralCalibrated = true;
                this.neutralCalibratedAtMs = System.currentTimeMillis();
            }
        }
    }

    @Override
    public void resetNeutralCalibration() {
        this.pendingNeutralZero = false;
        this.neutralCalibrated = false;
        this.neutralCalibratedAtMs = 0L;
        synchronized (this.estimatorLock) {
            if (this.estimator != null) {
                this.estimator.resetNeutralCalibration();
            }
        }
    }

    /**
     * The next frames show another scene. Call it from the capture thread, between two frames: from
     * another thread, a last frame of the old scene could still set the new references.
     */
    protected void resetTracking() {
        this.pendingNeutralZero = false;
        this.neutralCalibrated = false;
        this.neutralCalibratedAtMs = 0L;
        synchronized (this.estimatorLock) {
            if (this.estimator != null) {
                this.estimator.resetTracking();
            }
            this.calibration.getFloorDetector().reset();
        }
    }

    @Override
    public boolean isNeutralCalibrated() {
        return this.neutralCalibrated;
    }

    @Override
    public long getNeutralCalibratedAtMs() {
        return this.neutralCalibratedAtMs;
    }

    protected boolean initModels() {
        try {
            PoseEstimator created = null;
            String pref = BBSMocapAddon.getAiEngine();

            if ("nvidia_maxine".equals(pref) || ("auto".equals(pref) && NvidiaMaxinePoseEstimator.isSdkAvailable())) {
                try {
                    created = new NvidiaMaxinePoseEstimator(640, 480);
                } catch (Throwable ignored) {
                    created = null;
                }
            }

            if (created == null) {
                String tier = ModelDownloader.normalizePoseTier(pref);
                try {
                    if (!ModelDownloader.areModelsPresent(tier)) {
                        this.downloadingModel = true;
                        this.modelProgress = 0.0f;
                        ModelDownloader.ensureModelsDownloaded(tier, (p) -> this.modelProgress = p);
                        this.downloadingModel = false;
                    }
                } catch (Exception downloadErr) {
                    this.downloadingModel = false;
                    if (!"lite".equals(tier) && ModelDownloader.areModelsPresent("lite")) {
                        tier = "lite";
                    } else {
                        throw downloadErr;
                    }
                }

                String label = switch (tier) {
                    case "heavy" -> "BlazePose Heavy (CPU)";
                    case "lite" -> "BlazePose Lite (CPU)";
                    default -> "BlazePose Full (CPU)";
                };
                created = new BlazePose3DEstimator(
                    ModelDownloader.getDetectorModelPath(),
                    ModelDownloader.getPoseModelPath(tier),
                    label
                );
            }

            synchronized (this.estimatorLock) {
                PoseEstimator prev = this.estimator;
                this.estimator = created;
                if (prev != null) {
                    prev.close();
                }
            }
            this.setActiveAiEngineName(created.getEngineDisplayName());
            return true;
        } catch (Exception | LinkageError e) {
            this.downloadingModel = false;
            e.printStackTrace();
            this.failWith("model", e.getMessage());
            return false;
        }
    }

    protected void closeEstimator() {
        PoseEstimator est;
        synchronized (this.estimatorLock) {
            est = this.estimator;
            this.estimator = null;
        }
        if (est != null) {
            est.close();
        }
    }

    /**
     * Processes one BGR camera frame (with optional Kinect depth buffer in mm):
     * applies Quick Settings adjustments, updates video preview, feeds environment
     * calibration when requested, and runs 3D pose estimation respecting capture_fps.
     */
    protected void processFrame(Mat rawBgr, short[] depthMm, int depthW, int depthH) {
        if (rawBgr == null || rawBgr.empty()) {
            return;
        }

        long now = System.currentTimeMillis();
        if (this.fpsWindowStartMs == 0L) {
            this.fpsWindowStartMs = now;
        }
        this.fpsFrameCount++;
        if (now - this.fpsWindowStartMs >= 1000L) {
            this.fps = this.fpsFrameCount;
            this.fpsFrameCount = 0;
            this.fpsWindowStartMs = now;
        }

        Mat prepared = this.prepareWorkingFrame(rawBgr);
        boolean ownPrepared = prepared != rawBgr;

        // Always update live preview smoothly
        this.writePrimaryPreviewFromBgr(prepared);

        this.processPreparedFrame(prepared, depthMm, depthW, depthH, false);

        if (ownPrepared) {
            prepared.release();
        }
    }

    /** Depth must follow the mirrored color image, otherwise each joint reads the opposite side. */
    static short[] mirrorDepth(short[] depth, int width, int height) {
        short[] out = new short[depth.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                out[y * width + x] = depth[y * width + (width - 1 - x)];
            }
        }
        return out;
    }

    protected Mat prepareWorkingFrame(Mat rawBgr) {
        return this.prepareWorkingFrame(rawBgr, this.config.getBoolean("mirror_horizontal", false));
    }

    protected Mat prepareWorkingFrame(Mat rawBgr, boolean mirrored) {
        Mat working = rawBgr;
        boolean ownWorking = false;

        if (mirrored) {
            Mat flipped = new Mat();
            Core.flip(working, flipped, 1);
            working = flipped;
            ownWorking = true;
        }

        Mat adjusted = this.applyQuickImageAdjustments(working);
        if (adjusted != working) {
            if (ownWorking) {
                working.release();
            }
            working = adjusted;
        }
        return working;
    }

    protected void processPreparedFrame(
        Mat working, short[] depthMm, int depthW, int depthH, boolean countFpsHere
    ) {
        if (working == null || working.empty()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (countFpsHere) {
            if (this.fpsWindowStartMs == 0L) {
                this.fpsWindowStartMs = now;
            }
            this.fpsFrameCount++;
            if (now - this.fpsWindowStartMs >= 1000L) {
                this.fps = this.fpsFrameCount;
                this.fpsFrameCount = 0;
                this.fpsWindowStartMs = now;
            }
        }

        if (this.calibration.isCapturing()) {
            this.calibration.feedCalibrationFrame(working, depthMm);
            this.environmentCaptureProgress = this.calibration.getProgress();
            if (this.calibration.isCaptured()) {
                this.environmentCaptured = true;
                this.environmentCapturing = false;
            }
            return;
        }

        if (this.reloadRequested) {
            this.reloadRequested = false;
            this.initModels();
            this.neutralCalibrated = false;
            this.neutralCalibratedAtMs = 0L;
            this.pendingNeutralZero = false;
        }

        // Rate-limit pose inference with 25% jitter slack so 30Hz cameras never drop to 15 FPS
        int targetFps = Math.max(5, Math.min(60, this.config.getInt("capture_fps", 30)));
        long minIntervalNs = (long) ((1_000_000_000.0 / targetFps) * 0.72);
        long nowNs = System.nanoTime();
        if (this.lastInferenceNs != 0L && (nowNs - this.lastInferenceNs) < minIntervalNs) {
            return;
        }
        this.lastInferenceNs = nowNs;

        // A phone was turned: every reference in pixels belongs to the old format
        if (working.cols() != this.trackedWidth || working.rows() != this.trackedHeight) {
            if (this.trackedWidth > 0) {
                this.resetTracking();
            }
            this.trackedWidth = working.cols();
            this.trackedHeight = working.rows();
        }

        MocapPose pose = null;
        float[] stats = new float[2];
        boolean detected = false;
        synchronized (this.estimatorLock) {
            PoseEstimator est = this.estimator;
            if (est != null && this.environmentCaptured) {
                if (this.pendingNeutralZero) {
                    est.requestNeutralCalibration();
                    this.pendingNeutralZero = false;
                    this.neutralCalibrated = true;
                    this.neutralCalibratedAtMs = now;
                }
                Mat fgMask = new Mat();
                this.calibration.computeForegroundMask(working, depthMm, fgMask);

                FloorDetector floor = BBSMocapAddon.isFloorDetectionEnabled()
                    ? this.calibration.getFloorDetector()
                    : null;

                pose = new MocapPose(now);
                detected = est.estimate(working, fgMask, depthMm, depthW, depthH, floor, pose, stats);
                fgMask.release();
            }
        }

        if (pose != null && this.running && this.isStreaming()) {
            this.processingTime = stats[1];
            if (detected) {
                this.consecutiveMissedDetections = 0;
                this.trackingQuality = stats[0];
                this.updatePose(pose);
                com.bbsmocap.common.devices.MocapDeviceManager.getInstance().pushCapturedPose(this, pose);
            } else {
                this.consecutiveMissedDetections++;
                if (this.consecutiveMissedDetections >= 5) {
                    this.trackingQuality = 0.0f;
                    this.lastPose = null;
                    this.lostJoints.clear();
                }
            }
        }
    }

    private Mat applyQuickImageAdjustments(Mat bgr) {
        float brightness = this.config.getFloat("brightness", 0.5f);
        float contrast = this.config.getFloat("contrast", 0.5f);
        float saturation = this.config.getFloat("saturation", 0.5f);

        boolean needBC = Math.abs(brightness - 0.5f) > 0.02f || Math.abs(contrast - 0.5f) > 0.02f;
        boolean needSat = Math.abs(saturation - 0.5f) > 0.02f;
        if (!needBC && !needSat) {
            return bgr;
        }

        Mat out = bgr.clone();
        if (needBC) {
            double alpha = 0.5 + contrast * 1.5; // 0.5 .. 2.0 (1.0 at 0.5)
            double beta = (brightness - 0.5) * 140.0;
            out.convertTo(out, -1, alpha, beta);
        }

        if (needSat) {
            Mat hsv = new Mat();
            Imgproc.cvtColor(out, hsv, Imgproc.COLOR_BGR2HSV);
            java.util.List<Mat> channels = new java.util.ArrayList<>(3);
            Core.split(hsv, channels);
            double satScale = saturation * 2.0; // 0.0 .. 2.0 (1.0 at 0.5)
            Core.multiply(channels.get(1), new Scalar(satScale), channels.get(1));
            Core.merge(channels, hsv);
            for (Mat c : channels) {
                c.release();
            }
            Imgproc.cvtColor(hsv, out, Imgproc.COLOR_HSV2BGR);
            hsv.release();
        }
        return out;
    }

    protected void writePrimaryPreviewFromBgr(Mat bgr) {
        if (bgr.cols() > 0 && bgr.rows() > 0) {
            this.previewAspect = (float) bgr.cols() / (float) bgr.rows();
        }
        Mat resized = new Mat();
        Mat rgba = new Mat();
        Imgproc.resize(bgr, resized, new Size(PREVIEW_WIDTH, PREVIEW_HEIGHT), 0, 0, Imgproc.INTER_LINEAR);
        Imgproc.cvtColor(resized, rgba, Imgproc.COLOR_BGR2RGBA);
        synchronized (this.primaryLock) {
            rgba.get(0, 0, this.primaryPreviewBytes);
            this.primaryPreviewVersion++;
        }
        resized.release();
        rgba.release();
    }

    protected void writeSecondaryPreviewRgba(byte[] rgbaBytes) {
        if (rgbaBytes == null || rgbaBytes.length != this.secondaryPreviewBytes.length) {
            return;
        }
        synchronized (this.secondaryLock) {
            System.arraycopy(rgbaBytes, 0, this.secondaryPreviewBytes, 0, rgbaBytes.length);
            this.secondaryPreviewVersion++;
        }
    }

    @Override
    public boolean getPrimaryPreviewBytes(byte[] rgbaOut) {
        if (rgbaOut == null || rgbaOut.length != this.primaryPreviewBytes.length) {
            return false;
        }
        synchronized (this.primaryLock) {
            System.arraycopy(this.primaryPreviewBytes, 0, rgbaOut, 0, this.primaryPreviewBytes.length);
        }
        return this.primaryPreviewVersion > 0;
    }

    @Override
    public int getPrimaryPreviewVersion() {
        return this.primaryPreviewVersion;
    }

    @Override
    public boolean getSecondaryPreviewBytes(byte[] rgbaOut) {
        if (!this.hasSecondaryPreview() || rgbaOut == null || rgbaOut.length != this.secondaryPreviewBytes.length) {
            return false;
        }
        synchronized (this.secondaryLock) {
            System.arraycopy(this.secondaryPreviewBytes, 0, rgbaOut, 0, this.secondaryPreviewBytes.length);
        }
        return this.secondaryPreviewVersion > 0;
    }

    @Override
    public int getSecondaryPreviewVersion() {
        return this.secondaryPreviewVersion;
    }

    protected void fail(String message) {
        synchronized (this.lifecycleLock) {
            // A disconnected worker must not overwrite DISCONNECTED or the worker that replaced it
            if (this.ownsDevice()) {
                this.rejectConnection(message);
            }
        }
    }

    /** Same as fail() with a translated message: strings/devices/, key bbsmocap.device_error.(name). */
    protected final void failWith(String name, Object... args) {
        synchronized (this.lifecycleLock) {
            if (this.ownsDevice()) {
                this.rejectConnectionWith(name, args);
            }
        }
    }

    protected final void rejectConnectionWith(String name, Object... args) {
        this.rejectConnection(null);
        this.localizedError = new LocalizedError("bbsmocap.device_error." + name, args);
    }

    @Override
    public String getErrorMessage() {
        LocalizedError error = this.localizedError;
        return error != null ? L10n.lang(error.key()).format(error.args()).get() : super.getErrorMessage();
    }

    /** Reports an error found by connect() itself, before any worker is started. */
    protected final void rejectConnection(String message) {
        this.localizedError = null;
        this.errorMessage = message;
        this.status = DeviceStatus.ERROR;
        this.running = false;
    }

    /** Whether the calling thread currently works for this device. */
    protected boolean ownsDevice() {
        return this.isCurrentWorker();
    }
}
