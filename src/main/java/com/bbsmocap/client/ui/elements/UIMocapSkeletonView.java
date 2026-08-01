package com.bbsmocap.client.ui.elements;

import com.bbsmocap.client.devices.WebcamMocapDevice;
import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.MocapDevice;
import mchorse.bbs_mod.graphics.texture.Texture;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.utils.Batcher2D;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.utils.resources.Pixels;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Map;

/**
 * Motion tracking preview.
 *
 * Displays the live video of the capture device (webcam) with the virtual
 * skeleton of the detected subject on top: joints are connected by
 * segments, every joint has a tracking point. A lost joint turns red, and
 * a red frame appears around the subject when the tracking is no longer
 * correct.
 */
public class UIMocapSkeletonView extends UIElement {

    private static final int COLOR_BACKGROUND = 0xFF101418;
    private static final int COLOR_BONE = 0xFFCCE8FF;
    private static final int COLOR_JOINT = 0xFF00E05A;
    private static final int COLOR_JOINT_LOST = 0xFFFF3030;
    private static final int COLOR_FRAME_LOST = 0xFFFF2020;

    private static final int GL_NEAREST = 9728;

    private MocapDevice device;
    private final Vector3f projected = new Vector3f();

    private Texture videoTexture;
    private int videoVersion = -1;
    private final byte[] videoBuffer = new byte[WebcamMocapDevice.PREVIEW_WIDTH * WebcamMocapDevice.PREVIEW_HEIGHT * 4];

    public UIMocapSkeletonView() {}

    public void setDevice(MocapDevice device) {
        this.device = device;
    }

    @Override
    public void render(UIContext context) {
        super.render(context);

        Area area = this.area;
        Batcher2D batcher = context.batcher;

        batcher.box(area.x, area.y, area.w, area.h, COLOR_BACKGROUND);

        this.renderVideo(area, batcher);

        MocapPose pose = this.device == null ? null : this.device.getLastPose();
        if (pose == null) {
            return;
        }

        float scale = Math.min(area.w, area.h) / 3.4f;
        float centerX = area.x + area.w / 2.0f;
        float centerY = area.y + area.h / 2.0f + 8.0f;

        for (Map.Entry<String, MocapBone> entry : pose.getBones().entrySet()) {
            MocapBone bone = entry.getValue();
            MocapBone parent = bone.getParent();
            if (parent == null) {
                continue;
            }

            float x1 = centerX + parent.getWorldPosition().x * scale;
            float y1 = centerY - parent.getWorldPosition().y * scale;
            float x2 = centerX + bone.getWorldPosition().x * scale;
            float y2 = centerY - bone.getWorldPosition().y * scale;

            batcher.line(x1, y1, x2, y2, 2.0f, COLOR_BONE);
        }

        for (Map.Entry<String, MocapBone> entry : pose.getBones().entrySet()) {
            MocapBone bone = entry.getValue();
            this.projected.set(bone.getWorldPosition());
            float x = centerX + this.projected.x * scale;
            float y = centerY - this.projected.y * scale;

            boolean lost = this.device != null && this.device.isJointLost(entry.getKey());
            int color = lost ? COLOR_JOINT_LOST : COLOR_JOINT;
            float radius = lost ? 5.0f : 3.0f;

            batcher.outlineCenter(x, y, radius, color);
        }

        if (this.device != null && this.device.isTrackingLost()) {
            int border = 4;
            batcher.outline(area.x + border / 2, area.y + border / 2, area.w - border, area.h - border, border, COLOR_FRAME_LOST);
        }
    }

    private void renderVideo(Area area, Batcher2D batcher) {
        if (!(this.device instanceof WebcamMocapDevice webcam)) {
            return;
        }

        int version = webcam.getPreviewVersion();
        if (version == this.videoVersion) {
            if (this.videoTexture != null) {
                batcher.fullTexturedBox(this.videoTexture, area.x, area.y, area.w, area.h);
            }
            return;
        }

        if (!webcam.getPreviewBytes(this.videoBuffer)) {
            return;
        }

        ByteBuffer direct = MemoryUtil.memAlloc(this.videoBuffer.length);
        direct.put(this.videoBuffer).rewind();
        Pixels pixels = new Pixels(direct, WebcamMocapDevice.PREVIEW_WIDTH, WebcamMocapDevice.PREVIEW_HEIGHT);

        if (this.videoTexture == null) {
            this.videoTexture = Texture.textureFromPixels(pixels, GL_NEAREST);
        } else {
            this.videoTexture.updateTexture(pixels);
        }

        this.videoVersion = version;
        batcher.fullTexturedBox(this.videoTexture, area.x, area.y, area.w, area.h);
    }
}
