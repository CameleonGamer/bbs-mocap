package com.bbsmocap.common.data;

import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.data.types.MapType;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * Represents a complete skeleton pose for motion capture.
 * Contains all bones in the skeleton with their transforms.
 */
public class MocapPose {

    private final Map<String, MocapBone> bones;
    private String rootBoneName;
    private long timestamp;

    public MocapPose() {
        this.bones = new HashMap<>();
        this.timestamp = System.currentTimeMillis();
    }

    public MocapPose(long timestamp) {
        this.bones = new HashMap<>();
        this.timestamp = timestamp;
    }

    public MocapBone addBone(String name) {
        MocapBone bone = new MocapBone(name);
        this.bones.put(name, bone);

        if (this.rootBoneName == null) {
            this.rootBoneName = name;
        }

        return bone;
    }

    public MocapBone addBone(String name, Vector3f position, Quaternionf rotation) {
        MocapBone bone = new MocapBone(name, position, rotation);
        this.bones.put(name, bone);

        if (this.rootBoneName == null) {
            this.rootBoneName = name;
        }

        return bone;
    }

    public void removeBone(String name) {
        MocapBone bone = this.bones.remove(name);
        if (bone != null && bone.getParent() != null) {
            bone.getParent().removeChild(name);
        }
    }

    public MocapBone getBone(String name) {
        return this.bones.get(name);
    }

    public boolean hasBone(String name) {
        return this.bones.containsKey(name);
    }

    public Map<String, MocapBone> getBones() {
        return this.bones;
    }

    public MocapBone getRootBone() {
        return this.rootBoneName != null ? this.bones.get(this.rootBoneName) : null;
    }

    public void setRootBone(String name) {
        if (this.bones.containsKey(name)) {
            this.rootBoneName = name;
        }
    }

