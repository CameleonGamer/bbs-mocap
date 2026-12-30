package com.bbsmocap.common.data;

import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.data.types.MapType;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Complete 3D skeleton pose frame for live tracking and recording.
 */
public class MocapPose {

    private final Map<String, MocapBone> bones = new LinkedHashMap<>();
    private final Set<String> lostJoints = new LinkedHashSet<>();

    private String rootBoneName = MocapJointId.PELVIS;
    private long timestamp;
    private long timeMs;
    private float trackingQuality = 100.0f;
    private boolean hasSubjectBounds;
    private float boundMinX;
    private float boundMinY;
    private float boundMaxX;
    private float boundMaxY;
    private boolean hasFloor;
    private float floorNormY = 0.90f;
    private float cameraTiltDeg;

    public MocapPose() {
        this.timestamp = System.currentTimeMillis();
    }

    public MocapPose(long timestamp) {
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

    public String getRootBoneName() {
        return this.rootBoneName;
    }

    public long getTimestamp() {
        return this.timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public long getTimeMs() {
        return this.timeMs;
    }

    public void setTimeMs(long timeMs) {
        this.timeMs = Math.max(0L, timeMs);
    }

    public float getTrackingQuality() {
        return this.trackingQuality;
    }

    public void setTrackingQuality(float trackingQuality) {
        this.trackingQuality = trackingQuality;
    }

    public Set<String> getLostJoints() {
        return Collections.unmodifiableSet(this.lostJoints);
    }

    public void setLostJoints(Set<String> lost) {
        this.lostJoints.clear();
        if (lost != null) {
            this.lostJoints.addAll(lost);
        }
        for (Map.Entry<String, MocapBone> entry : this.bones.entrySet()) {
            entry.getValue().setLost(this.lostJoints.contains(entry.getKey()));
        }
    }

    public void markJointLost(String jointName) {
        this.lostJoints.add(jointName);
        MocapBone bone = this.bones.get(jointName);
        if (bone != null) {
            bone.setLost(true);
        }
    }

    public boolean hasSubjectBounds() {
        return this.hasSubjectBounds;
    }

    public void setSubjectBounds(float minX, float minY, float maxX, float maxY) {
        this.hasSubjectBounds = true;
        this.boundMinX = minX;
        this.boundMinY = minY;
        this.boundMaxX = maxX;
        this.boundMaxY = maxY;
    }

    public void clearSubjectBounds() {
        this.hasSubjectBounds = false;
    }

    public float getBoundMinX() { return this.boundMinX; }
    public float getBoundMinY() { return this.boundMinY; }
    public float getBoundMaxX() { return this.boundMaxX; }
    public float getBoundMaxY() { return this.boundMaxY; }

    public boolean hasFloor() { return this.hasFloor; }
    public float getFloorNormY() { return this.floorNormY; }
    public float getCameraTiltDeg() { return this.cameraTiltDeg; }

    public void setFloorInfo(boolean detected, float floorNormY, float cameraTiltDeg) {
        this.hasFloor = detected;
        this.floorNormY = floorNormY;
        this.cameraTiltDeg = cameraTiltDeg;
    }

    public void copy(MocapPose other) {
        this.bones.clear();
        this.lostJoints.clear();
        this.lostJoints.addAll(other.lostJoints);

        this.rootBoneName = other.rootBoneName;
        this.timestamp = other.timestamp;
        this.timeMs = other.timeMs;
        this.trackingQuality = other.trackingQuality;
        this.hasSubjectBounds = other.hasSubjectBounds;
        this.boundMinX = other.boundMinX;
        this.boundMinY = other.boundMinY;
        this.boundMaxX = other.boundMaxX;
        this.boundMaxY = other.boundMaxY;
        this.hasFloor = other.hasFloor;
        this.floorNormY = other.floorNormY;
        this.cameraTiltDeg = other.cameraTiltDeg;

        for (Map.Entry<String, MocapBone> entry : other.bones.entrySet()) {
            this.bones.put(entry.getKey(), entry.getValue().cloneBone());
        }

        for (Map.Entry<String, MocapBone> entry : other.bones.entrySet()) {
            MocapBone original = entry.getValue();
            if (original.getParent() != null) {
                MocapBone copied = this.bones.get(entry.getKey());
                MocapBone copiedParent = this.bones.get(original.getParent().getName());
                if (copied != null && copiedParent != null) {
                    copied.setParent(copiedParent);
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

        this.timeMs = (long) (this.timeMs + (other.timeMs - this.timeMs) * factor);
        this.timestamp = (long) (this.timestamp + (other.timestamp - this.timestamp) * factor);
        this.trackingQuality = this.trackingQuality + (other.trackingQuality - this.trackingQuality) * factor;
    }

    public MocapPose clonePose() {
        MocapPose clone = new MocapPose(this.timestamp);
        clone.copy(this);
        return clone;
    }

    public BaseType toData() {
        MapType map = new MapType();
        map.putLong("TimeMs", this.timeMs);
        map.putLong("Timestamp", this.timestamp);
        map.putFloat("TrackingQuality", this.trackingQuality);

        if (this.rootBoneName != null) {
            map.putString("RootBone", this.rootBoneName);
        }

        if (!this.lostJoints.isEmpty()) {
            ListType lostList = new ListType();
            for (String joint : this.lostJoints) {
                lostList.addString(joint);
            }
            map.put("LostJoints", lostList);
        }

        if (this.hasSubjectBounds) {
            MapType bounds = new MapType();
            bounds.putFloat("MinX", this.boundMinX);
            bounds.putFloat("MinY", this.boundMinY);
            bounds.putFloat("MaxX", this.boundMaxX);
            bounds.putFloat("MaxY", this.boundMaxY);
            map.put("Bounds", bounds);
        }

        if (this.hasFloor) {
            MapType floor = new MapType();
            floor.putFloat("NormY", this.floorNormY);
            floor.putFloat("CameraTilt", this.cameraTiltDeg);
            map.put("Floor", floor);
        }

        ListType bonesList = new ListType();
        for (MocapBone bone : this.bones.values()) {
            bonesList.add(bone.toData());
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
        this.lostJoints.clear();

        this.timestamp = map.getLong("Timestamp", System.currentTimeMillis());
        this.timeMs = map.getLong("TimeMs", 0L);
        this.trackingQuality = map.getFloat("TrackingQuality", 100.0f);
        this.rootBoneName = map.has("RootBone") ? MocapJointId.normalize(map.getString("RootBone")) : MocapJointId.PELVIS;

        ListType lostList = map.getList("LostJoints");
        if (lostList != null) {
            for (BaseType item : lostList) {
                this.lostJoints.add(MocapJointId.normalize(item.asString()));
            }
        }

        // MapType.getMap() returns an empty map (never null) for a missing key
        if (map.has("Bounds")) {
            MapType bounds = map.getMap("Bounds");
            this.setSubjectBounds(
                bounds.getFloat("MinX", 0),
                bounds.getFloat("MinY", 0),
                bounds.getFloat("MaxX", 1),
                bounds.getFloat("MaxY", 1)
            );
        } else {
            this.clearSubjectBounds();
        }

        MapType floor = map.getMap("Floor");
        this.setFloorInfo(map.has("Floor"), floor.getFloat("NormY", 0.90f), floor.getFloat("CameraTilt", 0.0f));

        ListType bonesList = map.getList("Bones");
        if (bonesList != null) {
            for (BaseType boneData : bonesList) {
                if (boneData.isMap()) {
                    MocapBone bone = MocapBone.fromData(boneData.asMap());
                    if (bone.isLost()) {
                        this.lostJoints.add(bone.getName());
                    }
                    this.bones.put(bone.getName(), bone);
                }
            }

            for (BaseType boneData : bonesList) {
                if (boneData.isMap()) {
                    MapType boneMap = boneData.asMap();
                    String name = MocapJointId.normalize(boneMap.getString("Name", ""));
                    if (boneMap.has("Parent")) {
                        String parentName = MocapJointId.normalize(boneMap.getString("Parent", ""));
                        MocapBone bone = this.bones.get(name);
                        MocapBone parent = this.bones.get(parentName);
                        if (bone != null && parent != null && bone != parent) {
                            bone.setParent(parent);
                        }
                    }
                }
            }
        }

        // Upgrade legacy v1 poses that lacked separate hands/feet/abdomen/torso links
        if (!this.bones.isEmpty() && !this.bones.containsKey(MocapJointId.PELVIS) && this.bones.size() > 0) {
            this.rootBoneName = this.bones.keySet().iterator().next();
        }
    }

    /**
     * Creates a canonical 19-joint humanoid skeleton matching all 12 PDF groups
     * (+X = character left, +Y = up, +Z = forward). As in CanonicalPoseSolver, the pelvis
     * local position is an offset from the rest pose, not a height above the ground.
     */
    public static MocapPose createCanonicalSkeleton() {
        MocapPose pose = new MocapPose();

        MocapBone pelvis = addCanonicalBone(pose, MocapJointId.PELVIS, null, 0f, 0.92f, 0f);
        pelvis.setPosition(0f, 0f, 0f);
        MocapBone abdomen = addCanonicalBone(pose, MocapJointId.ABDOMEN, pelvis, 0f, 1.08f, 0f);
        MocapBone torso = addCanonicalBone(pose, MocapJointId.TORSO, abdomen, 0f, 1.32f, 0f);
        MocapBone neck = addCanonicalBone(pose, MocapJointId.NECK, torso, 0f, 1.48f, 0f);
        addCanonicalBone(pose, MocapJointId.HEAD, neck, 0f, 1.66f, 0f);

        MocapBone lShoulder = addCanonicalBone(pose, MocapJointId.LEFT_SHOULDER, torso, 0.14f, 1.42f, 0f);
        MocapBone lArm = addCanonicalBone(pose, MocapJointId.LEFT_ARM, lShoulder, 0.22f, 1.40f, 0f);
        MocapBone lForearm = addCanonicalBone(pose, MocapJointId.LEFT_FOREARM, lArm, 0.28f, 1.12f, 0f);
        addCanonicalBone(pose, MocapJointId.LEFT_HAND, lForearm, 0.32f, 0.86f, 0f);

        MocapBone rShoulder = addCanonicalBone(pose, MocapJointId.RIGHT_SHOULDER, torso, -0.14f, 1.42f, 0f);
        MocapBone rArm = addCanonicalBone(pose, MocapJointId.RIGHT_ARM, rShoulder, -0.22f, 1.40f, 0f);
        MocapBone rForearm = addCanonicalBone(pose, MocapJointId.RIGHT_FOREARM, rArm, -0.28f, 1.12f, 0f);
        addCanonicalBone(pose, MocapJointId.RIGHT_HAND, rForearm, -0.32f, 0.86f, 0f);

        MocapBone lThigh = addCanonicalBone(pose, MocapJointId.LEFT_THIGH, pelvis, 0.11f, 0.90f, 0f);
        MocapBone lLeg = addCanonicalBone(pose, MocapJointId.LEFT_LEG, lThigh, 0.11f, 0.48f, 0f);
        addCanonicalBone(pose, MocapJointId.LEFT_FOOT, lLeg, 0.11f, 0.08f, 0.06f);

        MocapBone rThigh = addCanonicalBone(pose, MocapJointId.RIGHT_THIGH, pelvis, -0.11f, 0.90f, 0f);
        MocapBone rLeg = addCanonicalBone(pose, MocapJointId.RIGHT_LEG, rThigh, -0.11f, 0.48f, 0f);
        addCanonicalBone(pose, MocapJointId.RIGHT_FOOT, rLeg, -0.11f, 0.08f, 0.06f);

        pose.setRootBone(MocapJointId.PELVIS);
        return pose;
    }

    private static MocapBone addCanonicalBone(MocapPose pose, String name, MocapBone parent, float wx, float wy, float wz) {
        Vector3f local = new Vector3f(wx, wy, wz);
        if (parent != null) {
            local.sub(parent.getWorldPosition3D());
        }
        MocapBone bone = pose.addBone(name, local, new Quaternionf().identity());
        bone.setWorldPosition3D(wx, wy, wz);
        if (parent != null) {
            bone.setParent(parent);
        }
        return bone;
    }

    @Override
    public String toString() {
        return String.format("MocapPose{bones=%d, timeMs=%d, quality=%.1f}",
            this.bones.size(), this.timeMs, this.trackingQuality);
    }
}
