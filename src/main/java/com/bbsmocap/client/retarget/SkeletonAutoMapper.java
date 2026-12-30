package com.bbsmocap.client.retarget;

import com.bbsmocap.client.vision.CanonicalPoseSolver;
import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.actor.MocapJointConfig;
import com.bbsmocap.common.data.MocapJointId;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Automatically maps canonical 19-joint Mocap skeletons onto ANY target model rig:
 * - Vanilla Minecraft mobs via MobForm (Villager, Zombie, Skeleton, Iron Golem, Quadrupeds, etc.)
 * - BBS Emoticons BOBJ rigs
 * - BBS Cubic skins (steve, steve_bends, custom Blockbench .bbs.json rigs)
 * - Custom Blender BOBJ armatures (Mixamo, Villager, rigged characters, T-pose or A-pose)
 */
public final class SkeletonAutoMapper {

    public static final String SPECIAL_VILLAGER_ARMS = "__villager_arms__";

    public static class ResolvedRig {
        public final Map<String, MocapJointConfig> byTargetBone = new LinkedHashMap<>();
        public final Set<String> oneSegmentArmBones = new HashSet<>();
        public final Set<String> oneSegmentLegBones = new HashSet<>();
        public final Map<String, Matrix3f> limbRestAlignments = new HashMap<>();
        public String villagerArmsBone;
        public boolean autoMapped;
    }

    private static final String[] IGNORED_BONE_TOKENS = {
        "armor", "helmet", "chestplate", "leggings", "boot", "item", "weapon", "sword",
        "cape", "cloak", "hat", "hatrim", "nose", "ears", "ear", "tail", "wing",
        "jaw", "eye", "eyes", "pupil", "eyebrow", "mouth", "hair", "skirt", "jacket",
        "sleeve", "misc", "gbone", "locator", "ik", "camera", "light", ".end", "_end"
    };

    private SkeletonAutoMapper() {}

    /**
     * Resolves the optimal target-bone mapping for a given model bone set and parent map.
     * Uses the user's explicit config when compatible, or synthesizes a full rig mapping when
     * preset is "auto", target is a MobForm, or fewer than 3 explicit bones exist on this model.
     */
    public static ResolvedRig resolve(
        MocapActorConfig userConfig,
        Collection<String> rawBoneNames,
        Map<String, String> parentMap,
        boolean isMobForm,
        Map<String, Vector3f> restVectors
    ) {
        ResolvedRig rig = new ResolvedRig();
        if (rawBoneNames == null || rawBoneNames.isEmpty()) {
            return rig;
        }

        List<String> targetBones = new ArrayList<>();
        Set<String> boneSet = new HashSet<>();
        for (String name : rawBoneNames) {
            if (name != null && !name.isEmpty() && boneSet.add(name)) {
                targetBones.add(name);
            }
        }

        int matchedExplicit = 0;
        if (userConfig != null && !MocapActorConfig.PRESET_AUTO.equals(userConfig.getActivePreset())) {
            for (MocapJointConfig jc : userConfig.getJointList()) {
                if (jc.targetBone != null && !jc.targetBone.isEmpty()
                    && (jc.rotationEnabled || jc.translationEnabled)
                    && boneSet.contains(jc.targetBone))
                {
                    matchedExplicit++;
                }
            }
        }

        boolean hasBendsBones = boneSet.contains("left_elbow") || boneSet.contains("right_elbow")
            || boneSet.contains("left_knee") || boneSet.contains("right_knee");
        boolean usingEmoticonsDefault = userConfig != null
            && MocapActorConfig.PRESET_EMOTICONS.equals(userConfig.getActivePreset());

        boolean useAuto = isMobForm
            || userConfig == null
            || MocapActorConfig.PRESET_AUTO.equals(userConfig.getActivePreset())
            || matchedExplicit < 3
            || (hasBendsBones && usingEmoticonsDefault);

        if (!useAuto) {
            for (MocapJointConfig jc : userConfig.getJointList()) {
                if (jc.targetBone != null && !jc.targetBone.isEmpty()
                    && (jc.rotationEnabled || jc.translationEnabled)
                    && boneSet.contains(jc.targetBone))
                {
                    rig.byTargetBone.putIfAbsent(jc.targetBone, jc);
                }
            }
        } else {
            rig.autoMapped = true;
            autoAssignBones(targetBones, parentMap, isMobForm, rig);

            // Without this, world root motion moves the actor twice (replay position + pose)
            MocapJointConfig pelvis = userConfig != null ? userConfig.getJoint(MocapJointId.PELVIS) : null;
            if (pelvis != null && !pelvis.translationEnabled) {
                for (MocapJointConfig jc : rig.byTargetBone.values()) {
                    jc.translationEnabled = false;
                }
            }
        }

        detectOneSegmentLimbs(rig, isMobForm);
        computeRestAlignments(rig, restVectors);
        return rig;
    }

