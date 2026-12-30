package com.bbsmocap.client.retarget;

import com.bbsmocap.client.vision.CanonicalPoseSolver;
import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.actor.MocapJointConfig;
import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.recording.MocapClip;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.bobj.BOBJArmature;
import mchorse.bbs_mod.bobj.BOBJBone;
import mchorse.bbs_mod.bobj.BOBJLoader;
import mchorse.bbs_mod.cubic.IModel;
import mchorse.bbs_mod.cubic.ModelInstance;
import mchorse.bbs_mod.cubic.data.model.Model;
import mchorse.bbs_mod.cubic.data.model.ModelCube;
import mchorse.bbs_mod.cubic.data.model.ModelGroup;
import mchorse.bbs_mod.cubic.data.model.ModelQuad;
import mchorse.bbs_mod.cubic.data.model.ModelVertex;
import mchorse.bbs_mod.cubic.model.bobj.BOBJModel;
import mchorse.bbs_mod.film.replays.Replay;
import mchorse.bbs_mod.forms.FormUtilsClient;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.MobForm;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.forms.renderers.FormRenderer;
import mchorse.bbs_mod.forms.renderers.MobFormRenderer;
import mchorse.bbs_mod.forms.renderers.ModelFormRenderer;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.film.UIFilmPanel;
import mchorse.bbs_mod.utils.keyframes.KeyframeChannel;
import mchorse.bbs_mod.utils.pose.Pose;
import mchorse.bbs_mod.utils.pose.PoseTransform;
import mchorse.bbs_mod.utils.pose.Transform;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.Entity;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Retargets canonical 3D MocapPoses (+X=CharLeft, +Y=Up, +Z=Forward) into BBS
 * ModelForm Poses (radians, ZYX order, fix=1.0) while respecting the exact target
 * rig hierarchy and bone bind matrices (BOBJ Emoticons Blender bind matrices vs
 * Cubic Blockbench rigs).
 */
public final class SkeletonRetargeter {

    private static final float BBS_TICKS_PER_SECOND = 20.0f;

    // Fallback Emoticons BOBJ bind rotations & parent table when no live ModelForm is loaded
    private static final Matrix3f ROT_Y_180 = new Matrix3f(-1, 0, 0,  0, 1, 0,  0, 0, -1);
    private static final Matrix3f ROT_Z_180 = new Matrix3f(-1, 0, 0,  0, -1, 0,  0, 0, 1);
    private static final Map<String, String> EMOTICONS_PARENTS = Map.ofEntries(
        Map.entry("body", "anchor"),
        Map.entry("low_body", "body"),
        Map.entry("head", "low_body"),
        Map.entry("left_arm", "low_body"),
        Map.entry("low_left_arm", "left_arm"),
        Map.entry("right_arm", "low_body"),
        Map.entry("low_right_arm", "right_arm"),
        Map.entry("left_leg", "body"),
        Map.entry("low_left_leg", "left_leg"),
        Map.entry("right_leg", "body"),
        Map.entry("low_leg_right", "right_leg")
    );
    private static final Map<String, Matrix3f> EMOTICONS_BIND = Map.ofEntries(
        Map.entry("body", ROT_Y_180),
        Map.entry("low_body", ROT_Y_180),
        Map.entry("head", new Matrix3f()),
        Map.entry("left_arm", ROT_Z_180),
        Map.entry("low_left_arm", ROT_Z_180),
        Map.entry("right_arm", ROT_Z_180),
        Map.entry("low_right_arm", ROT_Z_180),
        Map.entry("left_leg", ROT_Z_180),
        Map.entry("low_left_leg", ROT_Z_180),
        Map.entry("right_leg", ROT_Z_180),
        Map.entry("low_leg_right", ROT_Z_180)
    );

    private SkeletonRetargeter() {}

    public static void applyToPose(MocapPose mocapPose, MocapActorConfig config, Pose targetPose) {
        applyToPose(mocapPose, config, null, targetPose);
    }

    /**
     * Writes a single MocapPose into an existing BBS Pose using Actor Configuration
     * and the target ModelForm's actual rig (BOBJModel vs Cubic Model).
     */
    public static void applyToPose(
        MocapPose mocapPose,
        MocapActorConfig config,
        ModelForm targetForm,
        Pose targetPose
    ) {
        applyToForm(mocapPose, config, targetForm, targetPose);
    }

    /**
     * Retargets a MocapPose into any supported BBS Form's Pose (ModelForm BOBJ/Cubic,
     * Vanilla Minecraft MobForm such as Villager/Zombie/Golem/Quadrupeds, or headless fallback).
     */
    public static void applyToForm(
        MocapPose mocapPose,
        MocapActorConfig config,
        Form targetForm,
        Pose targetPose
    ) {
        if (mocapPose == null || config == null || targetPose == null) {
            return;
        }

        Map<String, Quaternionf> canonicalWorldRot = computeCanonicalWorldRotations(mocapPose);

        if (targetForm instanceof MobForm mobForm) {
            applyToMobForm(mocapPose, config, canonicalWorldRot, mobForm, targetPose);
            return;
        }

        Map<String, MocapJointConfig> mappedByTargetBone = new LinkedHashMap<>();
        for (MocapJointConfig joint : config.getJointList()) {
            if (joint.targetBone != null && !joint.targetBone.isEmpty()
                && (joint.rotationEnabled || joint.translationEnabled))
            {
                MocapBone bone = mocapPose.getBone(joint.jointName);
                if (bone != null) {
                    mappedByTargetBone.putIfAbsent(joint.targetBone, joint);
                }
            }
        }

        IModel targetModel = null;
        if (targetForm instanceof ModelForm modelForm) {
            ModelInstance instance = ModelFormRenderer.getModel(modelForm);
            if (instance != null) {
                targetModel = instance.getModel();
            }
        }

        if (targetModel instanceof BOBJModel bobj) {
            applyToBobjModel(mocapPose, config, canonicalWorldRot, bobj, bobj.getArmature(), targetPose);
        } else if (targetModel instanceof Model cubic) {
            applyToCubicModel(mocapPose, config, canonicalWorldRot, cubic, targetPose);
        } else if (!mappedByTargetBone.isEmpty()) {
            if (MocapActorConfig.PRESET_EMOTICONS.equals(config.getActivePreset())) {
                applyToEmoticonsFallback(mocapPose, canonicalWorldRot, mappedByTargetBone, targetPose);
            } else {
                applyToGenericHierarchy(mocapPose, canonicalWorldRot, mappedByTargetBone, targetPose);
            }
        }
    }

    /**
     * Exposes the auto-resolved rig for UI inspection (Actor Config Auto-Detect).
     */
    public static SkeletonAutoMapper.ResolvedRig resolveRigForForm(MocapActorConfig config, Form form) {
        if (form instanceof MobForm mobForm) {
            List<String> bones = FormUtilsClient.getBones(mobForm);
            SkeletonAutoMapper.ResolvedRig rig = SkeletonAutoMapper.resolve(config, bones, null, true, null);
            augmentMobRigFromModelParts(mobForm, rig);
            return rig;
        }
        if (form instanceof ModelForm mf) {
            ModelInstance inst = ModelFormRenderer.getModel(mf);
            IModel m = inst != null ? inst.getModel() : null;
            if (m instanceof BOBJModel bobj && bobj.getArmature() != null && bobj.getArmature().orderedBones != null) {
                List<String> names = new ArrayList<>();
                Map<String, String> parents = new HashMap<>();
                for (BOBJBone b : bobj.getArmature().orderedBones) {
                    names.add(b.name);
                    if (b.parentBone != null) parents.put(b.name, b.parentBone.name);
                }
                return SkeletonAutoMapper.resolve(config, names, parents, false, computeBobjRestVectors(bobj.getArmature()));
            }
            if (m instanceof Model cubic) {
                List<String> names = new ArrayList<>();
                Map<String, String> parents = new HashMap<>();
                for (ModelGroup g : cubic.getOrderedGroups()) {
                    names.add(g.id);
                    if (g.parent != null) parents.put(g.id, g.parent.id);
                }
                return SkeletonAutoMapper.resolve(config, names, parents, false, computeCubicRestVectors(cubic));
            }
        }
        return new SkeletonAutoMapper.ResolvedRig();
    }

    /**
     * Retargets onto Vanilla Minecraft EntityModels wrapped in MobForm (Villager, Zombie,
     * Iron Golem, Creeper, Quadrupeds, etc.). EntityModel ModelPart space relates to Canonical
     * (+X=CharLeft, +Y=Up, +Z=Forward) by C = diag(+1, -1, -1), with translations in 16px/block.
     */
    private static void applyToMobForm(
        MocapPose mocapPose,
        MocapActorConfig config,
        Map<String, Quaternionf> canonicalWorldRot,
        MobForm mobForm,
        Pose targetPose
    ) {
        List<String> mobBones = FormUtilsClient.getBones(mobForm);
        if (mobBones == null || mobBones.isEmpty()) {
            return;
        }

        SkeletonAutoMapper.ResolvedRig rig = SkeletonAutoMapper.resolve(config, mobBones, null, true, null);
        augmentMobRigFromModelParts(mobForm, rig);
        if (rig.byTargetBone.isEmpty()) {
            return;
        }

        applyResolvedMobRig(mocapPose, canonicalWorldRot, rig, targetPose);
    }

