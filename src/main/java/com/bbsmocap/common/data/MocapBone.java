package com.bbsmocap.common.data;

import mchorse.bbs_mod.data.types.MapType;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single bone/joint in a 3D motion capture skeleton.
 * Stores local transform, 3D metric world coordinates, normalized 2D video
 * projection coordinates for tracking overlay, and per-joint tracking state.
 */
public class MocapBone {

    private final String name;
    private final Vector3f position;
    private final Vector3f worldPosition3D;
    private final Vector2f previewNormalizedPos;
    private final Quaternionf rotation;
    private final Vector3f scale;

    private float confidence = 1.0f;
    private boolean lost;
    private boolean hasPreviewPos;

    private MocapBone parent;
    private final Map<String, MocapBone> children = new LinkedHashMap<>();

    public MocapBone(String name) {
        this.name = name;
        this.position = new Vector3f();
        this.worldPosition3D = new Vector3f();
        this.previewNormalizedPos = new Vector2f(0.5f, 0.5f);
        this.rotation = new Quaternionf().identity();
        this.scale = new Vector3f(1.0f, 1.0f, 1.0f);
    }

    public MocapBone(String name, Vector3f position, Quaternionf rotation) {
        this(name);
        this.position.set(position);
        this.rotation.set(rotation);
    }

    public String getName() {
        return this.name;
    }

    public Vector3f getPosition() {
        return this.position;
    }

    public Vector3f getWorldPosition3D() {
        return this.worldPosition3D;
    }

    public Vector2f getPreviewNormalizedPos() {
        return this.previewNormalizedPos;
    }

    public boolean hasPreviewPos() {
        return this.hasPreviewPos;
    }

    public Quaternionf getRotation() {
        return this.rotation;
    }

    public Vector3f getScale() {
        return this.scale;
    }

    public float getConfidence() {
        return this.confidence;
    }

    public void setConfidence(float confidence) {
        this.confidence = confidence;
    }

    public boolean isLost() {
        return this.lost;
    }

    public void setLost(boolean lost) {
        this.lost = lost;
    }

    public MocapBone getParent() {
        return this.parent;
    }

    public Map<String, MocapBone> getChildren() {
        return this.children;
    }

    public void setPosition(float x, float y, float z) {
        this.position.set(x, y, z);
    }

    public void setPosition(Vector3f pos) {
        this.position.set(pos);
    }

    public void setWorldPosition3D(float x, float y, float z) {
        this.worldPosition3D.set(x, y, z);
    }

    public void setWorldPosition3D(Vector3f pos) {
        this.worldPosition3D.set(pos);
    }

    public void setPreviewNormalizedPos(float nx, float ny) {
        this.previewNormalizedPos.set(nx, ny);
        this.hasPreviewPos = true;
    }

    public void setRotation(float x, float y, float z, float w) {
        this.rotation.set(x, y, z, w).normalize();
    }

    public void setRotation(Quaternionf rot) {
        this.rotation.set(rot).normalize();
    }

    public void setScale(float x, float y, float z) {
        this.scale.set(x, y, z);
    }

    public void setScale(Vector3f scale) {
        this.scale.set(scale);
    }

    public void setParent(MocapBone parent) {
        if (this.parent != null) {
            this.parent.children.remove(this.name);
        }
        this.parent = parent;
        if (parent != null) {
            parent.children.put(this.name, this);
        }
    }

    public void addChild(MocapBone child) {
        child.setParent(this);
    }

    public void removeChild(String name) {
        MocapBone child = this.children.remove(name);
        if (child != null) {
            child.parent = null;
        }
    }

    /**
     * Traverses parent hierarchy when worldPosition3D was not populated directly.
     */
    public Vector3f getWorldPosition() {
        if (this.worldPosition3D.lengthSquared() > 1e-6f || this.parent == null) {
            return new Vector3f(this.worldPosition3D);
        }

        Vector3f worldPos = new Vector3f(this.position);
        MocapBone currentParent = this.parent;
        while (currentParent != null) {
            currentParent.rotation.transform(worldPos);
            worldPos.add(currentParent.position);
            currentParent = currentParent.parent;
        }
        return worldPos;
    }

