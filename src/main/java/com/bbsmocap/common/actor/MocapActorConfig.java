package com.bbsmocap.common.actor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Actor Configuration.
 *
 * Holds the per-joint mapping used to transmit captured motion to an
 * animated model. By default every model with a correctly named bone
 * hierarchy can act as a mocap actor (the Emoticons models shipped with
 * BBS are the default actors).
 */
public class MocapActorConfig {

    /** Skeleton joints exposed by the mocap system. */
    public static final List<String> JOINTS = createJoints();

    private final Map<String, MocapJointConfig> joints = new LinkedHashMap<>();

    public MocapActorConfig() {
        for (String joint : JOINTS) {
            this.joints.put(joint, new MocapJointConfig(joint, joint));
        }
    }

    public Map<String, MocapJointConfig> getJoints() {
        return this.joints;
    }

    public MocapJointConfig getJoint(String name) {
        return this.joints.get(name);
    }

    public List<MocapJointConfig> getJointList() {
        return new ArrayList<>(this.joints.values());
    }

    private static List<String> createJoints() {
        List<String> joints = new ArrayList<>();

        joints.add("root");
        joints.add("spine");
        joints.add("chest");
        joints.add("neck");
        joints.add("head");

        joints.add("left_shoulder");
        joints.add("left_arm");
        joints.add("left_forearm");
        joints.add("left_hand");

        joints.add("right_shoulder");
        joints.add("right_arm");
        joints.add("right_forearm");
        joints.add("right_hand");

        joints.add("left_hip");
        joints.add("left_thigh");
        joints.add("left_shin");
        joints.add("left_foot");

        joints.add("right_hip");
        joints.add("right_thigh");
        joints.add("right_shin");
        joints.add("right_foot");

        return joints;
    }
}
