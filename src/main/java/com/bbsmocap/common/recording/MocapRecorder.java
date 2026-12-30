package com.bbsmocap.common.recording;

import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;

import java.nio.file.Path;
import java.util.List;

/**
 * Records live poses from the active MocapDevice into a MocapClip (.mocap.json v2).
 */
public class MocapRecorder implements MocapDeviceManager.DeviceListener {

    private static MocapRecorder instance;

    private final MocapDeviceManager manager;
    private final MocapClip clip = new MocapClip();
    private volatile boolean recording;
    private MocapDevice source;
    private long startTimestampMs;

    public static synchronized MocapRecorder getInstance() {
        if (instance == null) {
            instance = new MocapRecorder(MocapDeviceManager.getInstance());
        }
        return instance;
    }

    public MocapRecorder(MocapDeviceManager manager) {
        this.manager = manager;
        this.manager.addListener(this);
    }

    public boolean isRecording() {
        return this.recording;
    }

    public int getFrameCount() {
        return this.clip.getFrameCount();
    }

    public long getDurationMs() {
        return this.recording ? Math.max(0L, System.currentTimeMillis() - this.startTimestampMs) : this.clip.getDurationMs();
    }

    public MocapClip getClip() {
        return this.clip;
    }

    public List<MocapPose> getFrames() {
        return this.clip.getFrames();
    }

    public synchronized boolean start() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || !active.canTransmitMotion()) {
            return false;
        }

        this.clip.clear();
        this.clip.setSourceDevice(active.getDeviceName());
        this.clip.setTargetFps(active.getConfig() != null ? active.getConfig().getInt("capture_fps", 30) : 30);
        this.source = active;
        this.startTimestampMs = System.currentTimeMillis();
        this.recording = true;
        return true;
    }

    public synchronized void stop() {
        this.recording = false;
    }

    public synchronized boolean save(Path file) {
        return this.clip.save(file);
    }

    public synchronized boolean load(Path file) {
        return this.clip.load(file);
    }

    @Override
    public synchronized void onDataReceived(MocapDevice device, MocapPose pose) {
        if (!this.recording || device != this.manager.getActiveDevice() || !device.canTransmitMotion()) {
            return;
        }

        MocapPose frame = pose.clonePose();
        long now = System.currentTimeMillis();
        frame.setTimestamp(now);
        frame.setTimeMs(Math.max(0L, now - this.startTimestampMs));
        this.clip.addFrame(frame);
    }

    @Override
    public synchronized void onDeviceDisconnected(MocapDevice device) {
        if (device == this.source) {
            this.stop();
        }
    }
}