    public void copy(MocapBone other) {
        this.position.set(other.position);
        this.worldPosition3D.set(other.worldPosition3D);
        this.previewNormalizedPos.set(other.previewNormalizedPos);
        this.hasPreviewPos = other.hasPreviewPos;
        this.rotation.set(other.rotation);
        this.scale.set(other.scale);
        this.confidence = other.confidence;
        this.lost = other.lost;
    }

    public void interpolate(MocapBone other, float factor) {
        this.position.lerp(other.position, factor);
        this.worldPosition3D.lerp(other.worldPosition3D, factor);
        this.previewNormalizedPos.lerp(other.previewNormalizedPos, factor);
        this.hasPreviewPos = this.hasPreviewPos || other.hasPreviewPos;
        this.rotation.slerp(other.rotation, factor).normalize();
        this.scale.lerp(other.scale, factor);
        this.confidence = this.confidence + (other.confidence - this.confidence) * factor;
        this.lost = factor >= 0.5f ? other.lost : this.lost;
    }

    public MocapBone cloneBone() {
        MocapBone clone = new MocapBone(this.name);
        clone.copy(this);
        return clone;
    }

    public MapType toData() {
        MapType map = new MapType();
        map.putString("Name", this.name);
        map.put("Position", writeVec3(this.position));
        map.put("WorldPos", writeVec3(this.worldPosition3D));

        MapType rot = new MapType();
        rot.putFloat("X", this.rotation.x);
        rot.putFloat("Y", this.rotation.y);
        rot.putFloat("Z", this.rotation.z);
        rot.putFloat("W", this.rotation.w);
        map.put("Rotation", rot);

        map.put("Scale", writeVec3(this.scale));
        map.putFloat("Confidence", this.confidence);
        map.putBool("Lost", this.lost);

        if (this.hasPreviewPos) {
            MapType preview = new MapType();
            preview.putFloat("X", this.previewNormalizedPos.x);
            preview.putFloat("Y", this.previewNormalizedPos.y);
            map.put("PreviewPos", preview);
        }

        if (this.parent != null) {
            map.putString("Parent", this.parent.getName());
        }
        return map;
    }

    public static MocapBone fromData(MapType map) {
        String rawName = map.getString("Name", MocapJointId.PELVIS);
        MocapBone bone = new MocapBone(MocapJointId.normalize(rawName));

        readVec3(map.getMap("Position"), bone.position, 0.0f);
        readVec3(map.getMap("WorldPos"), bone.worldPosition3D, 0.0f);

        MapType rot = map.getMap("Rotation");
        if (rot != null) {
            bone.setRotation(rot.getFloat("X", 0), rot.getFloat("Y", 0), rot.getFloat("Z", 0), rot.getFloat("W", 1));
        }

        readVec3(map.getMap("Scale"), bone.scale, 1.0f);
        bone.confidence = map.getFloat("Confidence", 1.0f);
        bone.lost = map.getBool("Lost", false);

        // MapType.getMap() returns an empty map (never null) for a missing key
        if (map.has("PreviewPos")) {
            MapType preview = map.getMap("PreviewPos");
            bone.setPreviewNormalizedPos(preview.getFloat("X", 0.5f), preview.getFloat("Y", 0.5f));
        }

        return bone;
    }

    private static MapType writeVec3(Vector3f v) {
        MapType m = new MapType();
        m.putFloat("X", v.x);
        m.putFloat("Y", v.y);
        m.putFloat("Z", v.z);
        return m;
    }

    private static void readVec3(MapType m, Vector3f target, float def) {
        if (m == null) {
            return;
        }
        target.set(m.getFloat("X", def), m.getFloat("Y", def), m.getFloat("Z", def));
    }
}
