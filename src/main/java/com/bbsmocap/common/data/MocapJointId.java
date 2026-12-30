package com.bbsmocap.common.data;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Canonical skeleton joint identifiers covering all 12 anatomical groups:
 * head, neck, torso, abdomen, pelvis, shoulders, arms, forearms, hands,
 * thighs, legs, feet.
 */
public final class MocapJointId {

    public static final String PELVIS = "pelvis";
    public static final String ABDOMEN = "abdomen";
    public static final String TORSO = "torso";
    public static final String NECK = "neck";
    public static final String HEAD = "head";

    public static final String LEFT_SHOULDER = "left_shoulder";
    public static final String LEFT_ARM = "left_arm";
    public static final String LEFT_FOREARM = "left_forearm";
    public static final String LEFT_HAND = "left_hand";

    public static final String RIGHT_SHOULDER = "right_shoulder";
    public static final String RIGHT_ARM = "right_arm";
    public static final String RIGHT_FOREARM = "right_forearm";
    public static final String RIGHT_HAND = "right_hand";

    public static final String LEFT_THIGH = "left_thigh";
    public static final String LEFT_LEG = "left_leg";
    public static final String LEFT_FOOT = "left_foot";

    public static final String RIGHT_THIGH = "right_thigh";
    public static final String RIGHT_LEG = "right_leg";
    public static final String RIGHT_FOOT = "right_foot";

    public static final List<String> ALL = List.of(
        PELVIS, ABDOMEN, TORSO, NECK, HEAD,
        LEFT_SHOULDER, LEFT_ARM, LEFT_FOREARM, LEFT_HAND,
        RIGHT_SHOULDER, RIGHT_ARM, RIGHT_FOREARM, RIGHT_HAND,
        LEFT_THIGH, LEFT_LEG, LEFT_FOOT,
        RIGHT_THIGH, RIGHT_LEG, RIGHT_FOOT
    );

    public static final List<String[]> SEGMENTS = List.of(
        new String[] {PELVIS, ABDOMEN},
        new String[] {ABDOMEN, TORSO},
        new String[] {TORSO, NECK},
        new String[] {NECK, HEAD},
        new String[] {TORSO, LEFT_SHOULDER},
        new String[] {LEFT_SHOULDER, LEFT_ARM},
        new String[] {LEFT_ARM, LEFT_FOREARM},
        new String[] {LEFT_FOREARM, LEFT_HAND},
        new String[] {TORSO, RIGHT_SHOULDER},
        new String[] {RIGHT_SHOULDER, RIGHT_ARM},
        new String[] {RIGHT_ARM, RIGHT_FOREARM},
        new String[] {RIGHT_FOREARM, RIGHT_HAND},
        new String[] {PELVIS, LEFT_THIGH},
        new String[] {LEFT_THIGH, LEFT_LEG},
        new String[] {LEFT_LEG, LEFT_FOOT},
        new String[] {PELVIS, RIGHT_THIGH},
        new String[] {RIGHT_THIGH, RIGHT_LEG},
        new String[] {RIGHT_LEG, RIGHT_FOOT}
    );

    private static final Map<String, String> V1_ALIASES = createAliases();

    private MocapJointId() {}

    public static String normalize(String name) {
        if (name == null) {
            return PELVIS;
        }
        return V1_ALIASES.getOrDefault(name, name);
    }

    private static Map<String, String> createAliases() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("root", PELVIS);
        map.put("spine", ABDOMEN);
        map.put("chest", TORSO);
        map.put("left_shin", LEFT_LEG);
        map.put("right_shin", RIGHT_LEG);
        map.put("left_hip", PELVIS);
        map.put("right_hip", PELVIS);
        return Collections.unmodifiableMap(map);
    }
}