    private static void autoAssignBones(
        List<String> bones,
        Map<String, String> parentMap,
        boolean isMobForm,
        ResolvedRig rig
    ) {
        Map<String, String> norm = new HashMap<>();
        for (String b : bones) {
            norm.put(b, normalizeName(b));
        }

        Set<String> used = new HashSet<>();

        // 1. Identify special Villager/Illager single crossed-arms part if no left/right arms exist
        String lArmCand = findBestBone(bones, norm, used, Side.LEFT, Role.UPPER_ARM);
        String rArmCand = findBestBone(bones, norm, used, Side.RIGHT, Role.UPPER_ARM);
        if (lArmCand == null && rArmCand == null) {
            for (String b : bones) {
                String n = norm.get(b);
                if ("arms".equals(n) || "crossedarms".equals(n) || "villagerarms".equals(n)) {
                    rig.villagerArmsBone = b;
                    addMapping(rig, used, SPECIAL_VILLAGER_ARMS, b, true, false);
                    break;
                }
            }
        }

        // 2. Root / Pelvis / Spine / Head
        boolean cubicPlayerRoot = parentMap != null
            && bones.contains("anchor") && bones.contains("low_body") && bones.contains("body")
            && "low_body".equals(parentMap.get("body"));

        String rootBone = findBestBone(bones, norm, used, Side.CENTER, Role.ROOT);
        String torsoBone = findBestBone(bones, norm, used, Side.CENTER, Role.TORSO);
        String abdomenBone = findBestBone(bones, norm, used, Side.CENTER, Role.ABDOMEN);
        String neckBone = findBestBone(bones, norm, used, Side.CENTER, Role.NECK);
        String headBone = findBestBone(bones, norm, used, Side.CENTER, Role.HEAD);

        if (isMobForm) {
            // In Minecraft LivingEntityRenderer, EntityModel.root wraps the entire mob (head, body, legs, arms)
            String mobRoot = bones.contains("root") ? "root" : rootBone;
            String mobBody = findExactIgnoreCase(bones, "body");
            if (mobRoot != null) {
                // Root carries translation + torso/pelvis orientation if no standalone body exists (e.g. Villager)
                addMapping(rig, used, MocapJointId.PELVIS, mobRoot, mobBody == null, true);
            }
            if (mobBody != null && !mobBody.equals(mobRoot)) {
                addMapping(rig, used, MocapJointId.TORSO, mobBody, true, mobRoot == null);
            }
        } else if (cubicPlayerRoot) {
            addMapping(rig, used, MocapJointId.PELVIS, "anchor", false, true);
            addMapping(rig, used, MocapJointId.TORSO, "low_body", true, false);
            used.add("body"); // avoid conflicting child rotation above arms/chest
        } else {
            if (rootBone != null) {
                addMapping(rig, used, MocapJointId.PELVIS, rootBone, true, true);
            }
            if (abdomenBone != null) {
                addMapping(rig, used, MocapJointId.ABDOMEN, abdomenBone, true, rootBone == null);
            }
            if (torsoBone != null) {
                addMapping(rig, used, MocapJointId.TORSO, torsoBone, true, rootBone == null && abdomenBone == null);
            }
        }

        if (neckBone != null) {
            addMapping(rig, used, MocapJointId.NECK, neckBone, true, false);
        }
        if (headBone != null) {
            addMapping(rig, used, MocapJointId.HEAD, headBone, true, false);
        }

        // 3. Arms (upper, forearm/elbow, hand) — falls back cleanly to 1-segment arms
        String lSh = findBestBone(bones, norm, used, Side.LEFT, Role.SHOULDER);
        String rSh = findBestBone(bones, norm, used, Side.RIGHT, Role.SHOULDER);
        if (lSh != null) addMapping(rig, used, MocapJointId.LEFT_SHOULDER, lSh, true, false);
        if (rSh != null) addMapping(rig, used, MocapJointId.RIGHT_SHOULDER, rSh, true, false);

        String lArm = findBestBone(bones, norm, used, Side.LEFT, Role.UPPER_ARM);
        String rArm = findBestBone(bones, norm, used, Side.RIGHT, Role.UPPER_ARM);
        if (lArm != null) addMapping(rig, used, MocapJointId.LEFT_ARM, lArm, true, false);
        if (rArm != null) addMapping(rig, used, MocapJointId.RIGHT_ARM, rArm, true, false);

        String lFore = findBestBone(bones, norm, used, Side.LEFT, Role.FOREARM);
        String rFore = findBestBone(bones, norm, used, Side.RIGHT, Role.FOREARM);
        if (lFore != null) addMapping(rig, used, MocapJointId.LEFT_FOREARM, lFore, true, false);
        if (rFore != null) addMapping(rig, used, MocapJointId.RIGHT_FOREARM, rFore, true, false);

        String lHand = findBestBone(bones, norm, used, Side.LEFT, Role.HAND);
        String rHand = findBestBone(bones, norm, used, Side.RIGHT, Role.HAND);
        if (lHand != null) addMapping(rig, used, MocapJointId.LEFT_HAND, lHand, true, false);
        if (rHand != null) addMapping(rig, used, MocapJointId.RIGHT_HAND, rHand, true, false);

        // Quadruped front legs -> mirror human arms if model lacks arms
        if (lArm == null && rArm == null && rig.villagerArmsBone == null) {
            String lFront = findBestBone(bones, norm, used, Side.LEFT, Role.FRONT_LEG);
            String rFront = findBestBone(bones, norm, used, Side.RIGHT, Role.FRONT_LEG);
            if (lFront != null) addMapping(rig, used, MocapJointId.LEFT_ARM, lFront, true, false);
            if (rFront != null) addMapping(rig, used, MocapJointId.RIGHT_ARM, rFront, true, false);
        }

        // 4. Legs (thigh, shin/knee, foot)
        String lThigh = findBestBone(bones, norm, used, Side.LEFT, Role.THIGH);
        String rThigh = findBestBone(bones, norm, used, Side.RIGHT, Role.THIGH);
        if (lThigh != null) addMapping(rig, used, MocapJointId.LEFT_THIGH, lThigh, true, false);
        if (rThigh != null) addMapping(rig, used, MocapJointId.RIGHT_THIGH, rThigh, true, false);

        String lShin = findBestBone(bones, norm, used, Side.LEFT, Role.SHIN);
        String rShin = findBestBone(bones, norm, used, Side.RIGHT, Role.SHIN);
        if (lShin != null) addMapping(rig, used, MocapJointId.LEFT_LEG, lShin, true, false);
        if (rShin != null) addMapping(rig, used, MocapJointId.RIGHT_LEG, rShin, true, false);

        String lFoot = findBestBone(bones, norm, used, Side.LEFT, Role.FOOT);
        String rFoot = findBestBone(bones, norm, used, Side.RIGHT, Role.FOOT);
        if (lFoot != null) addMapping(rig, used, MocapJointId.LEFT_FOOT, lFoot, true, false);
        if (rFoot != null) addMapping(rig, used, MocapJointId.RIGHT_FOOT, rFoot, true, false);
    }

