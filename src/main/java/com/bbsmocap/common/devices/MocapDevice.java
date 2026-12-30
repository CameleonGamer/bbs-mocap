package com.bbsmocap.common.devices;

import com.bbsmocap.common.data.MocapPose;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Abstract base class for real-time 3D motion capture devices.
 *
 * Supports generic video preview, optional secondary preview (e.g., Kinect Depth),
 * mandatory per-session environment capture, capture stats, and per-joint lost flags.
 */
public abstract class MocapDevice {

    public static final int PREVIEW_WIDTH = 640;
    public static final int PREVIEW_HEIGHT = 480;

    protected final String deviceId;
    protected volatile String deviceName;
    protected final DeviceCategory category;
    protected volatile DeviceStatus status = DeviceStatus.DISCONNECTED;
    protected volatile MocapPose lastPose;
    protected volatile long lastUpdateTime;
    protected volatile String errorMessage;

    protected volatile int fps;
    protected volatile float processingTime;
    protected volatile float trackingQuality = 0.0f;

    public static final int ENV_EVENT_NONE = 0;
    public static final int ENV_EVENT_COUNTDOWN_TICK = 1;
    public static final int ENV_EVENT_CAPTURE_STARTED = 2;
    public static final int ENV_EVENT_CAPTURE_FINISHED = 3;

    protected volatile boolean environmentCaptured;
    protected volatile boolean environmentCapturing;
    protected volatile float environmentCaptureProgress;

    protected volatile boolean envCountdownActive;
    protected volatile long envCountdownEndMs;
    protected volatile long envCountdownDurationMs;
    protected volatile long envCompletedAtMs;
    private volatile int lastCountdownSec = -1;
    private volatile boolean envThreadRunning;
    private volatile int pendingEnvEvent = ENV_EVENT_NONE;
    private boolean prevEnvCapturedState;

    protected final Set<String> lostJoints = new CopyOnWriteArraySet<>();
    protected volatile boolean floorDetected;
    protected volatile float cameraTiltDeg;
    protected volatile float previewAspect = 4.0f / 3.0f;
    protected volatile String activeAiEngineName = "BlazePose";

    protected MocapDevice(String deviceId, String deviceName, DeviceCategory category) {
        this.deviceId = deviceId;
        this.deviceName = deviceName;
        this.category = category;
    }

    public abstract boolean connect();

    public abstract void disconnect();

    public abstract MocapPose pollData();

    public abstract boolean calibrateEnvironment();

    public abstract DeviceConfig getConfig();

    public String getDeviceId() {
        return this.deviceId;
    }

    public String getDeviceName() {
        return this.deviceName;
    }

    public DeviceCategory getCategory() {
        return this.category;
    }

    public DeviceStatus getStatus() {
        return this.status;
    }

    public String getErrorMessage() {
        return this.errorMessage;
    }

    public float getPreviewAspect() {
        return this.previewAspect > 0.1f ? this.previewAspect : (4.0f / 3.0f);
    }

    public MocapPose getLastPose() {
        return this.lastPose;
    }

    public long getLastUpdateTime() {
        return this.lastUpdateTime;
    }

    public boolean isConnected() {
        return this.status == DeviceStatus.CONNECTED
            || this.status == DeviceStatus.STREAMING
            || this.status == DeviceStatus.CALIBRATING;
    }

    public boolean isStreaming() {
        return this.status == DeviceStatus.STREAMING;
    }

    public boolean isEnvironmentCaptured() {
        return this.environmentCaptured;
    }

    public boolean isEnvironmentCapturing() {
        return this.environmentCapturing;
    }

    public float getEnvironmentCaptureProgress() {
        return this.environmentCaptureProgress;
    }

    public boolean isEnvironmentCountdownActive() {
        return this.envCountdownActive;
    }

    public int getEnvironmentCountdownSeconds() {
        if (!this.envCountdownActive) {
            return 0;
        }
        long rem = Math.max(0L, this.envCountdownEndMs - System.currentTimeMillis());
        return (int) Math.ceil(rem / 1000.0);
    }

    public float getEnvironmentCountdownProgress() {
        if (!this.envCountdownActive || this.envCountdownDurationMs <= 0L) {
            return 0.0f;
        }
        long rem = Math.max(0L, this.envCountdownEndMs - System.currentTimeMillis());
        return Math.max(0.0f, Math.min(1.0f, 1.0f - (float) rem / (float) this.envCountdownDurationMs));
    }

    public long getEnvironmentCompletedAtMs() {
        return this.envCompletedAtMs;
    }

    public void startEnvironmentCaptureWithDelay(int delaySeconds) {
        if (!this.isConnected() || this.environmentCapturing || this.envThreadRunning) {
            return;
        }
        this.envCompletedAtMs = 0L;
        if (delaySeconds <= 0) {
            this.envCountdownActive = false;
            this.lastCountdownSec = -1;
            this.launchEnvironmentCaptureAsync();
        } else {
            this.envCountdownDurationMs = delaySeconds * 1000L;
            this.envCountdownEndMs = System.currentTimeMillis() + this.envCountdownDurationMs;
            this.lastCountdownSec = delaySeconds;
            this.envCountdownActive = true;
            this.pendingEnvEvent = ENV_EVENT_COUNTDOWN_TICK;
        }
    }

    public void cancelEnvironmentCapture() {
        this.envCountdownActive = false;
        this.lastCountdownSec = -1;
    }

