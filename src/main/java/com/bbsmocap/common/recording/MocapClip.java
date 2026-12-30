package com.bbsmocap.common.recording;

import com.bbsmocap.common.data.DataFiles;
import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapPose;
import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.data.types.MapType;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Motion capture recording clip (.mocap.json schema v2, backward-compatible with v1).
 *
 * Stores relative timestamps in milliseconds, source metadata, and frames, and
 * provides editing operations for the Mocap Editor (cut portion, delete section,
 * shorten recording, speed up / slow down).
 */
public class MocapClip {

    public static final int FORMAT_VERSION = 2;

    private String sourceDevice = "unknown";
    private int targetFps = 30;
    private float playbackSpeed = 1.0f;
    private final List<MocapPose> frames = new ArrayList<>();

    public String getSourceDevice() {
        return this.sourceDevice;
    }

    public void setSourceDevice(String sourceDevice) {
        this.sourceDevice = sourceDevice != null ? sourceDevice : "unknown";
    }

    public int getTargetFps() {
        return this.targetFps;
    }

    public void setTargetFps(int targetFps) {
        this.targetFps = Math.max(1, targetFps);
    }

    public float getPlaybackSpeed() {
        return this.playbackSpeed;
    }

    public List<MocapPose> getFrames() {
        return this.frames;
    }

    public int getFrameCount() {
        return this.frames.size();
    }

    public boolean isEmpty() {
        return this.frames.isEmpty();
    }

    public long getDurationMs() {
        if (this.frames.isEmpty()) {
            return 0L;
        }
        return Math.max(0L, this.frames.get(this.frames.size() - 1).getTimeMs());
    }

    public void clear() {
        this.frames.clear();
        this.playbackSpeed = 1.0f;
    }

    public void addFrame(MocapPose pose) {
        this.frames.add(pose.clonePose());
    }

    /**
     * Samples the pose at the given relative time in milliseconds with SLERP/LERP interpolation.
     */
    public MocapPose sampleAt(long timeMs) {
        if (this.frames.isEmpty()) {
            return null;
        }
        if (this.frames.size() == 1 || timeMs <= this.frames.get(0).getTimeMs()) {
            return this.frames.get(0).clonePose();
        }
        MocapPose last = this.frames.get(this.frames.size() - 1);
        if (timeMs >= last.getTimeMs()) {
            return last.clonePose();
        }

        int low = 0;
        int high = this.frames.size() - 1;
        while (low + 1 < high) {
            int mid = (low + high) >>> 1;
            if (this.frames.get(mid).getTimeMs() <= timeMs) {
                low = mid;
            } else {
                high = mid;
            }
        }

        MocapPose a = this.frames.get(low);
        MocapPose b = this.frames.get(high);
        long span = Math.max(1L, b.getTimeMs() - a.getTimeMs());
        float factor = (float) (timeMs - a.getTimeMs()) / (float) span;

        MocapPose sampled = a.clonePose();
        sampled.interpolate(b, Math.max(0.0f, Math.min(1.0f, factor)));
        return sampled;
    }

    /**
     * Same as sampleAt(), with the pelvis moving relative to its place on the first frame. Recorded X/Z
     * are relative to where tracking began, so using them directly makes the actor jump at the start
     * of the take. Y stays relative to the ground.
     */
    public MocapPose sampleFromStart(long timeMs) {
        MocapPose sampled = this.sampleAt(timeMs);
        if (sampled != null) {
            MocapBone start = this.frames.get(0).getBone(MocapJointId.PELVIS);
            MocapBone pelvis = sampled.getBone(MocapJointId.PELVIS);
            if (start != null && pelvis != null) {
                pelvis.getPosition().sub(start.getPosition().x, 0.0f, start.getPosition().z);
            }
        }
        return sampled;
    }

    /**
     * Keeps only the frames inside [startMs, endMs] and resets start to 0 ms.
     */
    public boolean cutPortion(long startMs, long endMs) {
        if (this.frames.isEmpty() || endMs <= startMs) {
            return false;
        }

        List<MocapPose> kept = new ArrayList<>();
        for (MocapPose pose : this.frames) {
            long t = pose.getTimeMs();
            if (t >= startMs && t <= endMs) {
                MocapPose clone = pose.clonePose();
                clone.setTimeMs(t - startMs);
                kept.add(clone);
            }
        }

        if (kept.isEmpty()) {
            return false;
        }

        this.frames.clear();
        this.frames.addAll(kept);
        this.normalizeStartTime();
        return true;
    }

