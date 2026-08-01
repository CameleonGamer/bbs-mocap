package com.bbsmocap.common.devices;

import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapPose;
import org.joml.Quaternionf;

import java.util.Random;

/**
 * Virtual test device for development and testing.
 * Generates synthetic motion capture data (idle/walk/run/jump cycles).
 */
public class VirtualMocapDevice extends MocapDevice {

    private float time;
    private final DeviceConfig config;
    private final Random random;

    public VirtualMocapDevice(String deviceId, String deviceName) {
        super(deviceId, deviceName, DeviceType.VIRTUAL);
        this.config = new DeviceConfig();
        this.time = 0;
        this.random = new Random();

        this.config.set("frequency", 60);
        this.config.set("motion_type", "walk");
        this.config.set("walk_speed", 1.0f);
        this.config.set("brightness", 0.5f);
        this.config.set("contrast", 0.5f);
        this.config.set("saturation", 0.5f);
    }

    @Override
    public boolean connect() {
        this.status = DeviceStatus.CONNECTING;

        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        this.status = DeviceStatus.STREAMING;
        return true;
    }

    @Override
    public void disconnect() {
        this.status = DeviceStatus.DISCONNECTED;
        this.time = 0;
    }

    @Override
    public MocapPose pollData() {
        if (!this.isStreaming()) {
            return null;
        }

        MocapPose pose = MocapPose.createHumanoidSkeleton();

        String motionType = this.config.getString("motion_type", "walk");
        float speed = this.config.getFloat("walk_speed", 1.0f);

        switch (motionType) {
            case "idle":
                this.generateIdleMotion(pose);
                break;
            case "run":
                this.generateRunningMotion(pose, speed);
                break;
            case "walk":
            default:
                this.generateWalkingMotion(pose, speed);
                break;
        }

        float frequency = this.config.getFloat("frequency", 60.0f);
        this.time += 1.0f / frequency;

        this.simulateStatistics(frequency);

        this.updatePose(pose);

        return pose;
    }

    private void simulateStatistics(float frequency) {
        this.fps = Math.round(frequency + (this.random.nextFloat() - 0.5f) * 4.0f);
        this.processingTime = 4.0f + this.random.nextFloat() * 8.0f;

        float drift = (float) Math.sin(this.time * 0.7f) * 8.0f;
        this.trackingQuality = Math.max(0, Math.min(100, 92.0f + drift + (this.random.nextFloat() - 0.5f) * 4.0f));

        this.lostJoints.clear();

        if (this.trackingQuality < 45) {
            this.lostJoints.add("left_hand");
            this.lostJoints.add("right_hand");
        } else if (this.trackingQuality < 65) {
            this.lostJoints.add("right_hand");
        }
    }

    @Override
    public boolean calibrate() {
        this.status = DeviceStatus.CALIBRATING;

        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        this.status = DeviceStatus.STREAMING;
        return true;
    }

    @Override
    public boolean needsCalibration() {
        return false;
    }

    @Override
    public DeviceConfig getConfig() {
        return this.config;
    }

    private void generateIdleMotion(MocapPose pose) {
        float breathe = (float) Math.sin(this.time * 2.0f) * 0.02f;

        MocapBone chest = pose.getBone("chest");
        if (chest != null) {
            chest.getPosition().y += breathe;

            Quaternionf rotation = new Quaternionf();
            rotation.rotateX(breathe * 0.5f);
            chest.setRotation(rotation);
        }

        MocapBone head = pose.getBone("head");
        if (head != null) {
            Quaternionf headRot = new Quaternionf();
            headRot.rotateY((float) Math.sin(this.time * 0.5f) * 0.1f);
            head.setRotation(headRot);
        }
    }

    private void generateWalkingMotion(MocapPose pose, float speed) {
        float cycle = this.time * 3.0f;
        float cycleOffset = cycle + (float) Math.PI;

        MocapBone root = pose.getBone("root");
        if (root != null) {
            float bobbing = (float) Math.abs(Math.sin(cycle)) * 0.05f;
            root.getPosition().y -= bobbing;
        }

        this.swingLeg(pose, "left_thigh", cycle, speed);
        this.swingLeg(pose, "right_thigh", cycleOffset, speed);
        this.swingArm(pose, "left_arm", cycleOffset, speed);
        this.swingArm(pose, "right_arm", cycle, speed);
    }

    private void generateRunningMotion(MocapPose pose, float speed) {
        float cycle = this.time * 5.0f;
        float cycleOffset = cycle + (float) Math.PI;

        MocapBone root = pose.getBone("root");
        if (root != null) {
            float bobbing = (float) Math.abs(Math.sin(cycle)) * 0.1f;
            root.getPosition().y -= bobbing;

            Quaternionf rotation = new Quaternionf();
            rotation.rotateX(0.2f);
            root.setRotation(rotation);
        }

        this.swingLeg(pose, "left_thigh", cycle, speed * 1.6f);
        this.swingLeg(pose, "right_thigh", cycleOffset, speed * 1.6f);
        this.swingArm(pose, "left_arm", cycleOffset, speed * 1.2f);
        this.swingArm(pose, "right_arm", cycle, speed * 1.2f);
    }

    private void swingLeg(MocapPose pose, String boneName, float cycle, float speed) {
        MocapBone bone = pose.getBone(boneName);
        if (bone != null) {
            Quaternionf rotation = new Quaternionf();
            rotation.rotateX((float) Math.sin(cycle) * 0.5f * speed);
            bone.setRotation(rotation);
        }
    }

    private void swingArm(MocapPose pose, String boneName, float cycle, float speed) {
        MocapBone bone = pose.getBone(boneName);
        if (bone != null) {
            Quaternionf rotation = new Quaternionf();
            rotation.rotateX((float) Math.sin(cycle) * 0.3f * speed);
            bone.setRotation(rotation);
        }
    }
}