    /**
     * Advances background-capture countdown and detects start/finish transitions.
     * Safe to poll from client tick regardless of active UI tab.
     */
    public int pollEnvironmentEvent() {
        int event = this.pendingEnvEvent;
        this.pendingEnvEvent = ENV_EVENT_NONE;

        if (this.envCountdownActive) {
            if (!this.isConnected()) {
                this.cancelEnvironmentCapture();
                return event;
            }
            long rem = this.envCountdownEndMs - System.currentTimeMillis();
            if (rem <= 0L) {
                this.envCountdownActive = false;
                this.lastCountdownSec = -1;
                this.launchEnvironmentCaptureAsync();
                this.pendingEnvEvent = ENV_EVENT_NONE;
                return ENV_EVENT_CAPTURE_STARTED;
            }
            int secs = (int) Math.ceil(rem / 1000.0);
            if (secs != this.lastCountdownSec) {
                this.lastCountdownSec = secs;
                return ENV_EVENT_COUNTDOWN_TICK;
            }
        }

        boolean nowCaptured = this.environmentCaptured;
        if (nowCaptured && !this.prevEnvCapturedState) {
            this.prevEnvCapturedState = true;
            this.envCompletedAtMs = System.currentTimeMillis();
            return ENV_EVENT_CAPTURE_FINISHED;
        }
        if (!nowCaptured) {
            this.prevEnvCapturedState = false;
        }
        return event;
    }

    private void launchEnvironmentCaptureAsync() {
        if (this.envThreadRunning) {
            return;
        }
        this.envThreadRunning = true;
        // Cleared here rather than in the thread: a stale "true" would be polled as a finished capture
        this.environmentCaptured = false;
        this.prevEnvCapturedState = false;
        this.pendingEnvEvent = ENV_EVENT_CAPTURE_STARTED;
        Thread thread = new Thread(() -> {
            try {
                boolean ok = this.calibrateEnvironment();
                if (ok) {
                    this.envCompletedAtMs = System.currentTimeMillis();
                }
            } finally {
                this.envThreadRunning = false;
            }
        }, "bbsmocap-env-capture");
        thread.setDaemon(true);
        thread.start();
    }

    public void invalidateEnvironmentCapture() {
        this.environmentCaptured = false;
        this.envCountdownActive = false;
        this.prevEnvCapturedState = false;
        this.envCompletedAtMs = 0L;
    }

    public boolean requiresEnvironmentCapture() {
        return true;
    }

    /**
     * Only allows motion transmission and recording once the session environment
     * has been captured (when required by the device) and streaming is active.
     */
    public boolean canTransmitMotion() {
        return this.isStreaming() && (!this.requiresEnvironmentCapture() || this.environmentCaptured);
    }

    public boolean isDownloadingModel() {
        return false;
    }

    public float getModelDownloadProgress() {
        return 1.0f;
    }

    public boolean getPrimaryPreviewBytes(byte[] rgbaOut) {
        return false;
    }

    public int getPrimaryPreviewVersion() {
        return -1;
    }

    public boolean hasSecondaryPreview() {
        return false;
    }

    public boolean getSecondaryPreviewBytes(byte[] rgbaOut) {
        return false;
    }

    public int getSecondaryPreviewVersion() {
        return -1;
    }

    public boolean areCamerasSwapped() {
        return this.getConfig() != null && this.getConfig().getBoolean("swap_cameras", false);
    }

    public void swapCameras() {
        DeviceConfig cfg = this.getConfig();
        if (cfg != null) {
            cfg.set("swap_cameras", !cfg.getBoolean("swap_cameras", false));
        }
    }

    protected void setStatus(DeviceStatus status) {
        this.status = status;
    }

    protected void updatePose(MocapPose pose) {
        this.lastPose = pose;
        this.lastUpdateTime = System.currentTimeMillis();
        this.lostJoints.clear();
        if (pose != null) {
            this.lostJoints.addAll(pose.getLostJoints());
            this.trackingQuality = pose.getTrackingQuality();
            this.floorDetected = pose.hasFloor();
            this.cameraTiltDeg = pose.getCameraTiltDeg();
        }
    }

    public boolean isFloorDetected() {
        return this.floorDetected;
    }

    public float getCameraTiltDeg() {
        return this.cameraTiltDeg;
    }

    public String getActiveAiEngineName() {
        return this.activeAiEngineName;
    }

    protected void setActiveAiEngineName(String name) {
        this.activeAiEngineName = name != null ? name : "";
    }

    public void requestNeutralCalibration() {}

    public void resetNeutralCalibration() {}

    public boolean isNeutralCalibrated() {
        return false;
    }

    public long getNeutralCalibratedAtMs() {
        return 0L;
    }

    public boolean hasTimedOut() {
        if (this.lastUpdateTime == 0L) {
            return false;
        }
        return (System.currentTimeMillis() - this.lastUpdateTime) > 10000L;
    }

    public int getFPS() {
        return this.fps;
    }

    public float getProcessingTime() {
        return this.processingTime;
    }

    public float getTrackingQuality() {
        return this.trackingQuality;
    }

    public Set<String> getLostJoints() {
        return Collections.unmodifiableSet(this.lostJoints);
    }

    public boolean isJointLost(String jointName) {
        return this.lostJoints.contains(jointName);
    }

    public boolean isTrackingLost() {
        return this.lastPose == null || this.trackingQuality < 55.0f || this.lostJoints.size() >= 4;
    }

    public enum DeviceCategory {
        KINECT_XBOX_360,
        SMARTPHONE_LAN,
        WEBCAM,
        OTHER_USB,
        VIDEO_FILE,
        VIRTUAL
    }

    public enum DeviceStatus {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        STREAMING,
        CALIBRATING,
        ERROR
    }
}