    /**
     * Removes frames inside [startMs, endMs] and shifts subsequent frames seamlessly.
     */
    public boolean deleteSection(long startMs, long endMs) {
        if (this.frames.isEmpty() || endMs <= startMs) {
            return false;
        }

        long removedSpan = endMs - startMs;
        List<MocapPose> result = new ArrayList<>();
        for (MocapPose pose : this.frames) {
            long t = pose.getTimeMs();
            if (t < startMs) {
                result.add(pose.clonePose());
            } else if (t > endMs) {
                MocapPose clone = pose.clonePose();
                clone.setTimeMs(Math.max(0L, t - removedSpan));
                result.add(clone);
            }
        }

        if (result.isEmpty() || result.size() == this.frames.size()) {
            return false;
        }

        this.frames.clear();
        this.frames.addAll(result);
        this.normalizeStartTime();
        return true;
    }

    /**
     * Shortens the recording from the end so its duration does not exceed maxDurationMs.
     */
    public boolean shorten(long maxDurationMs) {
        if (this.frames.isEmpty() || maxDurationMs <= 0L) {
            return false;
        }
        return this.cutPortion(0L, maxDurationMs);
    }

    /**
     * Speeds up (> 1.0) or slows down (< 1.0) the recording timestamps.
     */
    public boolean scaleSpeed(float multiplier) {
        if (this.frames.isEmpty() || multiplier <= 0.01f) {
            return false;
        }

        for (MocapPose pose : this.frames) {
            pose.setTimeMs(Math.round(pose.getTimeMs() / multiplier));
        }
        this.playbackSpeed *= multiplier;
        return true;
    }

    /**
     * Mirrors the entire clip across the sagittal YZ plane and swaps left/right limbs.
     */
    public boolean mirrorLeftRight() {
        if (this.frames.isEmpty()) {
            return false;
        }
        String[][] pairs = {
            {com.bbsmocap.common.data.MocapJointId.LEFT_SHOULDER, com.bbsmocap.common.data.MocapJointId.RIGHT_SHOULDER},
            {com.bbsmocap.common.data.MocapJointId.LEFT_ARM, com.bbsmocap.common.data.MocapJointId.RIGHT_ARM},
            {com.bbsmocap.common.data.MocapJointId.LEFT_FOREARM, com.bbsmocap.common.data.MocapJointId.RIGHT_FOREARM},
            {com.bbsmocap.common.data.MocapJointId.LEFT_HAND, com.bbsmocap.common.data.MocapJointId.RIGHT_HAND},
            {com.bbsmocap.common.data.MocapJointId.LEFT_THIGH, com.bbsmocap.common.data.MocapJointId.RIGHT_THIGH},
            {com.bbsmocap.common.data.MocapJointId.LEFT_LEG, com.bbsmocap.common.data.MocapJointId.RIGHT_LEG},
            {com.bbsmocap.common.data.MocapJointId.LEFT_FOOT, com.bbsmocap.common.data.MocapJointId.RIGHT_FOOT}
        };
        String[] centerJoints = {
            com.bbsmocap.common.data.MocapJointId.PELVIS,
            com.bbsmocap.common.data.MocapJointId.ABDOMEN,
            com.bbsmocap.common.data.MocapJointId.TORSO,
            com.bbsmocap.common.data.MocapJointId.NECK,
            com.bbsmocap.common.data.MocapJointId.HEAD
        };

        for (MocapPose pose : this.frames) {
            for (String cj : centerJoints) {
                com.bbsmocap.common.data.MocapBone b = pose.getBone(cj);
                if (b != null) {
                    mirrorBoneInPlace(b);
                }
            }
            for (String[] pair : pairs) {
                com.bbsmocap.common.data.MocapBone left = pose.getBone(pair[0]);
                com.bbsmocap.common.data.MocapBone right = pose.getBone(pair[1]);
                if (left != null && right != null) {
                    com.bbsmocap.common.data.MocapBone leftCopy = left.cloneBone();
                    com.bbsmocap.common.data.MocapBone rightCopy = right.cloneBone();
                    mirrorBoneInPlace(leftCopy);
                    mirrorBoneInPlace(rightCopy);
                    left.copy(rightCopy);
                    right.copy(leftCopy);
                } else if (left != null) {
                    mirrorBoneInPlace(left);
                } else if (right != null) {
                    mirrorBoneInPlace(right);
                }
            }
            java.util.Set<String> newLost = new java.util.LinkedHashSet<>();
            for (com.bbsmocap.common.data.MocapBone b : pose.getBones().values()) {
                if (b.isLost()) {
                    newLost.add(b.getName());
                }
            }
            pose.setLostJoints(newLost);
            if (pose.hasSubjectBounds()) {
                float minX = 1.0f - pose.getBoundMaxX();
                float maxX = 1.0f - pose.getBoundMinX();
                pose.setSubjectBounds(minX, pose.getBoundMinY(), maxX, pose.getBoundMaxY());
            }
        }
        return true;
    }