    public long getTimestamp() {
        return this.timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public void copy(MocapPose other) {
        this.bones.clear();
        this.rootBoneName = other.rootBoneName;
        this.timestamp = other.timestamp;

        for (Map.Entry<String, MocapBone> entry : other.bones.entrySet()) {
            this.bones.put(entry.getKey(), entry.getValue().cloneBone());
        }

        for (Map.Entry<String, MocapBone> entry : other.bones.entrySet()) {
            MocapBone originalBone = entry.getValue();
            if (originalBone.getParent() != null) {
                MocapBone copiedBone = this.bones.get(entry.getKey());
                MocapBone copiedParent = this.bones.get(originalBone.getParent().getName());
                if (copiedBone != null && copiedParent != null) {
                    copiedBone.setParent(copiedParent);
                }
            }
        }
    }

    public void interpolate(MocapPose other, float factor) {
        for (Map.Entry<String, MocapBone> entry : this.bones.entrySet()) {
            MocapBone otherBone = other.getBone(entry.getKey());
            if (otherBone != null) {
                entry.getValue().interpolate(otherBone, factor);
            }
        }

        this.timestamp = (long) (this.timestamp + (other.timestamp - this.timestamp) * factor);
    }

    public MocapPose clonePose() {
        MocapPose clone = new MocapPose(this.timestamp);
        clone.copy(this);
        return clone;
    }

    public BaseType toData() {
        MapType map = new MapType();

        map.putLong("Timestamp", this.timestamp);

        if (this.rootBoneName != null) {
            map.putString("RootBone", this.rootBoneName);
        }

        ListType bonesList = new ListType();
        for (Map.Entry<String, MocapBone> entry : this.bones.entrySet()) {
            bonesList.add(entry.getValue().toData());
        }
        map.put("Bones", bonesList);

        return map;
    }

    public void fromData(BaseType data) {
        if (data == null || !data.isMap()) {
            return;
        }

        MapType map = data.asMap();
        this.bones.clear();

        this.timestamp = map.getLong("Timestamp", System.currentTimeMillis());
        this.rootBoneName = map.has("RootBone") ? map.getString("RootBone") : null;

        ListType bonesList = map.getList("Bones");
        if (bonesList != null) {
            for (BaseType boneData : bonesList) {
                if (boneData.isMap()) {
                    MocapBone bone = MocapBone.fromData(boneData.asMap());
                    this.bones.put(bone.getName(), bone);
                }
            }
        }

        // Rebuild hierarchy
        if (bonesList != null) {
            for (BaseType boneData : bonesList) {
                if (boneData.isMap()) {
                    MapType boneMap = boneData.asMap();
                    String name = boneMap.getString("Name", "");
                    if (boneMap.has("Parent")) {
                        String parentName = boneMap.getString("Parent", "");
                        MocapBone bone = this.bones.get(name);
                        MocapBone parent = this.bones.get(parentName);
                        if (bone != null && parent != null) {
                            bone.setParent(parent);
                        }
                    }
                }
            }
        }
    }

    /**
     * Create a standard humanoid skeleton structure
     */
    public static MocapPose createHumanoidSkeleton() {
        MocapPose pose = new MocapPose();

        MocapBone root = pose.addBone("root", new Vector3f(0, 0, 0), new Quaternionf().identity());

        MocapBone spine = pose.addBone("spine", new Vector3f(0, 1, 0), new Quaternionf().identity());
        spine.setParent(root);

        MocapBone chest = pose.addBone("chest", new Vector3f(0, 0.5f, 0), new Quaternionf().identity());
        chest.setParent(spine);

        MocapBone neck = pose.addBone("neck", new Vector3f(0, 0.3f, 0), new Quaternionf().identity());
        neck.setParent(chest);

        MocapBone head = pose.addBone("head", new Vector3f(0, 0.2f, 0), new Quaternionf().identity());
        head.setParent(neck);

        MocapBone leftShoulder = pose.addBone("left_shoulder", new Vector3f(-0.3f, 0.2f, 0), new Quaternionf().identity());
        leftShoulder.setParent(chest);

        MocapBone leftArm = pose.addBone("left_arm", new Vector3f(-0.3f, 0, 0), new Quaternionf().identity());
        leftArm.setParent(leftShoulder);

        MocapBone leftForearm = pose.addBone("left_forearm", new Vector3f(-0.3f, 0, 0), new Quaternionf().identity());
        leftForearm.setParent(leftArm);

        MocapBone leftHand = pose.addBone("left_hand", new Vector3f(-0.2f, 0, 0), new Quaternionf().identity());
        leftHand.setParent(leftForearm);

        MocapBone rightShoulder = pose.addBone("right_shoulder", new Vector3f(0.3f, 0.2f, 0), new Quaternionf().identity());
        rightShoulder.setParent(chest);

        MocapBone rightArm = pose.addBone("right_arm", new Vector3f(0.3f, 0, 0), new Quaternionf().identity());
        rightArm.setParent(rightShoulder);

        MocapBone rightForearm = pose.addBone("right_forearm", new Vector3f(0.3f, 0, 0), new Quaternionf().identity());
        rightForearm.setParent(rightArm);

        MocapBone rightHand = pose.addBone("right_hand", new Vector3f(0.2f, 0, 0), new Quaternionf().identity());
        rightHand.setParent(rightForearm);

        MocapBone leftHip = pose.addBone("left_hip", new Vector3f(-0.2f, -0.1f, 0), new Quaternionf().identity());
        leftHip.setParent(root);

        MocapBone leftThigh = pose.addBone("left_thigh", new Vector3f(0, -0.4f, 0), new Quaternionf().identity());
        leftThigh.setParent(leftHip);

        MocapBone leftShin = pose.addBone("left_shin", new Vector3f(0, -0.4f, 0), new Quaternionf().identity());
        leftShin.setParent(leftThigh);

        MocapBone leftFoot = pose.addBone("left_foot", new Vector3f(0, -0.2f, 0.1f), new Quaternionf().identity());
        leftFoot.setParent(leftShin);

        MocapBone rightHip = pose.addBone("right_hip", new Vector3f(0.2f, -0.1f, 0), new Quaternionf().identity());
        rightHip.setParent(root);

        MocapBone rightThigh = pose.addBone("right_thigh", new Vector3f(0, -0.4f, 0), new Quaternionf().identity());
        rightThigh.setParent(rightHip);

        MocapBone rightShin = pose.addBone("right_shin", new Vector3f(0, -0.4f, 0), new Quaternionf().identity());
        rightShin.setParent(rightThigh);

        MocapBone rightFoot = pose.addBone("right_foot", new Vector3f(0, -0.2f, 0.1f), new Quaternionf().identity());
        rightFoot.setParent(rightShin);

        pose.setRootBone("root");

        return pose;
    }

    @Override
    public String toString() {
        return String.format("MocapPose{bones=%d, root=%s, timestamp=%d}",
            this.bones.size(), this.rootBoneName, this.timestamp);
    }
}
