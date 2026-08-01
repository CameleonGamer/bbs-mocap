package com.bbsmocap.common.devices;

import com.bbsmocap.common.data.MocapPose;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Abstract base class for motion capture devices.
 * Handles connection, data streaming, and calibration.
 */
public abstract class MocapDevice {

    protected String deviceId;
    protected String deviceName;
    protected DeviceType type;
    protected DeviceStatus status;
    protected volatile MocapPose lastPose;
    protected long lastUpdateTime;

    /** Capture statistics */
    protected int fps;
    protected float processingTime;
    protected float trackingQuality;

    /** Joints whose tracking is currently lost */
    protected final Set<String> lostJoints;

    public MocapDevice(String deviceId, String deviceName, DeviceType type) {
        this.deviceId = deviceId;
        this.deviceName = deviceName;
        this.type = type;
        this.status = DeviceStatus.DISCONNECTED;
        this.lastUpdateTime = 0;
        this.fps = 0;
        this.processingTime = 0;
        this.trackingQuality = 100;
        this.lostJoints = new HashSet<>();
    }

    public abstract boolean connect();

    public abstract void disconnect();

    public abstract MocapPose pollData();

    public abstract boolean calibrate();

    public abstract boolean needsCalibration();

    public abstract DeviceConfig getConfig();

    public String getDeviceId() {
        return this.deviceId;
    }

    public String getDeviceName() {
        return this.deviceName;
    }

    public DeviceType getType() {
        return this.type;
    }

    public DeviceStatus getStatus() {
        return this.status;
    }

    public MocapPose getLastPose() {
        return this.lastPose;
    }

    public long getLastUpdateTime() {
        return this.lastUpdateTime;
    }

    public boolean isConnected() {
        return this.status == DeviceStatus.CONNECTED || this.status == DeviceStatus.STREAMING;
    }

    public boolean isStreaming() {
        return this.status == DeviceStatus.STREAMING;
    }

    protected void setStatus(DeviceStatus status) {
        this.status = status;
    }

    protected void updatePose(MocapPose pose) {
        this.lastPose = pose;
        this.lastUpdateTime = System.currentTimeMillis();
    }

    public boolean hasTimedOut() {
        if (this.lastUpdateTime == 0) {
            return false;
        }

        long currentTime = System.currentTimeMillis();
        return (currentTime - this.lastUpdateTime) > 5000;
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

    /**
     * Whether the subject is badly positioned in the field of view or a part
     * of the body is no longer correctly detected (red frame in the preview).
     */
    public boolean isTrackingLost() {
        return this.trackingQuality < 50;
    }

    @Override
    public String toString() {
        return String.format("MocapDevice{id='%s', name='%s', type=%s, status=%s}",
            this.deviceId, this.deviceName, this.type, this.status);
    }

    public enum DeviceType {
        NETWORK_STREAM,
        USB_SENSOR,
        VIRTUAL,
        FILE_PLAYBACK
    }

    public enum DeviceStatus {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        STREAMING,
        ERROR,
        CALIBRATING
    }
}
