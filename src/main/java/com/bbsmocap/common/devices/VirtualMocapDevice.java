package com.bbsmocap.common.devices;

import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;

/**
 * Optional synthetic 3D test device (disabled by default via BBS settings).
 * Generates canonical 19-joint 3D poses and synthetic preview frames so the
 * full pipeline can be tested without physical camera hardware.
 */
public class VirtualMocapDevice extends MocapDevice {

    public static final String DEVICE_ID = "virtual_test";

    private final DeviceConfig config = new DeviceConfig();
    private float time;
    private long lastPollMs;

    private final byte[] previewBuffer = new byte[PREVIEW_WIDTH * PREVIEW_HEIGHT * 4];
    private volatile int previewVersion;

    public VirtualMocapDevice() {
        super(DEVICE_ID, "Virtual Test Device", DeviceCategory.VIRTUAL);
        this.config.set("capture_fps", 30);
        this.config.set("motion_type", "walk");
        this.config.set("walk_speed", 1.0f);
        this.config.set("brightness", 0.5f);
        this.config.set("contrast", 0.5f);
        this.config.set("saturation", 0.5f);
    }

    @Override
    public boolean connect() {
        this.status = DeviceStatus.STREAMING;
        this.lastPollMs = System.currentTimeMillis();
        this.renderSyntheticPreview();
        return true;
    }

    @Override
    public void disconnect() {
        this.status = DeviceStatus.DISCONNECTED;
        this.time = 0.0f;
        this.lastPose = null;
    }

    @Override
    public boolean calibrateEnvironment() {
        this.environmentCapturing = true;
        this.environmentCaptureProgress = 1.0f;
        this.environmentCaptured = true;
        this.environmentCapturing = false;
        return true;
    }

    @Override
    public MocapPose pollData() {
        if (!this.isStreaming()) {
            return null;
        }

        long now = System.currentTimeMillis();
        int targetFps = Math.max(5, Math.min(120, this.config.getInt("capture_fps", 30)));
        long minDeltaMs = 1000L / targetFps;
        if (now - this.lastPollMs < minDeltaMs) {
            return null;
        }

        float dt = Math.min(0.1f, Math.max(0.001f, (now - this.lastPollMs) / 1000.0f));
        this.lastPollMs = now;
        this.time += dt;
        this.fps = targetFps;
        this.processingTime = 1.2f;

        MocapPose pose = MocapPose.createCanonicalSkeleton();
        String motion = this.config.getString("motion_type", "walk");
        float speed = this.config.getFloat("walk_speed", 1.0f);

        switch (motion) {
            case "idle" -> this.applyIdle(pose);
            case "run" -> this.applyWalkOrRun(pose, speed * 1.6f, true);
            default -> this.applyWalkOrRun(pose, speed, false);
        }

        MocapBone root = pose.getBone(MocapJointId.PELVIS);
        updateWorldPositions(root, root.getWorldPosition3D(), new Quaternionf());

        // Compute normalized 2D preview positions from 3D world coords
        for (Map.Entry<String, MocapBone> entry : pose.getBones().entrySet()) {
            MocapBone bone = entry.getValue();
            float nx = 0.5f + bone.getWorldPosition3D().x * 0.45f;
            float ny = 0.90f - bone.getWorldPosition3D().y * 0.44f;
            bone.setPreviewNormalizedPos(nx, ny);
        }
        pose.setSubjectBounds(0.28f, 0.12f, 0.72f, 0.92f);
        pose.setTrackingQuality(98.0f);
        pose.setTimestamp(now);

        this.updatePose(pose);
        this.renderSyntheticPreview();
        return pose;
    }

    /** Forward kinematics: the skeleton starts in rest pose, its joints must follow the new rotations. */
    private static void updateWorldPositions(MocapBone bone, Vector3f worldPos, Quaternionf parentRot) {
        bone.setWorldPosition3D(worldPos);
        Quaternionf worldRot = new Quaternionf(parentRot).mul(bone.getRotation());
        for (MocapBone child : bone.getChildren().values()) {
            Vector3f childPos = worldRot.transform(new Vector3f(child.getPosition())).add(worldPos);
            updateWorldPositions(child, childPos, worldRot);
        }
    }