    /**
     * Applies a resolved MobForm rig directly into a BBS Pose (callable in headless tests too).
     */
    static void applyResolvedMobRig(
        MocapPose mocapPose,
        Map<String, Quaternionf> canonicalWorldRot,
        SkeletonAutoMapper.ResolvedRig rig,
        Pose targetPose
    ) {
        Map<String, Quaternionf> augmentedRot = augmentOneSegmentLimbRotations(mocapPose, canonicalWorldRot, rig);
        Quaternionf rootWorldRot = new Quaternionf();

        // 1. Apply root/pelvis first so child parts (head, legs, arms) counter-rotate cleanly
        MocapJointConfig rootJc = null;
        for (MocapJointConfig jc : rig.byTargetBone.values()) {
            if (MocapJointId.PELVIS.equals(jc.jointName) || "root".equalsIgnoreCase(jc.targetBone)) {
                rootJc = jc;
                break;
            }
        }
        if (rootJc != null) {
            MocapBone srcRoot = mocapPose.getBone(rootJc.jointName);
            Quaternionf targetRoot = augmentedRot.get(rootJc.jointName);
            if (srcRoot != null) {
                PoseTransform pt = targetPose.get(rootJc.targetBone);
                if (pt == null) {
                    pt = new PoseTransform();
                    targetPose.transforms.put(rootJc.targetBone, pt);
                }
                pt.fix = 1.0f;

                if (rootJc.rotationEnabled && targetRoot != null) {
                    // Blend pelvis+torso moderately so single-piece Minecraft legs stay balanced under lean
                    Quaternionf qTorso = augmentedRot.getOrDefault(MocapJointId.TORSO, targetRoot);
                    Quaternionf qBlended = new Quaternionf().slerp(qTorso, 0.65f).normalize();
                    Quaternionf qMC = new Quaternionf(qBlended.x, -qBlended.y, -qBlended.z, qBlended.w).normalize();
                    Vector3f euler = extractZYXEuler(qMC.get(new Matrix3f()), new Vector3f());
                    pt.rotate.set(
                        rootJc.rotationX ? euler.x * rootJc.rotationScale : pt.rotate.x,
                        rootJc.rotationY ? euler.y * rootJc.rotationScale : pt.rotate.y,
                        rootJc.rotationZ ? euler.z * rootJc.rotationScale : pt.rotate.z
                    );
                    rootWorldRot.set(qBlended);
                }

                if (rootJc.translationEnabled) {
                    Vector3f pos = srcRoot.getPosition();
                    // ModelPart C = diag(+1, -1, -1): +Y world up => -Y ModelPart pixel pivotY
                    float tx = pos.x * 16.0f * rootJc.translationScale * (rootJc.invertTransX ? -1.0f : 1.0f);
                    float ty = -pos.y * 16.0f * rootJc.translationScale * (rootJc.invertTransY ? -1.0f : 1.0f);
                    float tz = -pos.z * 16.0f * rootJc.translationScale * (rootJc.invertTransZ ? -1.0f : 1.0f);
                    pt.translate.set(
                        rootJc.translationX ? tx : pt.translate.x,
                        rootJc.translationY ? ty : pt.translate.y,
                        rootJc.translationZ ? tz : pt.translate.z
                    );
                }
            }
        }

        // 2. Apply all other MobForm body parts relative to rootWorldRot
        for (Map.Entry<String, MocapJointConfig> entry : rig.byTargetBone.entrySet()) {
            MocapJointConfig jc = entry.getValue();
            if (jc == rootJc) {
                continue;
            }
            String boneName = jc.targetBone;

            if (SkeletonAutoMapper.SPECIAL_VILLAGER_ARMS.equals(jc.jointName)) {
                applyVillagerCombinedArms(mocapPose, augmentedRot, boneName, targetPose);
                continue;
            }

            MocapBone srcBone = mocapPose.getBone(jc.jointName);
            Quaternionf targetWorld = resolveLimbWorldTarget(jc, augmentedRot, rig);
            if (srcBone == null || targetWorld == null) {
                continue;
            }

            PoseTransform pt = targetPose.get(boneName);
            if (pt == null) {
                pt = new PoseTransform();
                targetPose.transforms.put(boneName, pt);
            }
            pt.fix = 1.0f;

            if (jc.rotationEnabled) {
                Quaternionf qRelCanon = new Quaternionf(rootWorldRot).invert().mul(targetWorld).normalize();
                Quaternionf qMC = new Quaternionf(qRelCanon.x, -qRelCanon.y, -qRelCanon.z, qRelCanon.w).normalize();
                Vector3f euler = extractZYXEuler(qMC.get(new Matrix3f()), new Vector3f());
                pt.rotate.set(
                    jc.rotationX ? euler.x * jc.rotationScale * (jc.invertRotX ? -1.0f : 1.0f) : pt.rotate.x,
                    jc.rotationY ? euler.y * jc.rotationScale * (jc.invertRotY ? -1.0f : 1.0f) : pt.rotate.y,
                    jc.rotationZ ? euler.z * jc.rotationScale * (jc.invertRotZ ? -1.0f : 1.0f) : pt.rotate.z
                );
            }
        }

        // 3. Enforce ground contact floor clearance for EntityModel legs/hips (ModelPart +Y down, 16px = 1 block)
        if (rootJc != null && rootJc.translationEnabled) {
            applyMobFormGroundClamp(rig, rootJc, targetPose);
        }
    }

    private static void applyVillagerCombinedArms(
        MocapPose mocapPose,
        Map<String, Quaternionf> worldRot,
        String armsBone,
        Pose targetPose
    ) {
        Quaternionf qTorso = worldRot.getOrDefault(MocapJointId.TORSO, new Quaternionf());
        Quaternionf qInvTorso = new Quaternionf(qTorso).invert();

        Vector3f lDir = limbDirection(mocapPose, MocapJointId.LEFT_SHOULDER, MocapJointId.LEFT_FOREARM);
        Vector3f rDir = limbDirection(mocapPose, MocapJointId.RIGHT_SHOULDER, MocapJointId.RIGHT_FOREARM);
        float pitchSum = 0.0f;
        int count = 0;

        for (Vector3f d : new Vector3f[] {lDir, rDir}) {
            if (d != null) {
                qInvTorso.transform(d);
                // Canonical rest hanging is (0, -1, 0); +Z forward, +Y up
                float raise = (float) Math.atan2(d.z, -d.y);
                pitchSum += raise;
                count++;
            }
        }
        float avgRaise = count > 0 ? (pitchSum / count) : 0.0f;
        // Clamp additive swing over Villager's resting -0.75 rad crossed-arms pose
        float addPitch = Math.max(-1.6f, Math.min(0.6f, -avgRaise * 0.75f));

        PoseTransform pt = targetPose.get(armsBone);
        if (pt == null) {
            pt = new PoseTransform();
            targetPose.transforms.put(armsBone, pt);
        }
        pt.fix = 1.0f;
        pt.rotate.set(addPitch, 0.0f, 0.0f);
    }

