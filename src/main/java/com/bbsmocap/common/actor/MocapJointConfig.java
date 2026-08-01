package com.bbsmocap.common.actor;

/**
 * Per-joint actor mapping.
 *
 * Defines how the captured motion of one skeleton joint is applied to
 * a bone of the animated model: whether rotation/translation is transmitted,
 * and which axes are used for each.
 */
public class MocapJointConfig {

    /** Name of the joint in the mocap skeleton. */
    public final String jointName;

    /** Name of the target bone in the model (defaults to the joint name). */
    public String targetBone;

    public boolean rotationEnabled;
    public boolean translationEnabled;

    public boolean rotationX;
    public boolean rotationY;
    public boolean rotationZ;

    public boolean translationX;
    public boolean translationY;
    public boolean translationZ;

    public MocapJointConfig(String jointName, String targetBone) {
        this.jointName = jointName;
        this.targetBone = targetBone;
        this.rotationEnabled = true;
        this.translationEnabled = jointName.equals("root");
        this.rotationX = true;
        this.rotationY = true;
        this.rotationZ = true;
        this.translationX = true;
        this.translationY = true;
        this.translationZ = true;
    }
}
