package com.bbsmocap.common.data;

import mchorse.bbs_mod.data.types.MapType;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * Represents a single bone/joint in a motion capture skeleton.
 * Contains position, rotation, and optional scale data.
 */
public class MocapBone {

    private final String name;
    private final Vector3f position;
    private final Quaternionf rotation;
    private final Vector3f scale;
    private MocapBone parent;
    private final Map<String, MocapBone> children;

    public MocapBone(String name) {
        this.name = name;
        this.position = new Vector3f(0, 0, 0);
        this.rotation = new Quaternionf().identity();
        this.scale = new Vector3f(1, 1, 1);
        this.children = new HashMap<>();
    }

    public MocapBone(String name, Vector3f position, Quaternionf rotation) {
        this.name = name;
        this.position = new Vector3f(position);
        this.rotation = new Quaternionf(rotation);
        this.scale = new Vector3f(1, 1, 1);
        this.children = new HashMap<>();
    }

    public String getName() {
        return this.name;
    }

    public Vector3f getPosition() {
        return this.position;
    }

    public Quaternionf getRotation() {
        return this.rotation;
    }

    public Vector3f getScale() {
        return this.scale;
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

    public void setRotation(float x, float y, float z, float w) {
        this.rotation.set(x, y, z, w);
    }

    public void setRotation(Quaternionf rot) {
        this.rotation.set(rot);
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

    public MocapBone getChild(String name) {
        return this.children.get(name);
    }

    public boolean hasChild(String name) {
        return this.children.containsKey(name);
    }

    /**
     * Get world space position by traversing parent hierarchy
     */
    public Vector3f getWorldPosition() {
        Vector3f worldPos = new Vector3f(this.position);

        MocapBone currentParent = this.parent;
        while (currentParent != null) {
            currentParent.rotation.transform(worldPos);
            worldPos.add(currentParent.position);
            currentParent = currentParent.parent;
        }

        return worldPos;
    }

    /**
     * Get world space rotation by traversing parent hierarchy
     */
    public Quaternionf getWorldRotation() {
        Quaternionf worldRot = new Quaternionf(this.rotation);

        MocapBone currentParent = this.parent;
        while (currentParent != null) {
            worldRot.premul(currentParent.rotation);
            currentParent = currentParent.parent;
        }

        return worldRot;
    }

    public void copy(MocapBone other) {
        this.position.set(other.position);
        this.rotation.set(other.rotation);
        this.scale.set(other.scale);
    }

    public void interpolate(MocapBone other, float factor) {
        this.position.lerp(other.position, factor);
        this.rotation.slerp(other.rotation, factor);
        this.scale.lerp(other.scale, factor);
    }

    public MocapBone cloneBone() {
        MocapBone clone = new MocapBone(this.name);
        clone.copy(this);
        return clone;
    }

    public MocapBone cloneWithHierarchy() {
        MocapBone clone = this.cloneBone();

        for (Map.Entry<String, MocapBone> entry : this.children.entrySet()) {
            MocapBone childClone = entry.getValue().cloneWithHierarchy();
            clone.addChild(childClone);
        }

        return clone;
    }

    public MapType toData() {
        MapType map = new MapType();

        map.putString("Name", this.name);

        MapType pos = new MapType();
        pos.putFloat("X", this.position.x);
        pos.putFloat("Y", this.position.y);
        pos.putFloat("Z", this.position.z);
        map.put("Position", pos);

        MapType rot = new MapType();
        rot.putFloat("X", this.rotation.x);
        rot.putFloat("Y", this.rotation.y);
        rot.putFloat("Z", this.rotation.z);
        rot.putFloat("W", this.rotation.w);
        map.put("Rotation", rot);

        MapType scale = new MapType();
        scale.putFloat("X", this.scale.x);
        scale.putFloat("Y", this.scale.y);
        scale.putFloat("Z", this.scale.z);
        map.put("Scale", scale);

        if (this.parent != null) {
            map.putString("Parent", this.parent.getName());
        }

        return map;
    }

    public static MocapBone fromData(MapType map) {
        String name = map.getString("Name", "bone");

        MocapBone bone = new MocapBone(name);

        MapType pos = map.getMap("Position");
        if (pos != null) {
            bone.setPosition(pos.getFloat("X", 0), pos.getFloat("Y", 0), pos.getFloat("Z", 0));
        }

        MapType rot = map.getMap("Rotation");
        if (rot != null) {
            bone.setRotation(rot.getFloat("X", 0), rot.getFloat("Y", 0), rot.getFloat("Z", 0), rot.getFloat("W", 1));
        }

        MapType scale = map.getMap("Scale");
        if (scale != null) {
            bone.setScale(scale.getFloat("X", 1), scale.getFloat("Y", 1), scale.getFloat("Z", 1));
        }

        return bone;
    }

    @Override
    public String toString() {
        return String.format("MocapBone{name='%s', pos=%s, rot=%s, children=%d}",
            this.name, this.position, this.rotation, this.children.size());
    }
}