    @SuppressWarnings("unchecked")
    private static void augmentMobRigFromModelParts(MobForm mobForm, SkeletonAutoMapper.ResolvedRig rig) {
        if (mobForm == null || rig == null) {
            return;
        }
        // Only needed if key parts (head, legs, arms) weren't matched by string (e.g. intermediary field_xxxx)
        boolean hasHead = false, hasLeg = false;
        for (MocapJointConfig jc : rig.byTargetBone.values()) {
            if (MocapJointId.HEAD.equals(jc.jointName)) hasHead = true;
            if (MocapJointId.LEFT_THIGH.equals(jc.jointName) || MocapJointId.RIGHT_THIGH.equals(jc.jointName)) hasLeg = true;
        }
        if (hasHead && hasLeg) {
            return;
        }

        try {
            FormRenderer renderer = FormUtilsClient.getRenderer(mobForm);
            if (!(renderer instanceof MobFormRenderer)) {
                return;
            }
            Field entityField = MobFormRenderer.class.getDeclaredField("entity");
            entityField.setAccessible(true);
            Object entityObj = entityField.get(renderer);
            if (!(entityObj instanceof Entity entity)) {
                return;
            }
            Map<String, ModelPart> fieldParts = getMobFormPartsCompat(entity.getClass());
            if (fieldParts == null || fieldParts.isEmpty()) {
                return;
            }

            EntityRenderer er = MinecraftClient.getInstance().getEntityRenderDispatcher().getRenderer(entity);
            if (!(er instanceof LivingEntityRenderer living)) {
                return;
            }
            net.minecraft.client.model.Model mcModel = living.getModel();
            if (mcModel == null) {
                return;
            }
            ModelPart rootPart = mcModel.getRootPart();
            Map<ModelPart, String> partToFieldName = new HashMap<>();
            for (Map.Entry<String, ModelPart> e : fieldParts.entrySet()) {
                partToFieldName.put(e.getValue(), e.getKey());
            }

            String rootField = partToFieldName.get(rootPart);
            if (rootField != null) {
                putIfAbsentRole(rig, rootField, MocapJointId.PELVIS, true, true);
            }

            mapChildPart(mcModel, partToFieldName, rig, "head", MocapJointId.HEAD);
            mapChildPart(mcModel, partToFieldName, rig, "body", MocapJointId.TORSO);
            mapChildPart(mcModel, partToFieldName, rig, "left_leg", MocapJointId.LEFT_THIGH);
            mapChildPart(mcModel, partToFieldName, rig, "right_leg", MocapJointId.RIGHT_THIGH);
            mapChildPart(mcModel, partToFieldName, rig, "left_arm", MocapJointId.LEFT_ARM);
            mapChildPart(mcModel, partToFieldName, rig, "right_arm", MocapJointId.RIGHT_ARM);
            mapChildPart(mcModel, partToFieldName, rig, "left_hind_leg", MocapJointId.LEFT_THIGH);
            mapChildPart(mcModel, partToFieldName, rig, "right_hind_leg", MocapJointId.RIGHT_THIGH);
            mapChildPart(mcModel, partToFieldName, rig, "left_front_leg", MocapJointId.LEFT_ARM);
            mapChildPart(mcModel, partToFieldName, rig, "right_front_leg", MocapJointId.RIGHT_ARM);

            Optional<ModelPart> armsOpt = mcModel.getPart("arms");
            if (armsOpt.isPresent()) {
                String armsField = partToFieldName.get(armsOpt.get());
                if (armsField != null && !rig.byTargetBone.containsKey(armsField)) {
                    MocapJointConfig ac = new MocapJointConfig(SkeletonAutoMapper.SPECIAL_VILLAGER_ARMS, armsField);
                    ac.rotationEnabled = true;
                    rig.byTargetBone.put(armsField, ac);
                    rig.villagerArmsBone = armsField;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void mapChildPart(
        net.minecraft.client.model.Model mcModel,
        Map<ModelPart, String> partToField,
        SkeletonAutoMapper.ResolvedRig rig,
        String childKey,
        String canonicalJoint
    ) {
        Optional<ModelPart> opt = mcModel.getPart(childKey);
        if (opt.isPresent()) {
            String fieldName = partToField.get(opt.get());
            if (fieldName != null) {
                putIfAbsentRole(rig, fieldName, canonicalJoint, true, false);
            }
        }
    }

    private static void putIfAbsentRole(
        SkeletonAutoMapper.ResolvedRig rig, String bone, String role, boolean rot, boolean trans
    ) {
        if (!rig.byTargetBone.containsKey(bone)) {
            MocapJointConfig jc = new MocapJointConfig(role, bone);
            jc.rotationEnabled = rot;
            jc.translationEnabled = trans;
            rig.byTargetBone.put(bone, jc);
        }
    }

    /**
     * Exact retargeting for Blender-exported BOBJ armatures (Emoticons, etc.):
     *   bone.mat = parent.mat * inv(parent.boneMat) * bone.boneMat * T
     * Solving for bone-local rotation matrix R_T gives:
     *   R_T = inv(R_bind) * (inv(R_parentWorld) * R_targetWorld) * R_bind
     */
    private static void applyToBobjModel(
        MocapPose mocapPose,
        MocapActorConfig config,
        Map<String, Quaternionf> canonicalWorldRot,
        BOBJModel bobjModel,
        BOBJArmature armature,
        Pose targetPose
    ) {
        if (armature == null || armature.orderedBones == null) {
            Map<String, MocapJointConfig> fallbackMap = new LinkedHashMap<>();
            for (MocapJointConfig jc : config.getJointList()) {
                if (jc.targetBone != null && !jc.targetBone.isEmpty() && (jc.rotationEnabled || jc.translationEnabled)) {
                    fallbackMap.putIfAbsent(jc.targetBone, jc);
                }
            }
            applyToEmoticonsFallback(mocapPose, canonicalWorldRot, fallbackMap, targetPose);
            return;
        }

        List<String> boneNames = new ArrayList<>();
        Map<String, String> parents = new HashMap<>();
        for (BOBJBone b : armature.orderedBones) {
            boneNames.add(b.name);
            if (b.parentBone != null) {
                parents.put(b.name, b.parentBone.name);
            }
        }
        SkeletonAutoMapper.ResolvedRig rig = SkeletonAutoMapper.resolve(
            config, boneNames, parents, false, computeBobjRestVectors(armature)
        );
        Map<String, Quaternionf> augmentedRot = augmentOneSegmentLimbRotations(mocapPose, canonicalWorldRot, rig);

        Map<String, Quaternionf> achievedModelWorld = new LinkedHashMap<>();
        Matrix3f rBind = new Matrix3f();
        Matrix3f rBindInv = new Matrix3f();

        for (BOBJBone bobjBone : armature.orderedBones) {
            Quaternionf parentWorld = bobjBone.parentBone != null
                ? achievedModelWorld.getOrDefault(bobjBone.parentBone.name, new Quaternionf())
                : new Quaternionf();

            MocapJointConfig jc = rig.byTargetBone.get(bobjBone.name);
            if (jc == null) {
                achievedModelWorld.put(bobjBone.name, parentWorld);
                continue;
            }

            MocapBone srcBone = mocapPose.getBone(jc.jointName);
            Quaternionf targetWorld = resolveLimbWorldTarget(jc, augmentedRot, rig);
            if (srcBone == null || targetWorld == null) {
                achievedModelWorld.put(bobjBone.name, parentWorld);
                continue;
            }

            extractOrthonormalBind(bobjBone, rBind, rBindInv);
            Matrix3f align = rig.limbRestAlignments.get(bobjBone.name);
            if (align != null) {
                Quaternionf alignQ = new Quaternionf().setFromNormalized(align);
                targetWorld = new Quaternionf(targetWorld).mul(alignQ).normalize();
            }
            Quaternionf appliedWorld = applyConjugatedJoint(
                jc, srcBone, targetWorld, parentWorld, rBind, rBindInv, false, targetPose
            );
            achievedModelWorld.put(bobjBone.name, appliedWorld);
        }

        applyBobjGroundClamp(bobjModel, armature, rig, targetPose);
    }

    /**
     * Exact retargeting for Blockbench / BBS Cubic models (player/steve, steve_bends, custom
     * Blockbench Villager / animal / character .bbs.json models).
     */
    private static void applyToCubicModel(
        MocapPose mocapPose,
        MocapActorConfig config,
        Map<String, Quaternionf> canonicalWorldRot,
        Model cubic,
        Pose targetPose
    ) {
        if (cubic.topGroups == null) {
            return;
        }
        List<String> groupNames = new ArrayList<>();
        Map<String, String> parents = new HashMap<>();
        for (ModelGroup g : cubic.getOrderedGroups()) {
            groupNames.add(g.id);
            if (g.parent != null) {
                parents.put(g.id, g.parent.id);
            }
        }
        SkeletonAutoMapper.ResolvedRig rig = SkeletonAutoMapper.resolve(
            config, groupNames, parents, false, computeCubicRestVectors(cubic)
        );
        Map<String, Quaternionf> resolvedMapRot = augmentOneSegmentLimbRotations(mocapPose, canonicalWorldRot, rig);
        Map<String, MocapJointConfig> resolvedMap = adaptCubicPlayerHierarchy(rig.byTargetBone, cubic);

        Map<String, Quaternionf> achievedCubicWorld = new LinkedHashMap<>();
        for (ModelGroup root : cubic.topGroups) {
            visitCubicGroup(root, new Quaternionf(), mocapPose, resolvedMapRot, resolvedMap, rig, achievedCubicWorld, targetPose);
        }

        applyCubicGroundClamp(cubic, resolvedMap, targetPose);
    }

    /**
     * In BBS Cubic player skins (steve/alex.bbs.json and similar Blockbench rigs), "anchor"/"root"
     * owns the whole hierarchy including legs whereas "body" often owns only the upper torso.
     * Route root translation to "anchor"/"root" whenever "body" does not parent leg bones.
     */
    private static Map<String, MocapJointConfig> adaptCubicPlayerHierarchy(
        Map<String, MocapJointConfig> mappedByTargetBone,
        Model cubic
    ) {
        MocapJointConfig bodyCfg = mappedByTargetBone.get("body");
        if (bodyCfg == null || !bodyCfg.translationEnabled) {
            return mappedByTargetBone;
        }
        ModelGroup bodyGroup = cubic.getGroup("body");
        if (bodyGroup == null) {
            return mappedByTargetBone;
        }
        ModelGroup anchorGroup = cubic.getGroup("anchor");
        if (anchorGroup == null) {
            anchorGroup = cubic.getGroup("root");
        }
        if (anchorGroup == null || mappedByTargetBone.containsKey(anchorGroup.id)) {
            return mappedByTargetBone;
        }
        ModelGroup lowBodyGroup = cubic.getGroup("low_body");
        boolean isPlayerRig = lowBodyGroup != null && bodyGroup.parent == lowBodyGroup;
        boolean bodyParentsLeg = isDescendantGroup(cubic, bodyGroup, "left_leg")
            || isDescendantGroup(cubic, bodyGroup, "right_leg")
            || isDescendantGroup(cubic, bodyGroup, "left_thigh")
            || isDescendantGroup(cubic, bodyGroup, "right_thigh");
        boolean anchorParentsBody = isDescendantOf(bodyGroup, anchorGroup);
        if (!isPlayerRig && (bodyParentsLeg || !anchorParentsBody)) {
            return mappedByTargetBone;
        }

        Map<String, MocapJointConfig> adapted = new LinkedHashMap<>(mappedByTargetBone);
        MocapJointConfig anchorTrans = new MocapJointConfig(bodyCfg.jointName, anchorGroup.id);
        anchorTrans.rotationEnabled = false;
        anchorTrans.translationEnabled = true;
        anchorTrans.translationX = bodyCfg.translationX;
        anchorTrans.translationY = bodyCfg.translationY;
        anchorTrans.translationZ = bodyCfg.translationZ;
        anchorTrans.invertTransX = bodyCfg.invertTransX;
        anchorTrans.invertTransY = bodyCfg.invertTransY;
        anchorTrans.invertTransZ = bodyCfg.invertTransZ;
        anchorTrans.translationScale = bodyCfg.translationScale;
        adapted.put(anchorGroup.id, anchorTrans);

        MocapJointConfig bodyNoTrans = new MocapJointConfig(bodyCfg.jointName, "body");
        bodyNoTrans.rotationEnabled = bodyCfg.rotationEnabled;
        bodyNoTrans.translationEnabled = false;
        bodyNoTrans.rotationX = bodyCfg.rotationX;
        bodyNoTrans.rotationY = bodyCfg.rotationY;
        bodyNoTrans.rotationZ = bodyCfg.rotationZ;
        bodyNoTrans.invertRotX = bodyCfg.invertRotX;
        bodyNoTrans.invertRotY = bodyCfg.invertRotY;
        bodyNoTrans.invertRotZ = bodyCfg.invertRotZ;
        bodyNoTrans.rotationScale = bodyCfg.rotationScale;
        adapted.put("body", bodyNoTrans);
        return adapted;
    }

    private static boolean isDescendantOf(ModelGroup node, ModelGroup ancestor) {
        ModelGroup cur = node;
        while (cur != null) {
            if (cur == ancestor) return true;
            cur = cur.parent;
        }
        return false;
    }

    private static boolean isDescendantGroup(Model cubic, ModelGroup ancestor, String childId) {
        ModelGroup target = cubic.getGroup(childId);
        return target != null && isDescendantOf(target, ancestor);
    }

    private static void visitCubicGroup(
        ModelGroup group,
        Quaternionf parentCubicWorld,
        MocapPose mocapPose,
        Map<String, Quaternionf> canonicalWorldRot,
        Map<String, MocapJointConfig> mappedByTargetBone,
        SkeletonAutoMapper.ResolvedRig rig,
        Map<String, Quaternionf> achievedCubicWorld,
        Pose targetPose
    ) {
        if (group == null) {
            return;
        }

        // Factor in static initial rotation of the group if any (in degrees, ZYX)
        Quaternionf initLocal = new Quaternionf()
            .rotateZ((float) Math.toRadians(group.initial.rotate.z))
            .rotateY((float) Math.toRadians(group.initial.rotate.y))
            .rotateX((float) Math.toRadians(group.initial.rotate.x));
        Quaternionf baseWorld = new Quaternionf(parentCubicWorld).mul(initLocal).normalize();

        MocapJointConfig jc = mappedByTargetBone.get(group.id);
        Quaternionf currentWorld = baseWorld;

        if (jc != null) {
            if (SkeletonAutoMapper.SPECIAL_VILLAGER_ARMS.equals(jc.jointName)) {
                applyVillagerCombinedArms(mocapPose, canonicalWorldRot, group.id, targetPose);
            } else {
                MocapBone srcBone = mocapPose.getBone(jc.jointName);
                Quaternionf targetCanon = resolveLimbWorldTarget(jc, canonicalWorldRot, rig);
                if (srcBone != null && targetCanon != null) {
                    Matrix3f align = rig != null ? rig.limbRestAlignments.get(group.id) : null;
                    if (align != null) {
                        Quaternionf alignQ = new Quaternionf().setFromNormalized(align);
                        targetCanon = new Quaternionf(targetCanon).mul(alignQ).normalize();
                    }
                    // Conjugate canonical rotation by diag(-1, +1, -1) -> negate x & z
                    Quaternionf targetCubic = new Quaternionf(-targetCanon.x, targetCanon.y, -targetCanon.z, targetCanon.w);
                    currentWorld = applyConjugatedJoint(
                        jc, srcBone, targetCubic, baseWorld, new Matrix3f(), new Matrix3f(), true, targetPose
                    );
                }
            }
        }

        achievedCubicWorld.put(group.id, currentWorld);
        if (group.children != null) {
            for (ModelGroup child : group.children) {
                visitCubicGroup(child, currentWorld, mocapPose, canonicalWorldRot, mappedByTargetBone, rig, achievedCubicWorld, targetPose);
            }
        }
    }

    private static final String KEY_1SEG_PREFIX = "__1seg__";

    private static Quaternionf resolveLimbWorldTarget(
        MocapJointConfig jc,
        Map<String, Quaternionf> rotMap,
        SkeletonAutoMapper.ResolvedRig rig
    ) {
        if (rig != null && (rig.oneSegmentArmBones.contains(jc.targetBone) || rig.oneSegmentLegBones.contains(jc.targetBone))) {
            Quaternionf oneSeg = rotMap.get(KEY_1SEG_PREFIX + jc.jointName);
            if (oneSeg != null) {
                return oneSeg;
            }
        }
        return rotMap.get(jc.jointName);
    }

    private static Map<String, Quaternionf> augmentOneSegmentLimbRotations(
        MocapPose mocapPose,
        Map<String, Quaternionf> baseRot,
        SkeletonAutoMapper.ResolvedRig rig
    ) {
        Map<String, Quaternionf> out = new LinkedHashMap<>(baseRot);
        if (rig == null || (rig.oneSegmentArmBones.isEmpty() && rig.oneSegmentLegBones.isEmpty())) {
            return out;
        }
        Quaternionf qTorso = baseRot.getOrDefault(MocapJointId.TORSO, new Quaternionf());
        Quaternionf qPelvis = baseRot.getOrDefault(MocapJointId.PELVIS, new Quaternionf());

        if (!rig.oneSegmentArmBones.isEmpty()) {
            compute1SegOrientation(mocapPose, MocapJointId.LEFT_SHOULDER, MocapJointId.LEFT_ARM, MocapJointId.LEFT_FOREARM,
                qTorso, baseRot.get(MocapJointId.LEFT_ARM), 0.65f, out, KEY_1SEG_PREFIX + MocapJointId.LEFT_ARM);
            compute1SegOrientation(mocapPose, MocapJointId.RIGHT_SHOULDER, MocapJointId.RIGHT_ARM, MocapJointId.RIGHT_FOREARM,
                qTorso, baseRot.get(MocapJointId.RIGHT_ARM), 0.65f, out, KEY_1SEG_PREFIX + MocapJointId.RIGHT_ARM);
        }
        if (!rig.oneSegmentLegBones.isEmpty()) {
            compute1SegOrientation(mocapPose, MocapJointId.LEFT_THIGH, MocapJointId.LEFT_THIGH, MocapJointId.LEFT_LEG,
                qPelvis, baseRot.get(MocapJointId.LEFT_THIGH), 0.72f, out, KEY_1SEG_PREFIX + MocapJointId.LEFT_THIGH);
            compute1SegOrientation(mocapPose, MocapJointId.RIGHT_THIGH, MocapJointId.RIGHT_THIGH, MocapJointId.RIGHT_LEG,
                qPelvis, baseRot.get(MocapJointId.RIGHT_THIGH), 0.72f, out, KEY_1SEG_PREFIX + MocapJointId.RIGHT_THIGH);
        }
        return out;
    }

    private static void compute1SegOrientation(
        MocapPose pose, String startJoint, String upperJoint, String endJoint,
        Quaternionf parentRot, Quaternionf upperRot, float wholeBlend,
        Map<String, Quaternionf> out, String outKey
    ) {
        MocapBone bStart = pose.getBone(MocapJointId.LEFT_THIGH.equals(startJoint) || MocapJointId.RIGHT_THIGH.equals(startJoint)
            ? MocapJointId.PELVIS : startJoint);
        MocapBone bEnd = pose.getBone(endJoint);
        if (bStart == null || bEnd == null || upperRot == null) {
            return;
        }
        Vector3f startPos = bStart.getWorldPosition3D();
        Vector3f endPos = bEnd.getWorldPosition3D();
        if (MocapJointId.LEFT_THIGH.equals(startJoint) || MocapJointId.RIGHT_THIGH.equals(startJoint)) {
            float signX = MocapJointId.LEFT_THIGH.equals(startJoint) ? 0.10f : -0.10f;
            startPos = new Vector3f(startPos).add(parentRot.transform(new Vector3f(signX, 0.0f, 0.0f)));
        }
        Vector3f fullDir = new Vector3f(endPos).sub(startPos);
        if (fullDir.lengthSquared() < 1e-4f) {
            return;
        }
        fullDir.normalize();
        Vector3f dirInParent = new Quaternionf(parentRot).invert().transform(new Vector3f(fullDir)).normalize();
        Quaternionf swing = CanonicalPoseSolver.safeRotationTo(new Vector3f(0, -1, 0), dirInParent, new Vector3f(1, 0, 0));
        Quaternionf wholeWorld = new Quaternionf(parentRot).mul(swing).normalize();
        out.put(outKey, new Quaternionf(upperRot).slerp(wholeWorld, wholeBlend).normalize());
    }

    private static Vector3f limbDirection(MocapPose pose, String startJoint, String endJoint) {
        MocapBone a = pose.getBone(startJoint);
        MocapBone b = pose.getBone(endJoint);
        if (a == null || b == null) {
            return null;
        }
        Vector3f d = new Vector3f(b.getWorldPosition3D()).sub(a.getWorldPosition3D());
        return d.lengthSquared() > 1e-4f ? d.normalize() : null;
    }

    private static Map<String, Vector3f> computeBobjRestVectors(BOBJArmature arm) {
        Map<String, Vector3f> map = new HashMap<>();
        if (arm == null || arm.orderedBones == null) return map;
        Map<String, Vector3f> bonePos = new HashMap<>();
        Map<String, Vector3f> childSum = new HashMap<>();
        Map<String, Integer> childCount = new HashMap<>();

        for (BOBJBone b : arm.orderedBones) {
            bonePos.put(b.name, b.boneMat.getTranslation(new Vector3f()));
        }
        for (BOBJBone b : arm.orderedBones) {
            if (b.parentBone != null && bonePos.containsKey(b.parentBone.name)) {
                Vector3f delta = new Vector3f(bonePos.get(b.name)).sub(bonePos.get(b.parentBone.name));
                if (delta.lengthSquared() > 1e-5f) {
                    childSum.computeIfAbsent(b.parentBone.name, k -> new Vector3f()).add(delta);
                    childCount.merge(b.parentBone.name, 1, Integer::sum);
                }
            }
        }
        for (Map.Entry<String, Vector3f> e : childSum.entrySet()) {
            int c = childCount.getOrDefault(e.getKey(), 1);
            Vector3f avg = new Vector3f(e.getValue()).div(c);
            if (avg.lengthSquared() > 1e-5f) {
                map.put(e.getKey(), avg.normalize());
            }
        }
        return map;
    }

    private static Map<String, Vector3f> computeCubicRestVectors(Model cubic) {
        Map<String, Vector3f> map = new HashMap<>();
        if (cubic == null) return map;
        for (ModelGroup g : cubic.getOrderedGroups()) {
            if (g.cubes != null && !g.cubes.isEmpty()) {
                Vector3f centroid = new Vector3f();
                for (ModelCube c : g.cubes) {
                    centroid.add(c.origin);
                }
                centroid.div(g.cubes.size());
                // Convert Cubic (-X=Left) to Canonical (+X=Left) for consistent rest angle detection
                Vector3f delta = new Vector3f(-(centroid.x - g.initial.pivot.x), centroid.y - g.initial.pivot.y, -(centroid.z - g.initial.pivot.z));
                if (delta.lengthSquared() > 0.25f) {
                    map.put(g.id, delta.normalize());
                }
            }
        }
        return map;
    }

    private static void applyToEmoticonsFallback(
        MocapPose mocapPose,
        Map<String, Quaternionf> canonicalWorldRot,
        Map<String, MocapJointConfig> mappedByTargetBone,
        Pose targetPose
    ) {
        Map<String, Quaternionf> achievedWorld = new LinkedHashMap<>();
        for (Map.Entry<String, MocapJointConfig> entry : mappedByTargetBone.entrySet()) {
            String targetBone = entry.getKey();
            MocapJointConfig jc = entry.getValue();
            MocapBone srcBone = mocapPose.getBone(jc.jointName);
            Quaternionf targetWorld = canonicalWorldRot.get(jc.jointName);
            if (srcBone == null || targetWorld == null) {
                continue;
            }
            Quaternionf parentWorld = resolveFallbackParentWorld(targetBone, achievedWorld);
            Matrix3f bind = EMOTICONS_BIND.getOrDefault(targetBone, new Matrix3f());
            Matrix3f bindInv = new Matrix3f(bind).transpose();
            Quaternionf applied = applyConjugatedJoint(
                jc, srcBone, targetWorld, parentWorld, bind, bindInv, false, targetPose
            );
            achievedWorld.put(targetBone, applied);
        }
        applyEmoticonsFallbackGroundClamp(mappedByTargetBone, targetPose);
    }

    private static Quaternionf resolveFallbackParentWorld(String targetBone, Map<String, Quaternionf> achievedWorld) {
        String cursor = EMOTICONS_PARENTS.get(targetBone);
        while (cursor != null) {
            Quaternionf q = achievedWorld.get(cursor);
            if (q != null) {
                return q;
            }
            cursor = EMOTICONS_PARENTS.get(cursor);
        }
        return new Quaternionf();
    }

    private static void applyToGenericHierarchy(
        MocapPose mocapPose,
        Map<String, Quaternionf> canonicalWorldRot,
        Map<String, MocapJointConfig> mappedByTargetBone,
        Pose targetPose
    ) {
        Map<String, Quaternionf> achievedWorld = new LinkedHashMap<>();
        Matrix3f identity = new Matrix3f();

        for (MocapJointConfig jc : mappedByTargetBone.values()) {
            MocapBone srcBone = mocapPose.getBone(jc.jointName);
            Quaternionf targetWorld = canonicalWorldRot.get(jc.jointName);
            if (srcBone == null || targetWorld == null) {
                continue;
            }
            Quaternionf parentWorld = new Quaternionf();
            MocapBone p = srcBone.getParent();
            outer:
            while (p != null) {
                for (MocapJointConfig cfg : mappedByTargetBone.values()) {
                    if (p.getName().equals(cfg.jointName) && achievedWorld.containsKey(cfg.targetBone)) {
                        parentWorld = achievedWorld.get(cfg.targetBone);
                        break outer;
                    }
                }
                p = p.getParent();
            }
            Quaternionf applied = applyConjugatedJoint(
                jc, srcBone, targetWorld, parentWorld, identity, identity, false, targetPose
            );
            achievedWorld.put(jc.targetBone, applied);
        }
    }

    private static Quaternionf applyConjugatedJoint(
        MocapJointConfig joint,
        MocapBone srcBone,
        Quaternionf targetModelWorld,
        Quaternionf parentModelWorld,
        Matrix3f rBind,
        Matrix3f rBindInv,
        boolean cubicPixels,
        Pose targetPose
    ) {
        PoseTransform transform = targetPose.get(joint.targetBone);
        if (transform == null) {
            transform = new PoseTransform();
            targetPose.transforms.put(joint.targetBone, transform);
        }

        // Override idle/walk Animator cleanly so mocap pose owns controlled bones
        transform.fix = 1.0f;

        Quaternionf actualAppliedWorld = new Quaternionf(parentModelWorld);

        if (joint.rotationEnabled) {
            Quaternionf qRelModel = new Quaternionf(parentModelWorld).invert().mul(targetModelWorld).normalize();
            Matrix3f mRel = qRelModel.get(new Matrix3f());
            Matrix3f mBoneLocal = new Matrix3f(rBindInv).mul(mRel).mul(rBind);

            // Extract exact intrinsic ZYX (rotateZ(z).rotateY(y).rotateX(x)) matching BBS Transform
            Vector3f euler = extractZYXEuler(mBoneLocal, new Vector3f());
            float rx = euler.x * joint.rotationScale * (joint.invertRotX ? -1.0f : 1.0f);
            float ry = euler.y * joint.rotationScale * (joint.invertRotY ? -1.0f : 1.0f);
            float rz = euler.z * joint.rotationScale * (joint.invertRotZ ? -1.0f : 1.0f);

            float outX = joint.rotationX ? rx : transform.rotate.x;
            float outY = joint.rotationY ? ry : transform.rotate.y;
            float outZ = joint.rotationZ ? rz : transform.rotate.z;
            transform.rotate.set(outX, outY, outZ);

            Quaternionf qAppliedBone = new Quaternionf().rotateZ(outZ).rotateY(outY).rotateX(outX).normalize();
            Matrix3f mAppliedRel = new Matrix3f(rBind)
                .mul(qAppliedBone.get(new Matrix3f()))
                .mul(rBindInv);
            Quaternionf qAppliedRel = new Quaternionf().setFromNormalized(mAppliedRel).normalize();
            actualAppliedWorld = new Quaternionf(parentModelWorld).mul(qAppliedRel).normalize();
        }

        if (joint.translationEnabled) {
            Vector3f pos = new Vector3f(srcBone.getPosition());
            if (cubicPixels) {
                // Canonical (+X=Left, +Y=Up, +Z=Fwd) -> Cubic (-X=Left, +Y=Up, -Z=Fwd), 16px = 1 block;
                // ICubicRenderer negates translate.x when translating on GPU.
                pos.set(pos.x * 16.0f, pos.y * 16.0f, -pos.z * 16.0f);
            } else {
                rBindInv.transform(pos);
            }
            float tx = pos.x * joint.translationScale * (joint.invertTransX ? -1.0f : 1.0f);
            float ty = pos.y * joint.translationScale * (joint.invertTransY ? -1.0f : 1.0f);
            float tz = pos.z * joint.translationScale * (joint.invertTransZ ? -1.0f : 1.0f);

            transform.translate.set(
                joint.translationX ? tx : transform.translate.x,
                joint.translationY ? ty : transform.translate.y,
                joint.translationZ ? tz : transform.translate.z
            );
        }

        return actualAppliedWorld;
    }

    private static Map<String, Quaternionf> computeCanonicalWorldRotations(MocapPose mocapPose) {
        Map<String, Quaternionf> world = new LinkedHashMap<>();
        for (MocapBone bone : mocapPose.getBones().values()) {
            computeWorldRecursive(bone, world);
        }
        return world;
    }

    private static Quaternionf computeWorldRecursive(MocapBone bone, Map<String, Quaternionf> out) {
        Quaternionf existing = out.get(bone.getName());
        if (existing != null) {
            return existing;
        }
        Quaternionf local = bone.getRotation() != null ? new Quaternionf(bone.getRotation()) : new Quaternionf();
        Quaternionf res;
        if (bone.getParent() != null) {
            Quaternionf pWorld = computeWorldRecursive(bone.getParent(), out);
            res = new Quaternionf(pWorld).mul(local).normalize();
        } else {
            res = local.normalize();
        }
        out.put(bone.getName(), res);
        return res;
    }

    private static void extractOrthonormalBind(BOBJBone bone, Matrix3f outBind, Matrix3f outInv) {
        bone.boneMat.get3x3(outBind);
        Vector3f c0 = outBind.getColumn(0, new Vector3f());
        Vector3f c1 = outBind.getColumn(1, new Vector3f());
        Vector3f c2 = outBind.getColumn(2, new Vector3f());
        if (c0.lengthSquared() > 1e-6f) { c0.normalize(); }
        if (c1.lengthSquared() > 1e-6f) { c1.normalize(); }
        if (c2.lengthSquared() > 1e-6f) { c2.normalize(); }
        outBind.setColumn(0, c0);
        outBind.setColumn(1, c1);
        outBind.setColumn(2, c2);
        outInv.set(outBind).transpose();
    }

    /**
     * Extracts Euler angles (rx, ry, rz) for M = rotateZ(rz) * rotateY(ry) * rotateX(rx).
     * Uses exact analytical decomposition rather than Quaternionf.getEulerAnglesZYX()
     * so gimbal-lock cases (ry = +-PI/2) and compound multi-axis rotations reconstruct M accurately.
     */
    private static Vector3f extractZYXEuler(Matrix3f m, Vector3f out) {
        // JOML m{col}{row}: row 2 col 0 is m.m02 = -sin(y)
        float sy = Math.max(-1.0f, Math.min(1.0f, -m.m02));
        float ry = (float) Math.asin(sy);
        float rx;
        float rz;
        if (Math.abs(m.m02) < 0.9999f) {
            rx = (float) Math.atan2(m.m12, m.m22);
            rz = (float) Math.atan2(m.m01, m.m00);
        } else {
            rx = 0.0f;
            rz = (float) Math.atan2(-m.m10, m.m11);
        }
        return out.set(rx, ry, rz);
    }

    /**
     * Replaces all keyframes in the Replay's Pose section (either the unified "pose"
     * PoseKeyframeFactory channel or per-bone "pose:<bone>" TransformKeyframeFactory
     * channels) with the sampled motion from a .mocap.json clip.
     */
    /**
     * Populates all pose tracks on a BBS Replay from a .mocap.json clip starting at tick 0
     * and replacing any pre-existing pose tracks.
     */
    public static int injectClipIntoReplay(
        MocapClip clip,
        MocapActorConfig config,
        Replay replay,
        boolean perBoneTracks
    ) {
        return injectClipIntoReplay(clip, config, replay, perBoneTracks, 0, true, 1, false);
    }

    /**
     * Populates a BBS Replay's property tracks with sampled motion from a .mocap.json clip.
     *
     * @param startTick         Film timeline tick where insertion begins (>= 0)
     * @param replaceAll        true to wipe existing pose tracks cleanly; false to replace only [startTick, endTick]
     * @param keyframeStepTicks keyframe thinning step in ticks (1 = full 20 TPS, 2 = 10 TPS, 4 = 5 TPS)
     * @param worldRootMotion   true to write root XZ/Y offset directly into Replay position tracks instead of inside pose
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static int injectClipIntoReplay(
        MocapClip clip,
        MocapActorConfig config,
        Replay replay,
        boolean perBoneTracks,
        int startTick,
        boolean replaceAll,
        int keyframeStepTicks,
        boolean worldRootMotion
    ) {
        if (clip == null || clip.isEmpty() || replay == null) {
            return 0;
        }

        Form form = replay.form.get();
        if (form == null) {
            return 0;
        }

        int safeStart = Math.max(0, startTick);
        int step = Math.max(1, Math.min(10, keyframeStepTicks));
        long durationMs = Math.max(50L, clip.getDurationMs());
        int totalTicks = Math.max(1, (int) Math.ceil((durationMs / 1000.0) * BBS_TICKS_PER_SECOND));
        int endTick = safeStart + totalTicks;

        List<Integer> sampleOffsets = buildSampleOffsets(totalTicks, step);

        if (replaceAll) {
            // Remove any existing pose / pose:* keyframe tracks so captured data cleanly replaces them
            List<String> existingPoseKeys = new ArrayList<>();
            for (Map.Entry<String, KeyframeChannel> entry : replay.properties.properties.entrySet()) {
                String key = entry.getKey();
                if ("pose".equals(key) || key.startsWith("pose:")) {
                    existingPoseKeys.add(key);
                }
            }
            for (String key : existingPoseKeys) {
                KeyframeChannel ch = replay.properties.properties.get(key);
                if (ch != null) {
                    ch.removeAll();
                }
            }
        }

        double baseWorldX = interpolateDoubleChannel(replay.keyframes.x, safeStart, 0.0);
        double baseWorldY = interpolateDoubleChannel(replay.keyframes.y, safeStart, 0.0);
        double baseWorldZ = interpolateDoubleChannel(replay.keyframes.z, safeStart, 0.0);
        float baseYaw = (float) interpolateDoubleChannel(
            replay.keyframes.bodyYaw, safeStart, interpolateDoubleChannel(replay.keyframes.yaw, safeStart, 0.0)
        );

        if (worldRootMotion) {
            if (replaceAll) {
                replay.keyframes.x.removeAll();
                replay.keyframes.y.removeAll();
                replay.keyframes.z.removeAll();
            } else {
                removeKeyframesInRange(replay.keyframes.x, safeStart - 0.001f, endTick + 0.001f);
                removeKeyframesInRange(replay.keyframes.y, safeStart - 0.001f, endTick + 0.001f);
                removeKeyframesInRange(replay.keyframes.z, safeStart - 0.001f, endTick + 0.001f);
            }
        }

        MocapActorConfig effectiveCfg = worldRootMotion ? stripRootTranslationCopy(config) : config;
        int insertedCount = 0;

        List<Float> keyTicks = new ArrayList<>(sampleOffsets.size());
        List<Pose> keyPoses = new ArrayList<>(sampleOffsets.size());
        List<MocapPose> keySamples = new ArrayList<>(sampleOffsets.size());

        for (int tickOffset : sampleOffsets) {
            long timeMs = Math.min(durationMs, Math.round((tickOffset / BBS_TICKS_PER_SECOND) * 1000.0));
            MocapPose sampled = clip.sampleFromStart(timeMs);
            if (sampled == null) {
                continue;
            }
            Pose bbsPose = new Pose();
            applyToForm(sampled, effectiveCfg, form, bbsPose);
            keyTicks.add((float) (safeStart + tickOffset));
            keyPoses.add(bbsPose);
            keySamples.add(sampled);
        }

        if (keyPoses.isEmpty()) {
            return 0;
        }

        // Prevent linear midpoint leg clipping when keyframes are thinned (keyStep > 1)
        if (!worldRootMotion && step > 1) {
            enforcePoseMidpointGroundClearance(form, keyPoses);
        }

        if (!perBoneTracks) {
            KeyframeChannel poseChannel = replay.properties.getOrCreate(form, "pose");
            if (poseChannel == null) {
                return 0;
            }
            if (replaceAll) {
                poseChannel.removeAll();
            } else {
                removeKeyframesInRange(poseChannel, safeStart - 0.001f, endTick + 0.001f);
            }

            for (int i = 0; i < keyPoses.size(); i++) {
                float targetTick = keyTicks.get(i);
                Pose bbsPose = keyPoses.get(i);
                poseChannel.insert(targetTick, bbsPose);
                if (worldRootMotion) {
                    insertReplayWorldRoot(form, bbsPose, keySamples.get(i), config, replay, targetTick, baseWorldX, baseWorldY, baseWorldZ, baseYaw);
                }
                insertedCount++;
            }
            poseChannel.sort();
        } else {
            Map<String, KeyframeChannel> boneChannels = new java.util.LinkedHashMap<>();
            java.util.Set<String> producedBones = new java.util.LinkedHashSet<>();
            for (Pose p : keyPoses) {
                producedBones.addAll(p.transforms.keySet());
            }
            if (producedBones.isEmpty()) {
                SkeletonAutoMapper.ResolvedRig resolvedRig = resolveRigForForm(effectiveCfg, form);
                Collection<MocapJointConfig> activeJoints = resolvedRig.byTargetBone.isEmpty()
                    ? effectiveCfg.getJointList()
                    : resolvedRig.byTargetBone.values();
                for (MocapJointConfig jc : activeJoints) {
                    if (jc.targetBone != null && !jc.targetBone.isEmpty() && (jc.rotationEnabled || jc.translationEnabled)) {
                        producedBones.add(jc.targetBone);
                    }
                }
            }
            for (String boneName : producedBones) {
                KeyframeChannel ch = replay.properties.getOrCreate(form, "pose:" + boneName);
                if (ch != null) {
                    if (replaceAll) {
                        ch.removeAll();
                    } else {
                        removeKeyframesInRange(ch, safeStart - 0.001f, endTick + 0.001f);
                    }
                    boneChannels.put(boneName, ch);
                }
            }

            for (int i = 0; i < keyPoses.size(); i++) {
                float targetTick = keyTicks.get(i);
                Pose bbsPose = keyPoses.get(i);
                for (Map.Entry<String, KeyframeChannel> entry : boneChannels.entrySet()) {
                    PoseTransform pt = bbsPose.transforms.get(entry.getKey());
                    Transform copy = pt != null ? pt.copy() : new Transform();
                    entry.getValue().insert(targetTick, copy);
                }
                if (worldRootMotion) {
                    insertReplayWorldRoot(form, bbsPose, keySamples.get(i), config, replay, targetTick, baseWorldX, baseWorldY, baseWorldZ, baseYaw);
                }
                insertedCount++;
            }
            for (KeyframeChannel ch : boneChannels.values()) {
                ch.sort();
            }
        }

        if (worldRootMotion) {
            replay.keyframes.x.sort();
            replay.keyframes.y.sort();
            replay.keyframes.z.sort();
        }

        replay.properties.cleanUp();

        UIDashboard dashboard = BBSModClient.getDashboard();
        if (dashboard != null) {
            UIFilmPanel filmPanel = dashboard.getPanel(UIFilmPanel.class);
            if (filmPanel != null && filmPanel.replayEditor != null && filmPanel.replayEditor.getReplay() == replay) {
                filmPanel.replayEditor.updateChannelsList();
            }
        }

        return insertedCount;
    }

    private static List<Integer> buildSampleOffsets(int totalTicks, int step) {
        List<Integer> ticks = new ArrayList<>();
        for (int t = 0; t <= totalTicks; t += step) {
            ticks.add(t);
        }
        if (ticks.isEmpty() || ticks.get(ticks.size() - 1) != totalTicks) {
            ticks.add(totalTicks);
        }
        return ticks;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void removeKeyframesInRange(KeyframeChannel ch, float minTick, float maxTick) {
        if (ch == null) {
            return;
        }
        List<mchorse.bbs_mod.utils.keyframes.Keyframe> kfs = ch.getKeyframes();
        for (int i = kfs.size() - 1; i >= 0; i--) {
            float t = kfs.get(i).getTick();
            if (t >= minTick && t <= maxTick) {
                ch.remove(i, false);
            }
        }
        ch.sort();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ModelPart> getMobFormPartsCompat(Class<?> entityClass) {
        try {
            java.lang.reflect.Method m = MobFormRenderer.class.getMethod("getParts");
            Object mapObj = m.invoke(null);
            if (mapObj instanceof Map<?, ?> map) {
                Object val = map.get(entityClass);
                if (val instanceof Map<?, ?> parts) {
                    return (Map<String, ModelPart>) parts;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static double interpolateDoubleChannel(KeyframeChannel<Double> ch, int tick, double fallback) {
        if (ch == null || ch.isEmpty()) {
            return fallback;
        }
        Double v = ch.interpolate((float) tick);
        return v != null ? v : fallback;
    }

    private static MocapActorConfig stripRootTranslationCopy(MocapActorConfig source) {
        MocapActorConfig copy = new MocapActorConfig();
        copy.applyPreset(source.getActivePreset());
        for (Map.Entry<String, MocapJointConfig> entry : source.getJoints().entrySet()) {
            MocapJointConfig dst = copy.getJoint(entry.getKey());
            if (dst != null) {
                dst.fromData(entry.getValue().toData());
                dst.translationEnabled = false;
            }
        }
        return copy;
    }

    private static void insertReplayWorldRoot(
        Form form,
        Pose posedWithoutRootTrans,
        MocapPose sampled,
        MocapActorConfig config,
        Replay replay,
        float targetTick,
        double baseX,
        double baseY,
        double baseZ,
        float baseYaw
    ) {
        MocapBone pelvis = sampled.getBone(MocapJointId.PELVIS);
        if (pelvis == null) {
            return;
        }
        MocapJointConfig jc = config.getJoint(MocapJointId.PELVIS);
        float scale = jc != null ? jc.translationScale : 1.0f;
        float sx = (jc == null || jc.translationX) ? (pelvis.getPosition().x * scale * (jc != null && jc.invertTransX ? -1.0f : 1.0f)) : 0.0f;
        float sy = (jc == null || jc.translationY) ? (pelvis.getPosition().y * scale * (jc != null && jc.invertTransY ? -1.0f : 1.0f)) : 0.0f;
        float sz = (jc == null || jc.translationZ) ? (pelvis.getPosition().z * scale * (jc != null && jc.invertTransZ ? -1.0f : 1.0f)) : 0.0f;

        // Clamp world root Y so rotating legs or crouching never pushes the model below spawn ground baseY
        sy = clampWorldRootY(form, posedWithoutRootTrans, sy);

        Vector3f world = rootOffsetToWorld(new Vector3f(sx, sy, sz), baseYaw);
        replay.keyframes.x.insert(targetTick, baseX + world.x);
        replay.keyframes.y.insert(targetTick, baseY + world.y);
        replay.keyframes.z.insert(targetTick, baseZ + world.z);
    }

    /**
     * Canonical offset (+X = character left, +Z = forward) to world space for an actor whose
     * body faces yawDeg. Same transform as BBS entity rendering: rotateY(-bodyYaw).
     */
    static Vector3f rootOffsetToWorld(Vector3f offset, float yawDeg) {
        return offset.rotateY((float) Math.toRadians(-yawDeg));
    }

    public static float clampWorldRootY(Form form, Pose posedWithoutRootTrans, float requestedY) {
        float minRotClearance = computeRequiredFloorLift(form, posedWithoutRootTrans);
        return Math.max(requestedY, minRotClearance);
    }

    // -------------------------------------------------------------------------
    // Exact Forward-Kinematic Floor Clearance Enforcement (BOBJ / Cubic / Mob)
    // -------------------------------------------------------------------------

    private static final class BobjBoneBounds {
        boolean hasVerts;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
    }

    private static final class BobjGroundData {
        BobjBoneBounds[] perBone;
        float floorMinY;
    }

    private static final class CubicCubeBounds {
        float minX, minY, minZ, maxX, maxY, maxZ;
        ModelCube cube;
    }

    private static final class CubicGroundData {
        final Map<String, List<CubicCubeBounds>> perGroup = new HashMap<>();
        float floorMinY;
    }

    private static final Map<BOBJModel, BobjGroundData> BOBJ_GROUND_CACHE =
        Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Model, CubicGroundData> CUBIC_GROUND_CACHE =
        Collections.synchronizedMap(new WeakHashMap<>());

    private static BobjGroundData getBobjGroundData(BOBJModel bobj, BOBJArmature arm) {
        if (bobj == null || arm == null || arm.orderedBones == null) {
            return null;
        }
        BobjGroundData cached = BOBJ_GROUND_CACHE.get(bobj);
        if (cached != null) {
            return cached;
        }
        int n = arm.orderedBones.size();
        BobjBoneBounds[] bounds = new BobjBoneBounds[n];
        for (int i = 0; i < n; i++) {
            bounds[i] = new BobjBoneBounds();
        }
        float restMinY = Float.MAX_VALUE;

        BOBJLoader.CompiledData mesh = bobj.getMeshData();
        if (mesh != null && mesh.posData != null && mesh.weightData != null && mesh.boneIndexData != null) {
            int vertCount = mesh.posData.length / 3;
            for (int v = 0; v < vertCount; v++) {
                float vx = mesh.posData[v * 3];
                float vy = mesh.posData[v * 3 + 1];
                float vz = mesh.posData[v * 3 + 2];
                restMinY = Math.min(restMinY, vy);

                int bestBone = -1;
                float bestW = 0.25f;
                for (int k = 0; k < 4; k++) {
                    float w = mesh.weightData[v * 4 + k];
                    int bi = mesh.boneIndexData[v * 4 + k];
                    if (w > bestW && bi >= 0 && bi < n) {
                        bestW = w;
                        bestBone = bi;
                    }
                }
                if (bestBone >= 0) {
                    BobjBoneBounds bb = bounds[bestBone];
                    bb.hasVerts = true;
                    bb.minX = Math.min(bb.minX, vx);
                    bb.minY = Math.min(bb.minY, vy);
                    bb.minZ = Math.min(bb.minZ, vz);
                    bb.maxX = Math.max(bb.maxX, vx);
                    bb.maxY = Math.max(bb.maxY, vy);
                    bb.maxZ = Math.max(bb.maxZ, vz);
                }
            }
        } else {
            for (BOBJBone b : arm.orderedBones) {
                Vector3f bp = b.boneMat.getTranslation(new Vector3f());
                BobjBoneBounds bb = bounds[b.index];
                bb.hasVerts = true;
                bb.minX = Math.min(bb.minX, bp.x);
                bb.minY = Math.min(bb.minY, bp.y);
                bb.minZ = Math.min(bb.minZ, bp.z);
                bb.maxX = Math.max(bb.maxX, bp.x);
                bb.maxY = Math.max(bb.maxY, bp.y);
                bb.maxZ = Math.max(bb.maxZ, bp.z);
                restMinY = Math.min(restMinY, bp.y);
            }
        }

        BobjGroundData data = new BobjGroundData();
        data.perBone = bounds;
        data.floorMinY = restMinY < Float.MAX_VALUE ? Math.min(0.0f, restMinY) : 0.0f;
        BOBJ_GROUND_CACHE.put(bobj, data);
        return data;
    }

    private static float evaluateBobjPoseMinY(
        BOBJArmature arm, BobjGroundData data, Pose pose,
        Matrix4f[] outBoneMats, Matrix4f[] outPreMats
    ) {
        int n = arm.orderedBones.size();
        Vector4f tmpV = new Vector4f();
        float posedMinY = Float.MAX_VALUE;

        for (BOBJBone bone : arm.orderedBones) {
            Matrix4f parentMat = bone.parentBone != null ? outBoneMats[bone.parentBone.index] : null;
            Matrix4f preMat = parentMat != null
                ? new Matrix4f(parentMat).mul(bone.relBoneMat)
                : new Matrix4f(bone.relBoneMat);
            outPreMats[bone.index] = preMat;

            Matrix4f mat = new Matrix4f(preMat);
            PoseTransform pt = pose != null ? pose.transforms.get(bone.name) : null;
            if (pt != null) {
                mat.translate(pt.translate);
                if (pt.rotate.z != 0.0f) mat.rotateZ(pt.rotate.z);
                if (pt.rotate.y != 0.0f) mat.rotateY(pt.rotate.y);
                if (pt.rotate.x != 0.0f) mat.rotateX(pt.rotate.x);
                if (pt.rotate2.z != 0.0f) mat.rotateZ(pt.rotate2.z);
                if (pt.rotate2.y != 0.0f) mat.rotateY(pt.rotate2.y);
                if (pt.rotate2.x != 0.0f) mat.rotateX(pt.rotate2.x);
                if (pt.scale.x != 1.0f || pt.scale.y != 1.0f || pt.scale.z != 1.0f) {
                    mat.scale(pt.scale);
                }
            }
            outBoneMats[bone.index] = mat;

            if (data != null && bone.index < n && data.perBone[bone.index].hasVerts) {
                String lower = bone.name.toLowerCase(java.util.Locale.ROOT);
                if (lower.startsWith("misc_")) {
                    continue;
                }
                Matrix4f skin = new Matrix4f(mat).mul(bone.invBoneMat);
                BobjBoneBounds bb = data.perBone[bone.index];
                for (int cx = 0; cx < 2; cx++) {
                    float x = cx == 0 ? bb.minX : bb.maxX;
                    for (int cy = 0; cy < 2; cy++) {
                        float y = cy == 0 ? bb.minY : bb.maxY;
                        for (int cz = 0; cz < 2; cz++) {
                            float z = cz == 0 ? bb.minZ : bb.maxZ;
                            tmpV.set(x, y, z, 1.0f);
                            skin.transform(tmpV);
                            if (tmpV.y < posedMinY) {
                                posedMinY = tmpV.y;
                            }
                        }
                    }
                }
            }
        }
        return posedMinY;
    }

    private static void applyBobjGroundClamp(
        BOBJModel bobj, BOBJArmature arm, SkeletonAutoMapper.ResolvedRig rig, Pose targetPose
    ) {
        BobjGroundData data = getBobjGroundData(bobj, arm);
        if (data == null || arm.orderedBones.isEmpty()) {
            return;
        }
        int n = arm.orderedBones.size();
        Matrix4f[] boneMats = new Matrix4f[n];
        Matrix4f[] preMats = new Matrix4f[n];
        float posedMinY = evaluateBobjPoseMinY(arm, data, targetPose, boneMats, preMats);
        if (posedMinY >= data.floorMinY - 1e-4f || posedMinY == Float.MAX_VALUE) {
            return;
        }

        BOBJBone transBone = findBobjTranslationBone(arm, rig, targetPose);
        if (transBone == null) {
            return;
        }
        float lift = data.floorMinY - posedMinY;
        Matrix3f preRot = preMats[transBone.index].get3x3(new Matrix3f());
        if (Math.abs(preRot.determinant()) < 1e-6f) {
            return;
        }
        Vector3f localLift = preRot.invert().transform(new Vector3f(0.0f, lift, 0.0f));
        PoseTransform pt = targetPose.get(transBone.name);
        if (pt == null) {
            pt = new PoseTransform();
            targetPose.transforms.put(transBone.name, pt);
            pt.fix = 1.0f;
        }
        pt.translate.add(localLift);
    }

    private static BOBJBone findBobjTranslationBone(
        BOBJArmature arm, SkeletonAutoMapper.ResolvedRig rig, Pose pose
    ) {
        if (rig != null) {
            for (MocapJointConfig jc : rig.byTargetBone.values()) {
                if (jc.translationEnabled && arm.bones.containsKey(jc.targetBone)) {
                    return arm.bones.get(jc.targetBone);
                }
            }
        }
        for (String name : new String[] {"body", "anchor", "root", "pelvis"}) {
            BOBJBone b = arm.bones.get(name);
            if (b != null && (pose == null || pose.transforms.containsKey(name) || "body".equals(name) || "anchor".equals(name))) {
                return b;
            }
        }
        return arm.orderedBones.get(0);
    }

    private static CubicGroundData getCubicGroundData(Model cubic) {
        if (cubic == null) {
            return null;
        }
        CubicGroundData cached = CUBIC_GROUND_CACHE.get(cubic);
        if (cached != null) {
            return cached;
        }
        CubicGroundData data = new CubicGroundData();
        for (ModelGroup g : cubic.getOrderedGroups()) {
            if (g.cubes == null || g.cubes.isEmpty()) {
                continue;
            }
            List<CubicCubeBounds> list = new ArrayList<>(g.cubes.size());
            for (ModelCube c : g.cubes) {
                CubicCubeBounds cb = new CubicCubeBounds();
                cb.cube = c;
                if (c.quads != null && !c.quads.isEmpty()) {
                    float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
                    float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
                    for (ModelQuad q : c.quads) {
                        if (q.vertices == null) continue;
                        for (ModelVertex mv : q.vertices) {
                            minX = Math.min(minX, mv.vertex.x);
                            minY = Math.min(minY, mv.vertex.y);
                            minZ = Math.min(minZ, mv.vertex.z);
                            maxX = Math.max(maxX, mv.vertex.x);
                            maxY = Math.max(maxY, mv.vertex.y);
                            maxZ = Math.max(maxZ, mv.vertex.z);
                        }
                    }
                    if (minY < Float.MAX_VALUE) {
                        cb.minX = minX; cb.minY = minY; cb.minZ = minZ;
                        cb.maxX = maxX; cb.maxY = maxY; cb.maxZ = maxZ;
                        list.add(cb);
                        continue;
                    }
                }
                cb.minX = -(c.origin.x + c.size.x) / 16.0f;
                cb.maxX = -c.origin.x / 16.0f;
                cb.minY = c.origin.y / 16.0f;
                cb.maxY = (c.origin.y + c.size.y) / 16.0f;
                cb.minZ = c.origin.z / 16.0f;
                cb.maxZ = (c.origin.z + c.size.z) / 16.0f;
                list.add(cb);
            }
            if (!list.isEmpty()) {
                data.perGroup.put(g.id, list);
            }
        }
        float restMin = evaluateCubicMinY(cubic, data, null, null);
        data.floorMinY = restMin < Float.MAX_VALUE ? Math.min(0.0f, restMin) : 0.0f;
        CUBIC_GROUND_CACHE.put(cubic, data);
        return data;
    }

    private static float evaluateCubicMinY(
        Model cubic, CubicGroundData data, Pose pose, Map<String, Matrix4f> outParentMats
    ) {
        if (cubic == null || cubic.topGroups == null) {
            return Float.MAX_VALUE;
        }
        float[] minY = {Float.MAX_VALUE};
        Matrix4f identity = new Matrix4f();
        for (ModelGroup root : cubic.topGroups) {
            evalCubicGroupRec(root, identity, data, pose, outParentMats, minY);
        }
        return minY[0];
    }

    private static void evalCubicGroupRec(
        ModelGroup g, Matrix4f parentMat, CubicGroundData data, Pose pose,
        Map<String, Matrix4f> outParentMats, float[] minYOut
    ) {
        if (g == null) {
            return;
        }
        if (outParentMats != null) {
            outParentMats.put(g.id, new Matrix4f(parentMat));
        }

        Transform cur = new Transform();
        cur.copy(g.initial);
        PoseTransform pt = pose != null ? pose.transforms.get(g.id) : null;
        if (pt != null) {
            cur.translate.add(pt.translate);
            cur.pivot.add(pt.pivot);
            cur.rotate.add(
                (float) Math.toDegrees(pt.rotate.x),
                (float) Math.toDegrees(pt.rotate.y),
                (float) Math.toDegrees(pt.rotate.z)
            );
            cur.rotate2.add(
                (float) Math.toDegrees(pt.rotate2.x),
                (float) Math.toDegrees(pt.rotate2.y),
                (float) Math.toDegrees(pt.rotate2.z)
            );
            cur.scale.add(pt.scale).sub(1.0f, 1.0f, 1.0f);
        }

        Matrix4f m = new Matrix4f(parentMat);
        m.translate(
            -(cur.translate.x - cur.pivot.x) / 16.0f,
             (cur.translate.y - cur.pivot.y) / 16.0f,
             (cur.translate.z - cur.pivot.z) / 16.0f
        );
        m.translate(cur.pivot.x / 16.0f, cur.pivot.y / 16.0f, cur.pivot.z / 16.0f);
        if (cur.rotate.z != 0.0f) m.rotateZ((float) Math.toRadians(cur.rotate.z));
        if (cur.rotate.y != 0.0f) m.rotateY((float) Math.toRadians(cur.rotate.y));
        if (cur.rotate.x != 0.0f) m.rotateX((float) Math.toRadians(cur.rotate.x));
        if (cur.rotate2.z != 0.0f) m.rotateZ((float) Math.toRadians(cur.rotate2.z));
        if (cur.rotate2.y != 0.0f) m.rotateY((float) Math.toRadians(cur.rotate2.y));
        if (cur.rotate2.x != 0.0f) m.rotateX((float) Math.toRadians(cur.rotate2.x));
        m.scale(cur.scale.x, cur.scale.y, cur.scale.z);
        m.translate(-cur.pivot.x / 16.0f, -cur.pivot.y / 16.0f, -cur.pivot.z / 16.0f);

        if (g.visible) {
            List<CubicCubeBounds> cubes = data.perGroup.get(g.id);
            if (cubes != null) {
                Vector4f v = new Vector4f();
                for (CubicCubeBounds cb : cubes) {
                    Matrix4f cm = m;
                    ModelCube mc = cb.cube;
                    if (mc != null && (mc.rotate.x != 0.0f || mc.rotate.y != 0.0f || mc.rotate.z != 0.0f)) {
                        cm = new Matrix4f(m)
                            .translate(mc.pivot.x / 16.0f, mc.pivot.y / 16.0f, mc.pivot.z / 16.0f);
                        if (mc.rotate.z != 0.0f) cm.rotateZ((float) Math.toRadians(mc.rotate.z));
                        if (mc.rotate.y != 0.0f) cm.rotateY((float) Math.toRadians(mc.rotate.y));
                        if (mc.rotate.x != 0.0f) cm.rotateX((float) Math.toRadians(mc.rotate.x));
                        cm.translate(-mc.pivot.x / 16.0f, -mc.pivot.y / 16.0f, -mc.pivot.z / 16.0f);
                    }
                    for (int cx = 0; cx < 2; cx++) {
                        float x = cx == 0 ? cb.minX : cb.maxX;
                        for (int cy = 0; cy < 2; cy++) {
                            float y = cy == 0 ? cb.minY : cb.maxY;
                            for (int cz = 0; cz < 2; cz++) {
                                float z = cz == 0 ? cb.minZ : cb.maxZ;
                                v.set(x, y, z, 1.0f);
                                cm.transform(v);
                                if (v.y < minYOut[0]) {
                                    minYOut[0] = v.y;
                                }
                            }
                        }
                    }
                }
            }
        }

        if (g.children != null) {
            for (ModelGroup child : g.children) {
                evalCubicGroupRec(child, m, data, pose, outParentMats, minYOut);
            }
        }
    }

    private static void applyCubicGroundClamp(
        Model cubic, Map<String, MocapJointConfig> mappedByTargetBone, Pose targetPose
    ) {
        CubicGroundData data = getCubicGroundData(cubic);
        if (data == null) {
            return;
        }
        Map<String, Matrix4f> parentMats = new HashMap<>();
        float posedMinY = evaluateCubicMinY(cubic, data, targetPose, parentMats);
        if (posedMinY >= data.floorMinY - 1e-4f || posedMinY == Float.MAX_VALUE) {
            return;
        }

        String transGroup = null;
        if (mappedByTargetBone != null) {
            for (MocapJointConfig jc : mappedByTargetBone.values()) {
                if (jc.translationEnabled && cubic.getGroup(jc.targetBone) != null) {
                    transGroup = jc.targetBone;
                    break;
                }
            }
        }
        if (transGroup == null) {
            for (String cand : new String[] {"anchor", "root", "body"}) {
                if (cubic.getGroup(cand) != null) {
                    transGroup = cand;
                    break;
                }
            }
        }
        if (transGroup == null && cubic.topGroups != null && !cubic.topGroups.isEmpty()) {
            transGroup = cubic.topGroups.get(0).id;
        }
        if (transGroup == null) {
            return;
        }

        float liftPx = (data.floorMinY - posedMinY) * 16.0f;
        Matrix4f parentMat = parentMats.getOrDefault(transGroup, new Matrix4f());
        Matrix3f invParent = parentMat.get3x3(new Matrix3f());
        if (Math.abs(invParent.determinant()) > 1e-6f) {
            invParent.invert();
        } else {
            invParent.identity();
        }
        Vector3f localBlockLift = invParent.transform(new Vector3f(0.0f, liftPx, 0.0f));
        // ICubicRenderer.translateGroup negates X in translation
        PoseTransform pt = targetPose.get(transGroup);
        if (pt == null) {
            pt = new PoseTransform();
            targetPose.transforms.put(transGroup, pt);
            pt.fix = 1.0f;
        }
        pt.translate.add(-localBlockLift.x, localBlockLift.y, localBlockLift.z);
    }

    private static void applyEmoticonsFallbackGroundClamp(
        Map<String, MocapJointConfig> mappedByTargetBone, Pose targetPose
    ) {
        PoseTransform bodyPt = targetPose.get("body");
        if (bodyPt == null) {
            return;
        }
        Quaternionf qAnchor = new Quaternionf();
        PoseTransform anchorPt = targetPose.get("anchor");
        if (anchorPt != null) {
            qAnchor.rotateZ(anchorPt.rotate.z).rotateY(anchorPt.rotate.y).rotateX(anchorPt.rotate.x);
        }

        Vector3f bodyWorld = new Vector3f(0.0f, 0.75f, 0.0f);
        Vector3f tBody = new Vector3f(bodyPt.translate);
        ROT_Y_180.transform(tBody);
        bodyWorld.add(qAnchor.transform(tBody));

        Quaternionf qBodyBone = new Quaternionf().rotateZ(bodyPt.rotate.z).rotateY(bodyPt.rotate.y).rotateX(bodyPt.rotate.x);
        Matrix3f mBodyRel = new Matrix3f(ROT_Y_180).mul(qBodyBone.get(new Matrix3f())).mul(ROT_Y_180);
        Quaternionf qBodyWorld = new Quaternionf(qAnchor).mul(new Quaternionf().setFromNormalized(mBodyRel)).normalize();

        float minY = bodyWorld.y;
        // Left & right 2-segment legs: hip (+/-0.125, 0, 0 from body), thigh -0.375, shin -0.375
        String[][] legs = {
            {"left_leg", "low_left_leg"},
            {"right_leg", "low_leg_right"}
        };
        for (int i = 0; i < 2; i++) {
            Vector3f hipPos = new Vector3f(bodyWorld).add(
                qBodyWorld.transform(new Vector3f(i == 0 ? 0.125f : -0.125f, 0.0f, 0.0f))
            );
            Quaternionf qThighWorld = evalEmoticonsBoneWorld(qBodyWorld, targetPose.get(legs[i][0]), ROT_Z_180);
            Vector3f kneePos = new Vector3f(hipPos).add(qThighWorld.transform(new Vector3f(0.0f, -0.375f, 0.0f)));
            Quaternionf qShinWorld = evalEmoticonsBoneWorld(qThighWorld, targetPose.get(legs[i][1]), ROT_Z_180);
            Vector3f footPos = new Vector3f(kneePos).add(qShinWorld.transform(new Vector3f(0.0f, -0.375f, 0.0f)));
            minY = Math.min(minY, Math.min(kneePos.y, footPos.y));
        }

        // Torso & head & arms
        Quaternionf qLowBody = evalEmoticonsBoneWorld(qBodyWorld, targetPose.get("low_body"), ROT_Y_180);
        Vector3f torsoTop = new Vector3f(bodyWorld).add(qBodyWorld.transform(new Vector3f(0.0f, 0.375f, 0.0f)));
        Vector3f headBase = new Vector3f(torsoTop).add(qLowBody.transform(new Vector3f(0.0f, 0.375f, 0.0f)));
        minY = Math.min(minY, headBase.y);
        String[][] arms = {
            {"left_arm", "low_left_arm"},
            {"right_arm", "low_right_arm"}
        };
        for (int i = 0; i < 2; i++) {
            Vector3f shPos = new Vector3f(torsoTop).add(
                qLowBody.transform(new Vector3f(i == 0 ? 0.375f : -0.375f, 0.25f, 0.0f))
            );
            Quaternionf qUpper = evalEmoticonsBoneWorld(qLowBody, targetPose.get(arms[i][0]), ROT_Z_180);
            Vector3f elbPos = new Vector3f(shPos).add(qUpper.transform(new Vector3f(0.0f, -0.25f, 0.0f)));
            Quaternionf qFore = evalEmoticonsBoneWorld(qUpper, targetPose.get(arms[i][1]), ROT_Z_180);
            Vector3f handPos = new Vector3f(elbPos).add(qFore.transform(new Vector3f(0.0f, -0.25f, 0.0f)));
            minY = Math.min(minY, Math.min(elbPos.y, handPos.y));
        }

        if (minY < 0.0f) {
            float lift = -minY;
            Vector3f localLift = new Vector3f(0.0f, lift, 0.0f);
            ROT_Y_180.transform(localLift);
            bodyPt.translate.add(localLift);
        }
    }

    private static Quaternionf evalEmoticonsBoneWorld(Quaternionf parentWorld, PoseTransform pt, Matrix3f bind) {
        if (pt == null) {
            return new Quaternionf(parentWorld);
        }
        Quaternionf qBone = new Quaternionf().rotateZ(pt.rotate.z).rotateY(pt.rotate.y).rotateX(pt.rotate.x);
        Matrix3f mRel = new Matrix3f(bind).mul(qBone.get(new Matrix3f())).mul(bind);
        return new Quaternionf(parentWorld).mul(new Quaternionf().setFromNormalized(mRel)).normalize();
    }

    private static void applyMobFormGroundClamp(
        SkeletonAutoMapper.ResolvedRig rig, MocapJointConfig rootJc, Pose targetPose
    ) {
        PoseTransform rootPt = targetPose.get(rootJc.targetBone);
        if (rootPt == null) {
            return;
        }
        // In Minecraft EntityModel pixel coordinates (+Y DOWN), hip pivot rests at ~12px and feet rest at 24px (leg drop = 12px)
        final float restLegDropPx = 12.0f;
        float maxLegDropPx = 0.0f;
        boolean foundLeg = false;
        Quaternionf rootRot = new Quaternionf().rotateZ(rootPt.rotate.z).rotateY(rootPt.rotate.y).rotateX(rootPt.rotate.x);

        for (MocapJointConfig jc : rig.byTargetBone.values()) {
            if (MocapJointId.LEFT_THIGH.equals(jc.jointName) || MocapJointId.RIGHT_THIGH.equals(jc.jointName)) {
                foundLeg = true;
                PoseTransform legPt = targetPose.get(jc.targetBone);
                Quaternionf qLeg = new Quaternionf(rootRot);
                if (legPt != null) {
                    qLeg.rotateZ(legPt.rotate.z).rotateY(legPt.rotate.y).rotateX(legPt.rotate.x);
                }
                Vector3f downVec = qLeg.transform(new Vector3f(0.0f, 1.0f, 0.0f));
                maxLegDropPx = Math.max(maxLegDropPx, downVec.y * restLegDropPx);
            }
        }
        if (!foundLeg) {
            Vector3f downVec = rootRot.transform(new Vector3f(0.0f, 1.0f, 0.0f));
            maxLegDropPx = Math.max(0.0f, downVec.y * restLegDropPx);
        }

        float footPx = rootPt.translate.y + maxLegDropPx;
        if (footPx > restLegDropPx) {
            // In ModelPart pixel space, decreasing translate.y lifts the character upward toward world +Y
            rootPt.translate.y -= (footPx - restLegDropPx);
        }
    }

    private static float computeRequiredFloorLift(Form form, Pose pose) {
        if (pose == null) {
            return 0.0f;
        }
        IModel targetModel = null;
        if (form instanceof ModelForm mf) {
            ModelInstance inst = ModelFormRenderer.getModel(mf);
            if (inst != null) {
                targetModel = inst.getModel();
            }
        }
        if (targetModel instanceof BOBJModel bobj && bobj.getArmature() != null && bobj.getArmature().orderedBones != null) {
            BOBJArmature arm = bobj.getArmature();
            BobjGroundData data = getBobjGroundData(bobj, arm);
            if (data != null && !arm.orderedBones.isEmpty()) {
                int n = arm.orderedBones.size();
                float minY = evaluateBobjPoseMinY(arm, data, pose, new Matrix4f[n], new Matrix4f[n]);
                if (minY < Float.MAX_VALUE) {
                    return data.floorMinY - minY;
                }
            }
        } else if (targetModel instanceof Model cubic) {
            CubicGroundData data = getCubicGroundData(cubic);
            if (data != null) {
                float minY = evaluateCubicMinY(cubic, data, pose, null);
                if (minY < Float.MAX_VALUE) {
                    return data.floorMinY - minY;
                }
            }
        } else if (form instanceof MobForm mobForm) {
            List<String> bones = FormUtilsClient.getBones(mobForm);
            if (bones != null) {
                float minLegY = 0.75f;
                for (String b : bones) {
                    String lower = b.toLowerCase(java.util.Locale.ROOT);
                    if (lower.contains("leg") && !lower.contains("front")) {
                        PoseTransform pt = pose.transforms.get(b);
                        if (pt != null) {
                            Quaternionf q = new Quaternionf().rotateZ(pt.rotate.z).rotateY(pt.rotate.y).rotateX(pt.rotate.x);
                            Vector3f down = q.transform(new Vector3f(0.0f, 1.0f, 0.0f));
                            minLegY = Math.min(minLegY, 0.75f - down.y * 0.75f);
                        }
                    }
                }
                return -minLegY;
            }
        } else {
            // Fallback kinematic leg reach when live ModelInstance isn't loaded yet
            float legDrop = 0.75f;
            PoseTransform lThigh = pose.transforms.get("left_leg");
            PoseTransform rThigh = pose.transforms.get("right_leg");
            if (lThigh != null || rThigh != null) {
                float maxDrop = 0.0f;
                for (String[] pair : new String[][] {{"left_leg", "low_left_leg"}, {"right_leg", "low_leg_right"}}) {
                    Quaternionf qT = evalEmoticonsBoneWorld(new Quaternionf(), pose.transforms.get(pair[0]), ROT_Z_180);
                    Vector3f kneeOff = qT.transform(new Vector3f(0.0f, -0.375f, 0.0f));
                    Quaternionf qS = evalEmoticonsBoneWorld(qT, pose.transforms.get(pair[1]), ROT_Z_180);
                    Vector3f footOff = new Vector3f(kneeOff).add(qS.transform(new Vector3f(0.0f, -0.375f, 0.0f)));
                    maxDrop = Math.max(maxDrop, -Math.min(kneeOff.y, footOff.y));
                }
                legDrop = maxDrop;
            }
            return -(0.75f - legDrop);
        }
        return 0.0f;
    }

    private static void enforcePoseMidpointGroundClearance(Form form, List<Pose> keyPoses) {
        if (keyPoses.size() < 2) {
            return;
        }
        IModel targetModel = null;
        if (form instanceof ModelForm mf) {
            ModelInstance inst = ModelFormRenderer.getModel(mf);
            if (inst != null) {
                targetModel = inst.getModel();
            }
        }
        if (targetModel == null) {
            return;
        }

        for (int i = 0; i < keyPoses.size() - 1; i++) {
            Pose a = keyPoses.get(i);
            Pose b = keyPoses.get(i + 1);
            Pose mid = new Pose();
            for (String bone : a.transforms.keySet()) {
                PoseTransform pa = a.transforms.get(bone);
                PoseTransform pb = b.transforms.get(bone);
                if (pa != null && pb != null) {
                    PoseTransform pm = (PoseTransform) pa.copy();
                    pm.lerp(pb, 0.5f);
                    mid.transforms.put(bone, pm);
                }
            }
            float lift = computeRequiredFloorLift(form, mid);
            if (lift > 0.004f) {
                if (targetModel instanceof BOBJModel bobj && bobj.getArmature() != null) {
                    BOBJArmature arm = bobj.getArmature();
                    BOBJBone transBone = findBobjTranslationBone(arm, null, a);
                    if (transBone != null) {
                        int n = arm.orderedBones.size();
                        Matrix4f[] boneMats = new Matrix4f[n];
                        Matrix4f[] preMats = new Matrix4f[n];
                        evaluateBobjPoseMinY(arm, getBobjGroundData(bobj, arm), mid, boneMats, preMats);
                        Matrix3f preRot = preMats[transBone.index].get3x3(new Matrix3f());
                        if (Math.abs(preRot.determinant()) > 1e-6f) {
                            Vector3f localLift = preRot.invert().transform(new Vector3f(0.0f, lift, 0.0f));
                            for (Pose p : new Pose[] {a, b}) {
                                PoseTransform pt = p.transforms.get(transBone.name);
                                if (pt != null) pt.translate.add(localLift);
                            }
                        }
                    }
                } else if (targetModel instanceof Model cubic) {
                    String rootName = cubic.getGroup("anchor") != null ? "anchor" : (cubic.getGroup("root") != null ? "root" : "body");
                    float liftPx = lift * 16.0f;
                    for (Pose p : new Pose[] {a, b}) {
                        PoseTransform pt = p.transforms.get(rootName);
                        if (pt != null) pt.translate.y += liftPx;
                    }
                }
            }
        }
    }

    /**
     * Convenience helper that creates a new Emoticons Steve Replay in the active film
     * when no Replay is currently selected.
     */
    public static Replay createDefaultEmoticonsReplay(UIFilmPanel filmPanel, String label) {
        if (filmPanel == null || filmPanel.getData() == null) {
            return null;
        }
        Replay replay = filmPanel.getData().replays.addReplay();
        ModelForm emoticons = new ModelForm();
        emoticons.model.set("emoticons/steve");
        replay.form.set(emoticons);
        replay.label.set(label != null && !label.isEmpty() ? label : "Mocap Actor");
        filmPanel.replayEditor.setReplay(replay);
        return replay;
    }
}