    private void applyIdle(MocapPose pose) {
        float breath = (float) Math.sin(this.time * 2.2f);
        setRot(pose, MocapJointId.TORSO, breath * 0.04f, 0f, 0f);
        setRot(pose, MocapJointId.HEAD, 0.03f * breath, 0.15f * (float) Math.sin(this.time * 0.8f), 0f);
    }

    private void applyWalkOrRun(MocapPose pose, float speed, boolean running) {
        float phase = this.time * 3.5f * speed;
        float legAmp = running ? 0.72f : 0.45f;
        float armAmp = running ? 0.65f : 0.35f;

        MocapBone pelvis = pose.getBone(MocapJointId.PELVIS);
        if (pelvis != null) {
            pelvis.getPosition().y = Math.abs((float) Math.sin(phase)) * (running ? 0.10f : 0.04f);
            pelvis.getWorldPosition3D().y += pelvis.getPosition().y;
            if (running) {
                pelvis.getRotation().rotateX(0.15f);
            }
        }

        float lSwing = (float) Math.sin(phase);
        float rSwing = (float) Math.sin(phase + Math.PI);

        // Canonical world (+X=CharLeft, +Y=Up, +Z=Forward): forward leg/arm swing is rotateX(-angle)
        setRot(pose, MocapJointId.LEFT_THIGH, -lSwing * legAmp, 0f, 0f);
        setRot(pose, MocapJointId.LEFT_LEG, Math.max(0f, lSwing) * (running ? 1.0f : 0.55f), 0f, 0f);
        setRot(pose, MocapJointId.RIGHT_THIGH, -rSwing * legAmp, 0f, 0f);
        setRot(pose, MocapJointId.RIGHT_LEG, Math.max(0f, rSwing) * (running ? 1.0f : 0.55f), 0f, 0f);

        setRot(pose, MocapJointId.LEFT_ARM, -rSwing * armAmp, 0f, 0f);
        setRot(pose, MocapJointId.LEFT_FOREARM, -(running ? 0.9f : 0.35f + Math.max(0f, rSwing) * 0.25f), 0f, 0f);
        setRot(pose, MocapJointId.RIGHT_ARM, -lSwing * armAmp, 0f, 0f);
        setRot(pose, MocapJointId.RIGHT_FOREARM, -(running ? 0.9f : 0.35f + Math.max(0f, lSwing) * 0.25f), 0f, 0f);
    }

    private static void setRot(MocapPose pose, String name, float rx, float ry, float rz) {
        MocapBone bone = pose.getBone(name);
        if (bone != null) {
            Quaternionf q = new Quaternionf().rotateZ(rz).rotateY(ry).rotateX(rx);
            bone.setRotation(q);
        }
    }

    private void renderSyntheticPreview() {
        float b = this.config.getFloat("brightness", 0.5f);
        byte shade = (byte) Math.max(12, Math.min(90, Math.round(24 + b * 40)));
        for (int i = 0; i < this.previewBuffer.length; i += 4) {
            this.previewBuffer[i] = shade;
            this.previewBuffer[i + 1] = (byte) Math.min(255, shade + 6);
            this.previewBuffer[i + 2] = (byte) Math.min(255, shade + 14);
            this.previewBuffer[i + 3] = (byte) 255;
        }
        this.previewVersion++;
    }

    @Override
    public boolean getPrimaryPreviewBytes(byte[] rgbaOut) {
        if (rgbaOut.length != this.previewBuffer.length) {
            return false;
        }
        System.arraycopy(this.previewBuffer, 0, rgbaOut, 0, this.previewBuffer.length);
        return true;
    }

    @Override
    public int getPrimaryPreviewVersion() {
        return this.previewVersion;
    }

    @Override
    public DeviceConfig getConfig() {
        return this.config;
    }
}