    private static void detectOneSegmentLimbs(ResolvedRig rig, boolean isMobForm) {
        boolean hasLFore = false, hasRFore = false, hasLShin = false, hasRShin = false;
        String lArmTarget = null, rArmTarget = null, lThighTarget = null, rThighTarget = null;

        for (MocapJointConfig jc : rig.byTargetBone.values()) {
            if (MocapJointId.LEFT_FOREARM.equals(jc.jointName)) hasLFore = true;
            if (MocapJointId.RIGHT_FOREARM.equals(jc.jointName)) hasRFore = true;
            if (MocapJointId.LEFT_LEG.equals(jc.jointName)) hasLShin = true;
            if (MocapJointId.RIGHT_LEG.equals(jc.jointName)) hasRShin = true;
            if (MocapJointId.LEFT_ARM.equals(jc.jointName)) lArmTarget = jc.targetBone;
            if (MocapJointId.RIGHT_ARM.equals(jc.jointName)) rArmTarget = jc.targetBone;
            if (MocapJointId.LEFT_THIGH.equals(jc.jointName)) lThighTarget = jc.targetBone;
            if (MocapJointId.RIGHT_THIGH.equals(jc.jointName)) rThighTarget = jc.targetBone;
        }

        if (!hasLFore && lArmTarget != null) rig.oneSegmentArmBones.add(lArmTarget);
        if (!hasRFore && rArmTarget != null) rig.oneSegmentArmBones.add(rArmTarget);
        if ((!hasLShin || isMobForm) && lThighTarget != null) rig.oneSegmentLegBones.add(lThighTarget);
        if ((!hasRShin || isMobForm) && rThighTarget != null) rig.oneSegmentLegBones.add(rThighTarget);
    }

