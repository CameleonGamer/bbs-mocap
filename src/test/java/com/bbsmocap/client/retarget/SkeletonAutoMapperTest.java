package com.bbsmocap.client.retarget;

import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.actor.MocapJointConfig;
import com.bbsmocap.common.data.MocapJointId;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SkeletonAutoMapperTest {

    private static Map<String, MocapJointConfig> map(MocapActorConfig config, boolean mob, String... bones) {
        return SkeletonAutoMapper.resolve(config, List.of(bones), Map.of(), mob, null).byTargetBone;
    }

    private static MocapActorConfig auto() {
        MocapActorConfig config = new MocapActorConfig();
        config.applyPreset(MocapActorConfig.PRESET_AUTO);
        return config;
    }

    private static void assertRole(Map<String, MocapJointConfig> map, String bone, String joint) {
        MocapJointConfig jc = map.get(bone);
        assertEquals(joint, jc == null ? null : jc.jointName, bone + " in " + map.keySet());
    }

    @Test
    void forearmBonesAreNotMistakenForEars() {
        var map = map(auto(), false, "root", "torso", "head", "left_ear",
            "left_upperarm", "left_forearm", "right_upperarm", "right_forearm", "left_thigh", "left_shin");
        assertRole(map, "left_forearm", MocapJointId.LEFT_FOREARM);
        assertRole(map, "right_forearm", MocapJointId.RIGHT_FOREARM);
        assertFalse(map.containsKey("left_ear"));
    }

    @Test
    void accessoriesStayIgnored() {
        var map = map(auto(), false, "root", "torso", "head", "head_end", "headwear", "leftArmor", "rightArmor",
            "left_arm", "right_arm", "leftArmItem", "leftSleeve", "HeadTop_End", "ears", "left_leg", "right_leg");
        for (String bone : List.of("head_end", "leftArmor", "rightArmor", "leftArmItem", "leftSleeve", "HeadTop_End", "ears")) {
            assertFalse(map.containsKey(bone), bone);
        }
        assertRole(map, "head", MocapJointId.HEAD);
    }

    @Test
    void mapsMixamoRig() {
        String[] names = {"Hips", "Spine", "Spine1", "Spine2", "Neck", "Head", "HeadTop_End",
            "LeftShoulder", "LeftArm", "LeftForeArm", "LeftHand", "RightShoulder", "RightArm", "RightForeArm", "RightHand",
            "LeftUpLeg", "LeftLeg", "LeftFoot", "LeftToeBase", "RightUpLeg", "RightLeg", "RightFoot", "RightToeBase"};
        var map = map(auto(), false, Arrays.stream(names).map(n -> "mixamorig:" + n).toArray(String[]::new));
        String p = "mixamorig:";
        assertRole(map, p + "Hips", MocapJointId.PELVIS);
        assertRole(map, p + "Neck", MocapJointId.NECK);
        assertRole(map, p + "Head", MocapJointId.HEAD);
        for (String side : List.of("Left", "Right")) {
            boolean l = side.equals("Left");
            assertRole(map, p + side + "Shoulder", l ? MocapJointId.LEFT_SHOULDER : MocapJointId.RIGHT_SHOULDER);
            assertRole(map, p + side + "Arm", l ? MocapJointId.LEFT_ARM : MocapJointId.RIGHT_ARM);
            assertRole(map, p + side + "ForeArm", l ? MocapJointId.LEFT_FOREARM : MocapJointId.RIGHT_FOREARM);
            assertRole(map, p + side + "Hand", l ? MocapJointId.LEFT_HAND : MocapJointId.RIGHT_HAND);
            assertRole(map, p + side + "UpLeg", l ? MocapJointId.LEFT_THIGH : MocapJointId.RIGHT_THIGH);
            assertRole(map, p + side + "Leg", l ? MocapJointId.LEFT_LEG : MocapJointId.RIGHT_LEG);
            assertRole(map, p + side + "Foot", l ? MocapJointId.LEFT_FOOT : MocapJointId.RIGHT_FOOT);
        }
    }

    @Test
    void mapsBlenderSideSuffixes() {
        var map = map(auto(), false, "hips", "spine", "chest", "neck", "head", "shoulder.L", "upper_arm.L", "forearm.L",
            "hand.L", "shoulder.R", "upper_arm.R", "forearm.R", "hand.R", "thigh.L", "shin.L", "foot.L", "thigh.R", "shin.R", "foot.R");
        assertRole(map, "shoulder.L", MocapJointId.LEFT_SHOULDER);
        assertRole(map, "hand.L", MocapJointId.LEFT_HAND);
        assertRole(map, "hand.R", MocapJointId.RIGHT_HAND);
        assertRole(map, "foot.L", MocapJointId.LEFT_FOOT);
        assertRole(map, "foot.R", MocapJointId.RIGHT_FOOT);
        assertRole(map, "forearm.L", MocapJointId.LEFT_FOREARM);
        assertRole(map, "shin.R", MocapJointId.RIGHT_LEG);
    }

    @Test
    void keepsVanillaAndEmoticonsRigsMapped() {
        var zombie = map(auto(), true, "root", "head", "hat", "body", "left_arm", "right_arm", "left_leg", "right_leg");
        assertRole(zombie, "root", MocapJointId.PELVIS);
        assertRole(zombie, "body", MocapJointId.TORSO);
        assertRole(zombie, "left_leg", MocapJointId.LEFT_THIGH);
        var emoticons = map(auto(), false, "anchor", "body", "low_body", "head", "left_arm", "low_left_arm", "right_arm",
            "low_right_arm", "left_leg", "low_left_leg", "right_leg", "low_leg_right");
        assertRole(emoticons, "low_left_arm", MocapJointId.LEFT_FOREARM);
        assertRole(emoticons, "low_left_leg", MocapJointId.LEFT_LEG);
        assertRole(emoticons, "low_leg_right", MocapJointId.RIGHT_LEG);
        assertRole(emoticons, "right_leg", MocapJointId.RIGHT_THIGH);
    }

    @Test
    void autoRigHonoursDisabledRootTranslation() {
        for (boolean mob : new boolean[] {false, true}) {
            MocapActorConfig config = auto();
            String[] bones = {"root", "body", "head", "left_arm", "right_arm", "left_leg", "right_leg"};
            assertTrue(map(config, mob, bones).values().stream().anyMatch(j -> j.translationEnabled));
            config.getJoint(MocapJointId.PELVIS).translationEnabled = false;
            assertTrue(map(config, mob, bones).values().stream().noneMatch(j -> j.translationEnabled), "mob=" + mob);
        }
    }
}
