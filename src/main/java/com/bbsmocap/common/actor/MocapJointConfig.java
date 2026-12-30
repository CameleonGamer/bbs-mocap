package com.bbsmocap.common.actor;

import mchorse.bbs_mod.data.types.MapType;

/**
 * Per-joint actor retargeting configuration.
 *
 * Defines how a captured mocap joint maps to a target bone on a BBS model:
 * rotation/translation toggles, active X/Y/Z axes, optional axis inversions,
 * and scale multipliers.
 */
public class MocapJointConfig {

    public final String jointName;
    public String targetBone;

    public boolean rotationEnabled;
    public boolean translationEnabled;

    public boolean rotationX = true;
    public boolean rotationY = true;
    public boolean rotationZ = true;

    public boolean translationX = true;
    public boolean translationY = true;
    public boolean translationZ = true;

    public boolean invertRotX;
    public boolean invertRotY;
    public boolean invertRotZ;

    public boolean invertTransX;
    public boolean invertTransY;
    public boolean invertTransZ;

    public float rotationScale = 1.0f;
    public float translationScale = 1.0f;

    public MocapJointConfig(String jointName, String targetBone) {
        this.jointName = jointName;
        this.targetBone = targetBone != null ? targetBone : "";
        this.rotationEnabled = !this.targetBone.isEmpty();
        this.translationEnabled = false;
    }

    public MapType toData() {
        MapType map = new MapType();
        map.putString("TargetBone", this.targetBone);
        map.putBool("RotEnabled", this.rotationEnabled);
        map.putBool("TransEnabled", this.translationEnabled);
        map.putBool("RotX", this.rotationX);
        map.putBool("RotY", this.rotationY);
        map.putBool("RotZ", this.rotationZ);
        map.putBool("TransX", this.translationX);
        map.putBool("TransY", this.translationY);
        map.putBool("TransZ", this.translationZ);
        map.putBool("InvertRotX", this.invertRotX);
        map.putBool("InvertRotY", this.invertRotY);
        map.putBool("InvertRotZ", this.invertRotZ);
        map.putBool("InvertTransX", this.invertTransX);
        map.putBool("InvertTransY", this.invertTransY);
        map.putBool("InvertTransZ", this.invertTransZ);
        map.putFloat("RotScale", this.rotationScale);
        map.putFloat("TransScale", this.translationScale);
        return map;
    }

    public void fromData(MapType map) {
        if (map == null) {
            return;
        }
        this.targetBone = map.getString("TargetBone", this.targetBone);
        this.rotationEnabled = map.getBool("RotEnabled", this.rotationEnabled);
        this.translationEnabled = map.getBool("TransEnabled", this.translationEnabled);
        this.rotationX = map.getBool("RotX", true);
        this.rotationY = map.getBool("RotY", true);
        this.rotationZ = map.getBool("RotZ", true);
        this.translationX = map.getBool("TransX", true);
        this.translationY = map.getBool("TransY", true);
        this.translationZ = map.getBool("TransZ", true);
        this.invertRotX = map.getBool("InvertRotX", false);
        this.invertRotY = map.getBool("InvertRotY", false);
        this.invertRotZ = map.getBool("InvertRotZ", false);
        this.invertTransX = map.getBool("InvertTransX", false);
        this.invertTransY = map.getBool("InvertTransY", false);
        this.invertTransZ = map.getBool("InvertTransZ", false);
        this.rotationScale = map.getFloat("RotScale", 1.0f);
        this.translationScale = map.getFloat("TransScale", 1.0f);
    }
}