    private static void mirrorBoneInPlace(com.bbsmocap.common.data.MocapBone bone) {
        org.joml.Vector3f p = bone.getPosition();
        bone.setPosition(-p.x, p.y, p.z);
        org.joml.Vector3f wp = bone.getWorldPosition3D();
        bone.setWorldPosition3D(-wp.x, wp.y, wp.z);
        org.joml.Quaternionf q = bone.getRotation();
        bone.setRotation(q.x, -q.y, -q.z, q.w);
        if (bone.hasPreviewPos()) {
            bone.setPreviewNormalizedPos(1.0f - bone.getPreviewNormalizedPos().x, bone.getPreviewNormalizedPos().y);
        }
    }

    /**
     * Applies temporal [0.25, 0.5, 0.25] SLERP/LERP smoothing across frames
     * to remove high-frequency jitter without changing clip timing.
     */
    public boolean smoothClip(int passes) {
        if (this.frames.size() < 3 || passes <= 0) {
            return false;
        }
        int safePasses = Math.min(8, passes);
        for (int pass = 0; pass < safePasses; pass++) {
            List<MocapPose> src = new ArrayList<>(this.frames.size());
            for (MocapPose p : this.frames) {
                src.add(p.clonePose());
            }
            for (int i = 1; i < src.size() - 1; i++) {
                MocapPose prev = src.get(i - 1);
                MocapPose curr = src.get(i);
                MocapPose next = src.get(i + 1);

                MocapPose avgNeighbors = prev.clonePose();
                avgNeighbors.interpolate(next, 0.5f);

                MocapPose smoothed = curr.clonePose();
                smoothed.interpolate(avgNeighbors, 0.5f);
                smoothed.setTimeMs(curr.getTimeMs());
                smoothed.setTimestamp(curr.getTimestamp());
                this.frames.set(i, smoothed);
            }
        }
        return true;
    }

    public MocapClip cloneClip() {
        MocapClip copy = new MocapClip();
        copy.sourceDevice = this.sourceDevice;
        copy.targetFps = this.targetFps;
        copy.playbackSpeed = this.playbackSpeed;
        for (MocapPose pose : this.frames) {
            copy.frames.add(pose.clonePose());
        }
        return copy;
    }

    private void normalizeStartTime() {
        if (this.frames.isEmpty()) {
            return;
        }
        long base = this.frames.get(0).getTimeMs();
        if (base != 0L) {
            for (MocapPose pose : this.frames) {
                pose.setTimeMs(Math.max(0L, pose.getTimeMs() - base));
            }
        }
    }

    public MapType toData() {
        MapType root = new MapType();
        root.putInt("Version", FORMAT_VERSION);
        root.putString("Format", "bbsmocap");
        root.putString("SourceDevice", this.sourceDevice);
        root.putInt("TargetFps", this.targetFps);
        root.putFloat("PlaybackSpeed", this.playbackSpeed);
        root.putLong("DurationMs", this.getDurationMs());

        ListType framesList = new ListType();
        for (MocapPose pose : this.frames) {
            framesList.add(pose.toData());
        }
        root.put("Frames", framesList);
        return root;
    }

    public boolean fromData(MapType root) {
        if (root == null) {
            return false;
        }

        int version = root.getInt("Version", 0);
        if (version != 1 && version != FORMAT_VERSION) {
            return false;
        }

        this.frames.clear();
        this.sourceDevice = root.getString("SourceDevice", "unknown");
        this.targetFps = Math.max(1, root.getInt("TargetFps", 30));
        this.playbackSpeed = root.getFloat("PlaybackSpeed", 1.0f);

        ListType framesList = root.getList("Frames");
        if (framesList != null) {
            long firstEpoch = -1L;
            for (BaseType frameData : framesList) {
                MocapPose pose = new MocapPose();
                pose.fromData(frameData);

                if (version == 1) {
                    if (firstEpoch < 0L) {
                        firstEpoch = pose.getTimestamp();
                    }
                    pose.setTimeMs(Math.max(0L, pose.getTimestamp() - firstEpoch));
                }

                this.frames.add(pose);
            }
        }

        this.normalizeStartTime();
        return true;
    }

    public boolean save(Path file) {
        return DataFiles.writeMap(file, this.toData());
    }

    /**
     * Loads a clip. A missing or damaged file returns false and leaves this clip untouched.
     */
    public boolean load(Path file) {
        MapType root = DataFiles.readMap(file);
        if (root == null) {
            return false;
        }
        MocapClip loaded = new MocapClip();
        try {
            if (!loaded.fromData(root)) {
                return false;
            }
        } catch (RuntimeException e) {
            System.err.println("[bbsmocap] Damaged recording " + file + ": " + e);
            return false;
        }
        this.sourceDevice = loaded.sourceDevice;
        this.targetFps = loaded.targetFps;
        this.playbackSpeed = loaded.playbackSpeed;
        this.frames.clear();
        this.frames.addAll(loaded.frames);
        return true;
    }
}