    private static void computeRestAlignments(ResolvedRig rig, Map<String, Vector3f> restVectors) {
        if (restVectors == null || restVectors.isEmpty()) {
            return;
        }
        Vector3f canonicalLimbRest = new Vector3f(0.0f, -1.0f, 0.0f);
        for (Map.Entry<String, MocapJointConfig> e : rig.byTargetBone.entrySet()) {
            String bone = e.getKey();
            String role = e.getValue().jointName;
            if (!isLimbRole(role)) {
                continue;
            }
            Vector3f rest = restVectors.get(bone);
            if (rest == null || rest.lengthSquared() < 1e-4f) {
                continue;
            }
            Vector3f dir = new Vector3f(rest).normalize();
            // Only apply rest alignment when the model limb is notably non-vertical (T-pose / A-pose > 20 deg)
            if (dir.y > -0.93f) {
                Quaternionf qAlign = CanonicalPoseSolver.safeRotationTo(dir, canonicalLimbRest, new Vector3f(0, 0, 1));
                rig.limbRestAlignments.put(bone, qAlign.get(new Matrix3f()));
            }
        }
    }

    private static boolean isLimbRole(String j) {
        return MocapJointId.LEFT_ARM.equals(j) || MocapJointId.RIGHT_ARM.equals(j)
            || MocapJointId.LEFT_FOREARM.equals(j) || MocapJointId.RIGHT_FOREARM.equals(j)
            || MocapJointId.LEFT_THIGH.equals(j) || MocapJointId.RIGHT_THIGH.equals(j)
            || MocapJointId.LEFT_LEG.equals(j) || MocapJointId.RIGHT_LEG.equals(j);
    }

    private static void addMapping(
        ResolvedRig rig, Set<String> used, String jointName, String targetBone, boolean rot, boolean trans
    ) {
        if (targetBone == null || used.contains(targetBone)) {
            return;
        }
        MocapJointConfig cfg = new MocapJointConfig(jointName, targetBone);
        cfg.rotationEnabled = rot;
        cfg.translationEnabled = trans;
        rig.byTargetBone.put(targetBone, cfg);
        used.add(targetBone);
    }

    private static String findExactIgnoreCase(List<String> bones, String name) {
        for (String b : bones) {
            if (b.equalsIgnoreCase(name)) {
                return b;
            }
        }
        return null;
    }

    private enum Side { LEFT, RIGHT, CENTER }

    private enum Role {
        ROOT, PELVIS, ABDOMEN, TORSO, NECK, HEAD,
        SHOULDER, UPPER_ARM, FOREARM, HAND,
        THIGH, SHIN, FOOT, FRONT_LEG
    }

    private static String findBestBone(
        List<String> bones,
        Map<String, String> norm,
        Set<String> used,
        Side side,
        Role role
    ) {
        String best = null;
        int bestScore = 0;

        for (String b : bones) {
            if (used.contains(b)) {
                continue;
            }
            String lower = b.toLowerCase(Locale.ROOT);
            if (isIgnoredAccessory(lower)) {
                continue;
            }

            Side detectedSide = detectSide(lower);
            if (side == Side.LEFT && detectedSide != Side.LEFT) continue;
            if (side == Side.RIGHT && detectedSide != Side.RIGHT) continue;
            if (side == Side.CENTER && detectedSide != Side.CENTER) continue;

            String n = stripSide(norm.get(b));
            int score = scoreRole(n, role);
            if (score > bestScore) {
                bestScore = score;
                best = b;
            }
        }
        return best;
    }

    private static boolean isIgnoredAccessory(String lower) {
        // "forearm" and "rear" both contain the ignored token "ear"
        String name = lower.replace("forearm", "").replace("rear", "");
        for (String bad : IGNORED_BONE_TOKENS) {
            if (name.contains(bad)) {
                return true;
            }
        }
        return false;
    }

    private static Side detectSide(String lower) {
        boolean hasLeft = lower.contains("left") || lower.contains("gauche")
            || lower.matches(".*(^|[_.-])l([_.-]|$).*") || lower.startsWith("l_") || lower.endsWith("_l");
        boolean hasRight = lower.contains("right") || lower.contains("droite")
            || lower.matches(".*(^|[_.-])r([_.-]|$).*") || lower.startsWith("r_") || lower.endsWith("_r");
        if (hasLeft && !hasRight) return Side.LEFT;
        if (hasRight && !hasLeft) return Side.RIGHT;
        return Side.CENTER;
    }

