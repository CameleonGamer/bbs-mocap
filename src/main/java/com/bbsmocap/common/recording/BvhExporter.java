package com.bbsmocap.common.recording;

import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Exports a MocapClip to industry-standard Biovision Hierarchy (.bvh) format
 * (19 canonical joints, ZYX rotation order) for direct import into Blender,
 * Mixamo, Maya, or Unreal Engine.
 */
public final class BvhExporter {

    private BvhExporter() {}

    private static final class JointNode {
        final String name;
        final float ox, oy, oz;
        final float endX, endY, endZ;
        final List<JointNode> children = new ArrayList<>();

        JointNode(String name, float ox, float oy, float oz, float endX, float endY, float endZ) {
            this.name = name;
            this.ox = ox;
            this.oy = oy;
            this.oz = oz;
            this.endX = endX;
            this.endY = endY;
            this.endZ = endZ;
        }

        JointNode add(JointNode child) {
            this.children.add(child);
            return this;
        }
    }

    public static boolean export(MocapClip clip, Path file) {
        if (clip == null || clip.isEmpty() || file == null) {
            return false;
        }
        String content = serialize(clip);
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, content, StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    public static String serialize(MocapClip clip) {
        JointNode root = buildHierarchy();
        List<String> order = new ArrayList<>();
        collectJointOrder(root, order);

        StringBuilder sb = new StringBuilder(16384);
        sb.append("HIERARCHY\n");
        writeHierarchyNode(sb, root, 0, true);

        int fps = Math.max(10, Math.min(120, clip.getTargetFps()));
        float frameTimeSec = 1.0f / fps;
        long durationMs = clip.getDurationMs();
        int frameCount = Math.max(1, (int) Math.floor((durationMs / 1000.0) * fps) + 1);

        sb.append("MOTION\n");
        sb.append("Frames: ").append(frameCount).append('\n');
        sb.append(String.format(Locale.ROOT, "Frame Time: %.6f\n", frameTimeSec));

        Vector3f eulerRad = new Vector3f();
        Quaternionf qTmp = new Quaternionf();

        for (int f = 0; f < frameCount; f++) {
            long timeMs = frameCount == 1
                ? 0L
                : Math.min(durationMs, Math.round((f * 1000.0) / fps));
            MocapPose pose = clip.sampleFromStart(timeMs);

            for (int j = 0; j < order.size(); j++) {
                String jointName = order.get(j);
                MocapBone bone = pose != null ? pose.getBone(jointName) : null;
                if (j == 0) {
                    Vector3f pos = bone != null ? bone.getPosition() : new Vector3f();
                    sb.append(String.format(Locale.ROOT, "%.4f %.4f %.4f ", pos.x, pos.y + 0.92f, pos.z));
                }
                if (bone != null) {
                    qTmp.set(bone.getRotation()).normalize().getEulerAnglesZYX(eulerRad);
                } else {
                    eulerRad.zero();
                }
                double zDeg = Math.toDegrees(eulerRad.z);
                double yDeg = Math.toDegrees(eulerRad.y);
                double xDeg = Math.toDegrees(eulerRad.x);
                sb.append(String.format(Locale.ROOT, "%.3f %.3f %.3f", zDeg, yDeg, xDeg));
                if (j < order.size() - 1) {
                    sb.append(' ');
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static JointNode buildHierarchy() {
        JointNode pelvis = new JointNode(MocapJointId.PELVIS, 0.0f, 0.92f, 0.0f, 0, 0, 0);
        JointNode abdomen = new JointNode(MocapJointId.ABDOMEN, 0.0f, 0.14f, 0.0f, 0, 0, 0);
        JointNode torso = new JointNode(MocapJointId.TORSO, 0.0f, 0.16f, 0.0f, 0, 0, 0);
        JointNode neck = new JointNode(MocapJointId.NECK, 0.0f, 0.18f, 0.0f, 0, 0, 0);
        JointNode head = new JointNode(MocapJointId.HEAD, 0.0f, 0.10f, 0.0f, 0.0f, 0.18f, 0.0f);
        neck.add(head);

        JointNode lShoulder = new JointNode(MocapJointId.LEFT_SHOULDER, 0.06f, 0.14f, 0.0f, 0, 0, 0);
        JointNode lArm = new JointNode(MocapJointId.LEFT_ARM, 0.12f, 0.0f, 0.0f, 0, 0, 0);
        JointNode lForearm = new JointNode(MocapJointId.LEFT_FOREARM, 0.0f, -0.26f, 0.0f, 0, 0, 0);
        JointNode lHand = new JointNode(MocapJointId.LEFT_HAND, 0.0f, -0.24f, 0.0f, 0.0f, -0.10f, 0.0f);
        lForearm.add(lHand);
        lArm.add(lForearm);
        lShoulder.add(lArm);

        JointNode rShoulder = new JointNode(MocapJointId.RIGHT_SHOULDER, -0.06f, 0.14f, 0.0f, 0, 0, 0);
        JointNode rArm = new JointNode(MocapJointId.RIGHT_ARM, -0.12f, 0.0f, 0.0f, 0, 0, 0);
        JointNode rForearm = new JointNode(MocapJointId.RIGHT_FOREARM, 0.0f, -0.26f, 0.0f, 0, 0, 0);
        JointNode rHand = new JointNode(MocapJointId.RIGHT_HAND, 0.0f, -0.24f, 0.0f, 0.0f, -0.10f, 0.0f);
        rForearm.add(rHand);
        rArm.add(rForearm);
        rShoulder.add(rArm);

        torso.add(neck).add(lShoulder).add(rShoulder);
        abdomen.add(torso);
        pelvis.add(abdomen);

        JointNode lThigh = new JointNode(MocapJointId.LEFT_THIGH, 0.10f, -0.05f, 0.0f, 0, 0, 0);
        JointNode lLeg = new JointNode(MocapJointId.LEFT_LEG, 0.0f, -0.42f, 0.0f, 0, 0, 0);
        JointNode lFoot = new JointNode(MocapJointId.LEFT_FOOT, 0.0f, -0.40f, 0.0f, 0.0f, 0.0f, 0.14f);
        lLeg.add(lFoot);
        lThigh.add(lLeg);

        JointNode rThigh = new JointNode(MocapJointId.RIGHT_THIGH, -0.10f, -0.05f, 0.0f, 0, 0, 0);
        JointNode rLeg = new JointNode(MocapJointId.RIGHT_LEG, 0.0f, -0.42f, 0.0f, 0, 0, 0);
        JointNode rFoot = new JointNode(MocapJointId.RIGHT_FOOT, 0.0f, -0.40f, 0.0f, 0.0f, 0.0f, 0.14f);
        rLeg.add(rFoot);
        rThigh.add(rLeg);

        pelvis.add(lThigh).add(rThigh);
        return pelvis;
    }

    private static void collectJointOrder(JointNode node, List<String> out) {
        out.add(node.name);
        for (JointNode child : node.children) {
            collectJointOrder(child, out);
        }
    }

    private static void writeHierarchyNode(StringBuilder sb, JointNode node, int depth, boolean isRoot) {
        String indent = "  ".repeat(depth);
        String inner = "  ".repeat(depth + 1);
        sb.append(indent).append(isRoot ? "ROOT " : "JOINT ").append(node.name).append('\n');
        sb.append(indent).append("{\n");
        sb.append(String.format(Locale.ROOT, "%sOFFSET %.4f %.4f %.4f\n", inner, node.ox, node.oy, node.oz));
        if (isRoot) {
            sb.append(inner).append("CHANNELS 6 Xposition Yposition Zposition Zrotation Yrotation Xrotation\n");
        } else {
            sb.append(inner).append("CHANNELS 3 Zrotation Yrotation Xrotation\n");
        }
        if (node.children.isEmpty()) {
            sb.append(inner).append("End Site\n");
            sb.append(inner).append("{\n");
            sb.append(String.format(Locale.ROOT, "%s  OFFSET %.4f %.4f %.4f\n", inner, node.endX, node.endY, node.endZ));
            sb.append(inner).append("}\n");
        } else {
            for (JointNode child : node.children) {
                writeHierarchyNode(sb, child, depth + 1, false);
            }
        }
        sb.append(indent).append("}\n");
    }
}