    private static String normalizeName(String raw) {
        // Drop the armature namespace ("mixamorig:LeftArm"), insert separators before CamelCase
        // capitals, then strip non-alnum and one-letter side markers ("hand.L", "l_hand")
        String bare = raw.substring(raw.lastIndexOf(':') + 1).replaceFirst("(?i)^mixamorig\\d*_?", "");
        String spaced = bare.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
        return spaced.replaceAll("(?<![a-z0-9])[lr](?![a-z0-9])", "").replaceAll("[^a-z0-9]", "");
    }

    private static String stripSide(String norm) {
        return norm
            .replace("left", "")
            .replace("right", "")
            .replace("gauche", "")
            .replace("droite", "");
    }

    private static int scoreRole(String n, Role role) {
        return switch (role) {
            case ROOT -> switch (n) {
                case "anchor" -> 100;
                case "root" -> 98;
                case "pelvis" -> 95;
                case "hips" -> 92;
                case "hip" -> 88;
                case "waist" -> 85;
                case "body" -> 60;
                case "base" -> 50;
                default -> (n.contains("pelvis") || n.contains("hips") || n.contains("root")) ? 45 : 0;
            };
            case PELVIS -> switch (n) {
                case "pelvis" -> 100;
                case "hips" -> 95;
                case "waist" -> 90;
                case "body" -> 75;
                default -> 0;
            };
            case ABDOMEN -> switch (n) {
                case "abdomen" -> 100;
                case "spine" -> 92;
                case "spine1" -> 90;
                case "torsolower" -> 85;
                case "belly" -> 80;
                default -> 0;
            };
            case TORSO -> switch (n) {
                case "torso" -> 100;
                case "chest" -> 96;
                case "upperbody" -> 94;
                case "lowbody" -> 90;
                case "body" -> 82;
                case "spine2" -> 78;
                case "spine" -> 70;
                default -> (n.contains("torso") || n.contains("chest")) ? 55 : 0;
            };
            case NECK -> (n.equals("neck") || n.equals("cou")) ? 100 : 0;
            case HEAD -> switch (n) {
                case "head" -> 100;
                case "tete" -> 95;
                case "skull" -> 90;
                case "cranium" -> 85;
                default -> n.contains("head") ? 60 : 0;
            };
            case SHOULDER -> switch (n) {
                case "shoulder" -> 100;
                case "clavicle" -> 95;
                case "collar" -> 90;
                case "epaule" -> 85;
                default -> 0;
            };
            case UPPER_ARM -> switch (n) {
                case "arm" -> 100;
                case "upperarm" -> 98;
                case "bicep" -> 90;
                case "bras" -> 85;
                default -> (n.contains("upperarm") || (n.contains("arm") && !n.contains("low") && !n.contains("fore"))) ? 60 : 0;
            };
            case FOREARM -> switch (n) {
                case "lowarm" -> 100;
                case "forearm" -> 98;
                case "elbow" -> 95;
                case "lowerarm" -> 94;
                case "avantbras" -> 90;
                default -> (n.contains("forearm") || n.contains("elbow") || n.contains("lowarm")) ? 60 : 0;
            };
            case HAND -> (n.equals("hand") || n.equals("wrist") || n.equals("main")) ? 100 : 0;
            case THIGH -> switch (n) {
                case "leg" -> 95;
                case "thigh" -> 100;
                case "upperleg", "upleg" -> 98;
                case "hindleg" -> 82;
                case "cuisse" -> 90;
                default -> (n.contains("thigh") || (n.contains("leg") && !n.contains("low") && !n.contains("front"))) ? 60 : 0;
            };
            case SHIN -> switch (n) {
                case "lowleg" -> 100;
                case "legright" -> 95; // handles Emoticons "low_leg_right" -> wait "low_" kept
                case "shin" -> 98;
                case "calf" -> 96;
                case "knee" -> 94;
                case "lowerleg" -> 92;
                case "jambe" -> 88;
                case "leg" -> 50; // Mixamo: "UpLeg" is the thigh, "Leg" the shin
                default -> (n.contains("shin") || n.contains("calf") || n.contains("knee") || n.contains("lowleg")) ? 65 : 0;
            };
            case FOOT -> (n.equals("foot") || n.equals("feet") || n.equals("ankle") || n.equals("pied")) ? 100 : 0;
            case FRONT_LEG -> (n.equals("frontleg") || n.contains("frontleg")) ? 95 : 0;
        };
    }
}
