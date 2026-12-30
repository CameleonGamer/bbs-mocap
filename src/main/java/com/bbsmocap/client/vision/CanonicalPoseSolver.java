package com.bbsmocap.client.vision;

import com.bbsmocap.common.BBSMocapAddon;
import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Unified 3D anatomical pose solver shared by BlazePose ONNX and NVIDIA Maxine AR.
 *
 * Applies:
 * - Camera-to-gravity floor leveling (eliminates forward/side lean from pitched cameras)
 * - Velocity-adaptive One-Euro filtering with micro-jitter deadzones on 3D coords & root offset
 * - Geodesic One-Euro SLERP filtering per bone quaternion (rock-steady still, fast swing response)
 * - Floor-pinned pelvis Y grounding (real crouching vs camera-tilt elevation drift)
 * - Pole-free anatomical hinge orientation for elbows and knees
 */
public class CanonicalPoseSolver {

    private static final float VISIBILITY_THRESHOLD = 0.25f;

    public static class JointSample {
        public final Vector3f worldPos = new Vector3f();
        public float nx;
        public float ny;
        public float confidence;
        public boolean lost;
    }

    /**
     * Normalized anatomical landmark set in camera-aligned right-handed space
     * (+X = image right / subject left, +Y = up, +Z = toward camera).
     */
    public static class CanonicalInput {
        public final Map<String, JointSample> joints = new HashMap<>();
        public JointSample leftHip;
        public JointSample rightHip;
        public JointSample leftEar;
        public JointSample rightEar;
        public JointSample eyesMid;
        public JointSample nose;
        public JointSample earsMid;
        public float pelvisPxX;
        public float pelvisPxY;
        public float depthMeters = 1.8f;
        /** False until a distance was measured: depthMeters is then only a default. */
        public boolean depthKnown = true;
        public float minX;
        public float minY;
        public float maxX;
        public float maxY;
        public int imgWidth;
        public int imgHeight;
    }

    private final Map<String, OneEuroFilter.Vec3Filter> worldFilters = new HashMap<>();
    private final Map<String, OneEuroFilter.QuatFilter> quatFilters = new HashMap<>();
    private final OneEuroFilter.Vec3Filter rootOffsetFilter = new OneEuroFilter.Vec3Filter(1.8f, 0.35f, 0.006f);

    private float baseRootDepthMeters = -1.0f;
    private boolean hasBaseHipPx;
    private float baseHipPxX;
    private float baseHipPxY;

    private volatile boolean pendingNeutralCapture;
    private volatile boolean neutralCalibrated;
    private float yawZeroRad;
    private float statureScale = 1.0f;
    private final Quaternionf neutralSpineCorrection = new Quaternionf();

    private boolean hasPrevFootXZ;
    private float prevFootX;
    private float prevFootZ;
    private boolean hasLockedPelvisXZ;
    private float lockedPelvisX;
    private float lockedPelvisZ;

    public void requestNeutralCalibration() {
        this.pendingNeutralCapture = true;
    }

    public void resetNeutralCalibration() {
        this.pendingNeutralCapture = false;
        this.neutralCalibrated = false;
        this.yawZeroRad = 0.0f;
        this.statureScale = 1.0f;
        this.neutralSpineCorrection.identity();
        this.hasBaseHipPx = false;
        this.baseRootDepthMeters = -1.0f;
        this.hasLockedPelvisXZ = false;
    }

    public boolean isNeutralCalibrated() {
        return this.neutralCalibrated;
    }

    public float getYawZeroDeg() {
        return (float) Math.toDegrees(this.yawZeroRad);
    }

    public float getStatureScale() {
        return this.statureScale;
    }

    public void reset() {
        this.worldFilters.clear();
        this.quatFilters.clear();
        this.rootOffsetFilter.reset();
        this.baseRootDepthMeters = -1.0f;
        this.hasBaseHipPx = false;
        this.hasPrevFootXZ = false;
        this.hasLockedPelvisXZ = false;
        this.pendingNeutralCapture = false;
        this.neutralCalibrated = false;
        this.yawZeroRad = 0.0f;
        this.statureScale = 1.0f;
        this.neutralSpineCorrection.identity();
    }

    public float solve(CanonicalInput in, FloorDetector floorDetector, MocapPose outPose) {
        double nowSec = System.nanoTime() / 1_000_000_000.0;
        float smooth = BBSMocapAddon.getSmoothing();
        float minCutoff = Math.max(0.45f, 4.6f * (1.0f - smooth * 0.84f));
        float beta = 0.95f + (1.0f - smooth) * 1.45f;
        float coordDeadzone = 0.002f + smooth * 0.0045f;
        float quatMinCutoff = Math.max(0.65f, 5.4f * (1.0f - smooth * 0.82f));
        float quatBeta = 1.15f + (1.0f - smooth) * 1.85f;
        float quatDeadzoneRad = (float) Math.toRadians(0.45f + smooth * 1.65f);

        float rootDepthMeters = Math.max(0.55f, Math.min(6.0f, in.depthMeters));
        if (this.baseRootDepthMeters < 0.0f && in.depthKnown) {
            this.baseRootDepthMeters = rootDepthMeters;
        }
        if (!this.hasBaseHipPx) {
            this.hasBaseHipPx = true;
            this.baseHipPxX = in.pelvisPxX;
            this.baseHipPxY = in.pelvisPxY;
        }

        // Update monocular upright tilt estimate before applying level rotation
        JointSample rawPelvis = in.joints.get(MocapJointId.PELVIS);
        JointSample rawTorso = in.joints.get(MocapJointId.TORSO);
        if (floorDetector != null && rawPelvis != null && rawTorso != null) {
            Vector3f rawSpine = new Vector3f(rawTorso.worldPos).sub(rawPelvis.worldPos);
            floorDetector.observeUprightSpine(rawSpine);
        }

        // Level all 3D world landmarks into gravity-aligned space (+Y true vertical up)
        Quaternionf qLevel = floorDetector != null
            ? floorDetector.getLevelRotation(new Quaternionf())
            : new Quaternionf();
        boolean applyLevel = Math.abs(qLevel.w) < 0.99999f;
        if (applyLevel) {
            for (String joint : MocapJointId.ALL) {
                JointSample js = in.joints.get(joint);
                if (js != null) {
                    qLevel.transform(js.worldPos);
                }
            }
            qLevel.transform(in.leftHip.worldPos);
            qLevel.transform(in.rightHip.worldPos);
            qLevel.transform(in.leftEar.worldPos);
            qLevel.transform(in.rightEar.worldPos);
            qLevel.transform(in.eyesMid.worldPos);
            qLevel.transform(in.nose.worldPos);
            qLevel.transform(in.earsMid.worldPos);
        }

        // Handle Neutral / T-Pose zero calibration if requested
        if (this.pendingNeutralCapture) {
            this.captureNeutralBaseline(in, rootDepthMeters);
        }

        if (this.neutralCalibrated && Math.abs(this.yawZeroRad) > 1e-4f) {
            Quaternionf qYawZero = new Quaternionf().rotateY(-this.yawZeroRad);
            Vector3f origin = new Vector3f(in.joints.get(MocapJointId.PELVIS).worldPos);
            for (String joint : MocapJointId.ALL) {
                JointSample js = in.joints.get(joint);
                if (js != null) {
                    rotateAroundPivot(js.worldPos, origin, qYawZero);
                }
            }
            rotateAroundPivot(in.leftHip.worldPos, origin, qYawZero);
            rotateAroundPivot(in.rightHip.worldPos, origin, qYawZero);
            rotateAroundPivot(in.leftEar.worldPos, origin, qYawZero);
            rotateAroundPivot(in.rightEar.worldPos, origin, qYawZero);
            rotateAroundPivot(in.eyesMid.worldPos, origin, qYawZero);
            rotateAroundPivot(in.nose.worldPos, origin, qYawZero);
            rotateAroundPivot(in.earsMid.worldPos, origin, qYawZero);
        }

        // Velocity-adaptive One-Euro filtering on 3D joint positions (hold valid filter state when lost)
        Set<String> lostJoints = new LinkedHashSet<>();
        float confSum = 0.0f;
        int confCount = 0;

        for (String joint : MocapJointId.ALL) {
            JointSample js = in.joints.get(joint);
            boolean outOfFrame = js.nx < 0.015f || js.nx > 0.985f || js.ny < 0.015f || js.ny > 0.985f;
            boolean badFinite = !Float.isFinite(js.worldPos.x) || !Float.isFinite(js.worldPos.y) || !Float.isFinite(js.worldPos.z);
            js.lost = js.confidence < VISIBILITY_THRESHOLD || outOfFrame || badFinite;

            OneEuroFilter.Vec3Filter filter = this.worldFilters.computeIfAbsent(
                joint, k -> new OneEuroFilter.Vec3Filter(minCutoff, beta, coordDeadzone)
            );
            filter.setParameters(minCutoff, beta);
            if (js.lost && filter.isInitialized()) {
                filter.peek(js.worldPos);
            } else if (!badFinite) {
                filter.filter(js.worldPos, nowSec, js.worldPos);
            }

            if (js.lost) {
                lostJoints.add(joint);
            } else {
                confSum += js.confidence;
                confCount++;
            }
        }

        filterAuxWorld("_l_hip", in.leftHip, nowSec, minCutoff, beta, coordDeadzone);
        filterAuxWorld("_r_hip", in.rightHip, nowSec, minCutoff, beta, coordDeadzone);
        filterAuxWorld("_l_ear", in.leftEar, nowSec, minCutoff, beta, coordDeadzone);
        filterAuxWorld("_r_ear", in.rightEar, nowSec, minCutoff, beta, coordDeadzone);
        filterAuxWorld("_eyes_mid", in.eyesMid, nowSec, minCutoff, beta, coordDeadzone);
        filterAuxWorld("_nose", in.nose, nowSec, minCutoff, beta, coordDeadzone);
        filterAuxWorld("_ears_mid", in.earsMid, nowSec, minCutoff, beta, coordDeadzone);

        // Compute pelvis X/Z translation and gravity-leveled Y elevation (jump + crouch)
        float fy = FloorDetector.estimateFocalY(in.imgHeight);
        float rawPelvisX = ((in.pelvisPxX - this.baseHipPxX) / fy) * rootDepthMeters * this.statureScale;
        float baseDepth = this.baseRootDepthMeters < 0.0f ? rootDepthMeters : this.baseRootDepthMeters;
        float rawPelvisZ = Math.max(-1.5f, Math.min(1.5f, (baseDepth - rootDepthMeters) * this.statureScale));
        if (this.neutralCalibrated && Math.abs(this.yawZeroRad) > 1e-4f) {
            float cos = (float) Math.cos(-this.yawZeroRad);
            float sin = (float) Math.sin(-this.yawZeroRad);
            float rx = rawPelvisX * cos + rawPelvisZ * sin;
            float rz = -rawPelvisX * sin + rawPelvisZ * cos;
            rawPelvisX = rx;
            rawPelvisZ = rz;
        }
        float rawPelvisY = Math.max(-0.78f, Math.min(1.05f,
            ((this.baseHipPxY - in.pelvisPxY) / fy) * rootDepthMeters * this.statureScale));

        Vector3f leveledSpine = new Vector3f(in.joints.get(MocapJointId.TORSO).worldPos)
            .sub(in.joints.get(MocapJointId.PELVIS).worldPos);
        float spineUpY = leveledSpine.lengthSquared() > 1e-6f
            ? new Vector3f(leveledSpine).normalize().y
            : 1.0f;

        JointSample lFoot = in.joints.get(MocapJointId.LEFT_FOOT);
        JointSample rFoot = in.joints.get(MocapJointId.RIGHT_FOOT);
        JointSample lAnkle = in.joints.get(MocapJointId.LEFT_LEG);
        JointSample rAnkle = in.joints.get(MocapJointId.RIGHT_LEG);
        JointSample pelvisS = in.joints.get(MocapJointId.PELVIS);

        JointSample lowLeft = (lFoot != null && !lFoot.lost) ? lFoot : lAnkle;
        JointSample lowRight = (rFoot != null && !rFoot.lost) ? rFoot : rAnkle;
        JointSample lowFoot = null;
        if (lowLeft != null && !lowLeft.lost && lowRight != null && !lowRight.lost) {
            lowFoot = lowLeft.worldPos.y <= lowRight.worldPos.y ? lowLeft : lowRight;
        } else if (lowLeft != null && !lowLeft.lost) {
            lowFoot = lowLeft;
        } else if (lowRight != null && !lowRight.lost) {
            lowFoot = lowRight;
        }

        if (floorDetector != null) {
            boolean feetConfident = lowFoot != null && !lowFoot.lost && lowFoot.ny < 0.985f;
            float groundedY = floorDetector.updateAndComputeGroundedPelvisY(
                pelvisS != null ? pelvisS.worldPos : null,
                lowFoot != null ? lowFoot.worldPos : null,
                lowFoot != null ? lowFoot.ny : 0.90f,
                feetConfident,
                rootDepthMeters,
                in.pelvisPxY,
                in.imgHeight,
                spineUpY
            );
            if (floorDetector.hasVerticalBaseline() || floorDetector.isFloorDetected()) {
                rawPelvisY = Math.max(-0.78f, Math.min(1.05f, groundedY * this.statureScale));
            }
        }

        // Ground Lock anti-slide: anchor pelvis XZ micro-drift while lowest stance foot is stationary on floor
        if (BBSMocapAddon.isGroundLockEnabled() && lowFoot != null && !lowFoot.lost && Math.abs(rawPelvisY) < 0.065f) {
            float fx = lowFoot.worldPos.x;
            float fz = lowFoot.worldPos.z;
            if (this.hasPrevFootXZ) {
                float footMove = (float) Math.hypot(fx - this.prevFootX, fz - this.prevFootZ);
                if (footMove < 0.018f) {
                    if (!this.hasLockedPelvisXZ) {
                        this.lockedPelvisX = rawPelvisX;
                        this.lockedPelvisZ = rawPelvisZ;
                        this.hasLockedPelvisXZ = true;
                    } else if (Math.hypot(rawPelvisX - this.lockedPelvisX, rawPelvisZ - this.lockedPelvisZ) < 0.022f) {
                        rawPelvisX = this.lockedPelvisX;
                        rawPelvisZ = this.lockedPelvisZ;
                    } else {
                        this.lockedPelvisX = rawPelvisX;
                        this.lockedPelvisZ = rawPelvisZ;
                    }
                } else {
                    this.hasLockedPelvisXZ = false;
                }
            }
            this.prevFootX = fx;
            this.prevFootZ = fz;
            this.hasPrevFootXZ = true;
        } else {
            this.hasLockedPelvisXZ = false;
            this.hasPrevFootXZ = false;
        }

        Vector3f pelvisOffset = new Vector3f(rawPelvisX, rawPelvisY, rawPelvisZ);
        this.rootOffsetFilter.setParameters(Math.max(1.2f, minCutoff * 0.95f), Math.max(1.8f, beta * 1.4f));
        this.rootOffsetFilter.filter(pelvisOffset, nowSec, pelvisOffset);

        // Compute world rotations in canonical gravity-leveled space (+X=CharLeft, +Y=Up, +Z=Forward)
        Vector3f lHip = in.leftHip.worldPos;
        Vector3f rHip = in.rightHip.worldPos;
        Vector3f lSh = in.joints.get(MocapJointId.LEFT_SHOULDER).worldPos;
        Vector3f rSh = in.joints.get(MocapJointId.RIGHT_SHOULDER).worldPos;

        Vector3f pelvisRight = new Vector3f(lHip).sub(rHip);
        Vector3f shRight = new Vector3f(lSh).sub(rSh);
        Vector3f spineUp = new Vector3f(in.joints.get(MocapJointId.TORSO).worldPos)
            .sub(in.joints.get(MocapJointId.PELVIS).worldPos);
        Vector3f spineDir = spineUp.lengthSquared() > 1e-6f ? new Vector3f(spineUp).normalize() : new Vector3f(0, 1, 0);

        Vector3f stablePelvisRight = new Vector3f(shRight).mul(0.65f).add(new Vector3f(pelvisRight).mul(0.35f));
        Vector3f pelvisUp = new Vector3f(0, 1, 0).lerp(spineDir, 0.30f).normalize();
        Quaternionf qPelvis = orientationFromAxes(stablePelvisRight, pelvisUp, new Quaternionf());
        Vector3f adjustedSpineDir = this.neutralCalibrated
            ? this.neutralSpineCorrection.transform(new Vector3f(spineDir)).normalize()
            : spineDir;
        Quaternionf qTorso = orientationFromAxes(shRight, adjustedSpineDir, new Quaternionf());
        Quaternionf qAbdomen = new Quaternionf(qPelvis).slerp(qTorso, 0.5f);

        Vector3f torsoRightAxis = qTorso.transform(new Vector3f(1, 0, 0)).normalize();

        Vector3f neckDir = new Vector3f(in.joints.get(MocapJointId.HEAD).worldPos)
            .sub(in.joints.get(MocapJointId.TORSO).worldPos);
        Quaternionf qNeck = orientationFromAxes(shRight, neckDir, new Quaternionf());

        Vector3f earVec = new Vector3f(in.leftEar.worldPos).sub(in.rightEar.worldPos);
        if (earVec.lengthSquared() < 1e-5f) {
            earVec.set(shRight);
        }
        Vector3f headFwd = new Vector3f(in.eyesMid.worldPos).sub(in.earsMid.worldPos);
        if (headFwd.lengthSquared() < 1e-5f) {
            headFwd.set(in.nose.worldPos).sub(in.earsMid.worldPos);
        }
        Quaternionf qHead = orientationFromRightForward(earVec, headFwd, new Quaternionf());

        // Arms
        Vector3f lElbPos = in.joints.get(MocapJointId.LEFT_ARM).worldPos;
        Vector3f lWriPos = in.joints.get(MocapJointId.LEFT_FOREARM).worldPos;
        Vector3f lHandPos = in.joints.get(MocapJointId.LEFT_HAND).worldPos;
        Quaternionf qLArm = upperLimbOrientation(lSh, lElbPos, lWriPos, qTorso, true);
        Quaternionf qLFore = childLimbOrientation(lElbPos, lWriPos, qLArm, torsoRightAxis);
        Quaternionf qLHand = childLimbOrientation(lWriPos, lHandPos, qLFore, torsoRightAxis);

        Vector3f rElbPos = in.joints.get(MocapJointId.RIGHT_ARM).worldPos;
        Vector3f rWriPos = in.joints.get(MocapJointId.RIGHT_FOREARM).worldPos;
        Vector3f rHandPos = in.joints.get(MocapJointId.RIGHT_HAND).worldPos;
        Quaternionf qRArm = upperLimbOrientation(rSh, rElbPos, rWriPos, qTorso, true);
        Quaternionf qRFore = childLimbOrientation(rElbPos, rWriPos, qRArm, torsoRightAxis);
        Quaternionf qRHand = childLimbOrientation(rWriPos, rHandPos, qRFore, torsoRightAxis);

        // Legs
        Vector3f pelvisRightAxis = qPelvis.transform(new Vector3f(1, 0, 0)).normalize();
        Vector3f lKneePos = in.joints.get(MocapJointId.LEFT_THIGH).worldPos;
        Vector3f lAnkPos = in.joints.get(MocapJointId.LEFT_LEG).worldPos;
        Vector3f lFootPos = in.joints.get(MocapJointId.LEFT_FOOT).worldPos;
        Quaternionf qLThigh = upperLimbOrientation(lHip, lKneePos, lAnkPos, qPelvis, false);
        Quaternionf qLLeg = childLimbOrientation(lKneePos, lAnkPos, qLThigh, pelvisRightAxis);
        Quaternionf qLFoot = footOrientation(lAnkPos, lFootPos, qLLeg);

        Vector3f rKneePos = in.joints.get(MocapJointId.RIGHT_THIGH).worldPos;
        Vector3f rAnkPos = in.joints.get(MocapJointId.RIGHT_LEG).worldPos;
        Vector3f rFootPos = in.joints.get(MocapJointId.RIGHT_FOOT).worldPos;
        Quaternionf qRThigh = upperLimbOrientation(rHip, rKneePos, rAnkPos, qPelvis, false);
        Quaternionf qRLeg = childLimbOrientation(rKneePos, rAnkPos, qRThigh, pelvisRightAxis);
        Quaternionf qRFoot = footOrientation(rAnkPos, rFootPos, qRLeg);

        Map<String, Quaternionf> worldRot = new HashMap<>();
        worldRot.put(MocapJointId.PELVIS, qPelvis);
        worldRot.put(MocapJointId.ABDOMEN, qAbdomen);
        worldRot.put(MocapJointId.TORSO, qTorso);
        worldRot.put(MocapJointId.NECK, qNeck);
        worldRot.put(MocapJointId.HEAD, qHead);
        worldRot.put(MocapJointId.LEFT_SHOULDER, qTorso);
        worldRot.put(MocapJointId.LEFT_ARM, qLArm);
        worldRot.put(MocapJointId.LEFT_FOREARM, qLFore);
        worldRot.put(MocapJointId.LEFT_HAND, qLHand);
        worldRot.put(MocapJointId.RIGHT_SHOULDER, qTorso);
        worldRot.put(MocapJointId.RIGHT_ARM, qRArm);
        worldRot.put(MocapJointId.RIGHT_FOREARM, qRFore);
        worldRot.put(MocapJointId.RIGHT_HAND, qRHand);
        worldRot.put(MocapJointId.LEFT_THIGH, qLThigh);
        worldRot.put(MocapJointId.LEFT_LEG, qLLeg);
        worldRot.put(MocapJointId.LEFT_FOOT, qLFoot);
        worldRot.put(MocapJointId.RIGHT_THIGH, qRThigh);
        worldRot.put(MocapJointId.RIGHT_LEG, qRLeg);
        worldRot.put(MocapJointId.RIGHT_FOOT, qRFoot);

        outPose.getBones().clear();
        buildBone(outPose, MocapJointId.PELVIS, null, pelvisOffset, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.ABDOMEN, MocapJointId.PELVIS, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.TORSO, MocapJointId.ABDOMEN, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.NECK, MocapJointId.TORSO, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.HEAD, MocapJointId.NECK, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);

        buildBone(outPose, MocapJointId.LEFT_SHOULDER, MocapJointId.TORSO, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.LEFT_ARM, MocapJointId.LEFT_SHOULDER, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.LEFT_FOREARM, MocapJointId.LEFT_ARM, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.LEFT_HAND, MocapJointId.LEFT_FOREARM, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);

        buildBone(outPose, MocapJointId.RIGHT_SHOULDER, MocapJointId.TORSO, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.RIGHT_ARM, MocapJointId.RIGHT_SHOULDER, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.RIGHT_FOREARM, MocapJointId.RIGHT_ARM, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.RIGHT_HAND, MocapJointId.RIGHT_FOREARM, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);

        buildBone(outPose, MocapJointId.LEFT_THIGH, MocapJointId.PELVIS, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.LEFT_LEG, MocapJointId.LEFT_THIGH, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.LEFT_FOOT, MocapJointId.LEFT_LEG, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);

        buildBone(outPose, MocapJointId.RIGHT_THIGH, MocapJointId.PELVIS, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.RIGHT_LEG, MocapJointId.RIGHT_THIGH, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);
        buildBone(outPose, MocapJointId.RIGHT_FOOT, MocapJointId.RIGHT_LEG, null, in.joints, worldRot, nowSec, quatMinCutoff, quatBeta, quatDeadzoneRad);

        outPose.setRootBone(MocapJointId.PELVIS);
        outPose.setLostJoints(lostJoints);

        float avgConf = confCount > 0 ? (confSum / confCount) : 0.0f;
        float completeness = (float) (MocapJointId.ALL.size() - lostJoints.size()) / MocapJointId.ALL.size();
        float quality = Math.max(0.0f, Math.min(100.0f, avgConf * completeness * 100.0f));
        outPose.setTrackingQuality(quality);

        if (floorDetector != null) {
            outPose.setFloorInfo(
                floorDetector.isFloorDetected(),
                floorDetector.getFloorNormalizedY(),
                floorDetector.getCameraTiltDeg()
            );
        } else {
            outPose.setFloorInfo(false, 0.90f, 0.0f);
        }

        float wDenom = Math.max(1, in.imgWidth);
        float hDenom = Math.max(1, in.imgHeight);
        outPose.setSubjectBounds(
            clamp01(in.minX / wDenom),
            clamp01(in.minY / hDenom),
            clamp01(in.maxX / wDenom),
            clamp01(in.maxY / hDenom)
        );
        return quality;
    }

    private void buildBone(
        MocapPose pose,
        String name,
        String parentName,
        Vector3f rootTranslation,
        Map<String, JointSample> samples,
        Map<String, Quaternionf> worldRot,
        double nowSec,
        float quatMinCutoff,
        float quatBeta,
        float quatDeadzoneRad
    ) {
        JointSample js = samples.get(name);
        Quaternionf qWorld = new Quaternionf(worldRot.getOrDefault(name, new Quaternionf()));
        Quaternionf qLocal = new Quaternionf(qWorld);

        if (parentName != null) {
            Quaternionf qParent = worldRot.get(parentName);
            if (qParent != null) {
                qLocal = new Quaternionf(qParent).invert().mul(qWorld).normalize();
            }
        }

        // Geodesic One-Euro quaternion smoothing; hold last orientation if limb becomes lost
        OneEuroFilter.QuatFilter qFilter = this.quatFilters.get(name);
        if (js.lost && qFilter != null) {
            qFilter.peek(qLocal);
        } else {
            if (qFilter == null) {
                qFilter = new OneEuroFilter.QuatFilter(quatMinCutoff, quatBeta, quatDeadzoneRad);
                this.quatFilters.put(name, qFilter);
            } else {
                qFilter.setParameters(quatMinCutoff, quatBeta);
            }
            qFilter.filter(qLocal, nowSec, qLocal);
        }

        Vector3f localPos = new Vector3f();
        if (rootTranslation != null) {
            localPos.set(rootTranslation);
        } else if (parentName != null) {
            JointSample parentSample = samples.get(parentName);
            if (parentSample != null) {
                localPos.set(js.worldPos).sub(parentSample.worldPos);
            }
        }

        MocapBone bone = pose.addBone(name, localPos, qLocal);
        bone.setWorldPosition3D(js.worldPos);
        bone.setPreviewNormalizedPos(js.nx, js.ny);
        bone.setConfidence(js.confidence);
        bone.setLost(js.lost);

        if (parentName != null) {
            MocapBone parent = pose.getBone(parentName);
            if (parent != null) {
                bone.setParent(parent);
            }
        }
    }

    private void filterAuxWorld(
        String key, JointSample js, double nowSec, float minCutoff, float beta, float deadzone
    ) {
        if (js == null) {
            return;
        }
        boolean badFinite = !Float.isFinite(js.worldPos.x) || !Float.isFinite(js.worldPos.y) || !Float.isFinite(js.worldPos.z);
        OneEuroFilter.Vec3Filter filter = this.worldFilters.computeIfAbsent(
            key, k -> new OneEuroFilter.Vec3Filter(minCutoff, beta, deadzone)
        );
        filter.setParameters(minCutoff, beta);
        if ((badFinite || js.confidence < VISIBILITY_THRESHOLD * 0.75f) && filter.isInitialized()) {
            filter.peek(js.worldPos);
        } else if (!badFinite) {
            filter.filter(js.worldPos, nowSec, js.worldPos);
        }
    }

    public static Quaternionf orientationFromAxes(Vector3f rightIn, Vector3f upIn, Quaternionf out) {
        if (rightIn.lengthSquared() < 1e-6f || upIn.lengthSquared() < 1e-6f) {
            return out.identity();
        }
        Vector3f y = new Vector3f(upIn).normalize();
        Vector3f x = new Vector3f(rightIn).normalize();
        Vector3f z = new Vector3f(x).cross(y);
        if (z.lengthSquared() < 1e-6f) {
            return out.identity();
        }
        z.normalize();
        x.set(y).cross(z).normalize();
        Matrix3f m = new Matrix3f(x.x, x.y, x.z, y.x, y.y, y.z, z.x, z.y, z.z);
        return out.setFromNormalized(m).normalize();
    }

    public static Quaternionf orientationFromRightForward(Vector3f rightIn, Vector3f fwdIn, Quaternionf out) {
        if (rightIn.lengthSquared() < 1e-6f || fwdIn.lengthSquared() < 1e-6f) {
            return out.identity();
        }
        Vector3f x = new Vector3f(rightIn).normalize();
        Vector3f z = new Vector3f(fwdIn).normalize();
        Vector3f y = new Vector3f(z).cross(x);
        if (y.lengthSquared() < 1e-6f) {
            return out.identity();
        }
        y.normalize();
        z.set(x).cross(y).normalize();
        Matrix3f m = new Matrix3f(x.x, x.y, x.z, y.x, y.y, y.z, z.x, z.y, z.z);
        return out.setFromNormalized(m).normalize();
    }

    public static Quaternionf upperLimbOrientation(
        Vector3f start, Vector3f mid, Vector3f childEnd, Quaternionf parentRot, boolean isArm
    ) {
        Vector3f dir = new Vector3f(mid).sub(start);
        if (dir.lengthSquared() < 1e-6f) {
            return new Quaternionf(parentRot);
        }
        dir.normalize();

        Vector3f dirInParent = new Quaternionf(parentRot).invert().transform(new Vector3f(dir)).normalize();
        Quaternionf swing = safeRotationTo(new Vector3f(0, -1, 0), dirInParent, new Vector3f(1, 0, 0));
        Quaternionf baseWorld = new Quaternionf(parentRot).mul(swing).normalize();

        Vector3f childDir = new Vector3f(childEnd).sub(mid);
        if (childDir.lengthSquared() < 1e-6f) {
            return baseWorld;
        }
        childDir.normalize();

        Vector3f hingeCross = isArm
            ? new Vector3f(childDir).cross(dir)
            : new Vector3f(dir).cross(childDir);
        float bendSin = hingeCross.length();
        if (bendSin < 0.22f) {
            return baseWorld;
        }
        hingeCross.div(bendSin);

        Vector3f baseX = baseWorld.transform(new Vector3f(1, 0, 0));
        Vector3f baseXProj = new Vector3f(baseX).sub(new Vector3f(dir).mul(baseX.dot(dir)));
        if (baseXProj.lengthSquared() < 1e-6f) {
            baseXProj.set(hingeCross);
        } else {
            baseXProj.normalize();
        }
        if (baseXProj.dot(hingeCross) < 0.0f) {
            return baseWorld;
        }

        float weight = Math.max(0.0f, Math.min(1.0f, (bendSin - 0.22f) / 0.35f));
        Vector3f xAxis = new Vector3f(baseXProj).lerp(hingeCross, weight).normalize();
        Vector3f yAxis = new Vector3f(dir).negate().normalize();
        Vector3f zAxis = new Vector3f(xAxis).cross(yAxis).normalize();
        xAxis.set(yAxis).cross(zAxis).normalize();
        Matrix3f m = new Matrix3f(
            xAxis.x, xAxis.y, xAxis.z,
            yAxis.x, yAxis.y, yAxis.z,
            zAxis.x, zAxis.y, zAxis.z
        );
        return new Quaternionf().setFromNormalized(m).normalize();
    }

    public static Quaternionf childLimbOrientation(
        Vector3f start, Vector3f end, Quaternionf parentWorld, Vector3f fallbackRight
    ) {
        Vector3f dir = new Vector3f(end).sub(start);
        if (dir.lengthSquared() < 1e-6f) {
            return new Quaternionf(parentWorld);
        }
        dir.normalize();

        Vector3f yAxis = new Vector3f(dir).negate();
        Vector3f parentX = parentWorld.transform(new Vector3f(1, 0, 0));
        Vector3f xAxis = new Vector3f(parentX).sub(new Vector3f(yAxis).mul(parentX.dot(yAxis)));
        if (xAxis.lengthSquared() < 1e-4f) {
            xAxis.set(fallbackRight).sub(new Vector3f(yAxis).mul(fallbackRight.dot(yAxis)));
        }
        if (xAxis.lengthSquared() < 1e-4f) {
            Vector3f dirInParent = new Quaternionf(parentWorld).invert().transform(new Vector3f(dir)).normalize();
            Quaternionf sw = safeRotationTo(new Vector3f(0, -1, 0), dirInParent, new Vector3f(1, 0, 0));
            return new Quaternionf(parentWorld).mul(sw).normalize();
        }
        xAxis.normalize();
        Vector3f zAxis = new Vector3f(xAxis).cross(yAxis).normalize();
        xAxis.set(yAxis).cross(zAxis).normalize();
        Matrix3f m = new Matrix3f(
            xAxis.x, xAxis.y, xAxis.z,
            yAxis.x, yAxis.y, yAxis.z,
            zAxis.x, zAxis.y, zAxis.z
        );
        return new Quaternionf().setFromNormalized(m).normalize();
    }

    public static Quaternionf footOrientation(Vector3f ankle, Vector3f footMid, Quaternionf shinWorld) {
        Vector3f fwd = new Vector3f(footMid).sub(ankle);
        if (fwd.lengthSquared() < 1e-6f) {
            return new Quaternionf(shinWorld);
        }
        fwd.normalize();
        Vector3f shinX = shinWorld.transform(new Vector3f(1, 0, 0)).normalize();
        return orientationFromRightForward(shinX, fwd, new Quaternionf());
    }

    public static Quaternionf safeRotationTo(Vector3f fromNorm, Vector3f toNorm, Vector3f fallbackAxis) {
        float dot = Math.max(-1.0f, Math.min(1.0f, fromNorm.dot(toNorm)));
        if (dot > 0.9999f) {
            return new Quaternionf().identity();
        }
        if (dot < -0.9995f) {
            Vector3f axis = new Vector3f(fallbackAxis).normalize();
            return new Quaternionf().fromAxisAngleRad(axis.x, axis.y, axis.z, (float) Math.PI);
        }
        return new Quaternionf().rotationTo(fromNorm, toNorm).normalize();
    }

    private void captureNeutralBaseline(CanonicalInput in, float rootDepthMeters) {
        this.baseRootDepthMeters = in.depthKnown ? rootDepthMeters : -1.0f;
        this.baseHipPxX = in.pelvisPxX;
        this.baseHipPxY = in.pelvisPxY;
        this.hasBaseHipPx = true;
        this.hasLockedPelvisXZ = false;

        JointSample lSh = in.joints.get(MocapJointId.LEFT_SHOULDER);
        JointSample rSh = in.joints.get(MocapJointId.RIGHT_SHOULDER);
        Vector3f rightXZ = new Vector3f(1, 0, 0);
        if (lSh != null && rSh != null) {
            Vector3f shVec = new Vector3f(lSh.worldPos).sub(rSh.worldPos);
            Vector3f hipVec = new Vector3f(in.leftHip.worldPos).sub(in.rightHip.worldPos);
            rightXZ.set(shVec).mul(0.65f).add(hipVec.mul(0.35f));
            rightXZ.y = 0.0f;
            if (rightXZ.lengthSquared() > 1e-5f) {
                rightXZ.normalize();
                this.yawZeroRad = (float) Math.atan2(-rightXZ.z, rightXZ.x);
            }
        }

        JointSample torso = in.joints.get(MocapJointId.TORSO);
        JointSample pelvis = in.joints.get(MocapJointId.PELVIS);
        if (torso != null && pelvis != null) {
            Vector3f sp = new Vector3f(torso.worldPos).sub(pelvis.worldPos);
            if (Math.abs(this.yawZeroRad) > 1e-4f) {
                new Quaternionf().rotateY(-this.yawZeroRad).transform(sp);
            }
            if (sp.lengthSquared() > 1e-5f) {
                sp.normalize();
                Quaternionf fullAlign = safeRotationTo(sp, new Vector3f(0, 1, 0), new Vector3f(1, 0, 0));
                if (fullAlign.angle() < 0.42f) {
                    this.neutralSpineCorrection.identity().slerp(fullAlign, 0.65f).normalize();
                } else {
                    this.neutralSpineCorrection.identity();
                }
            }
        }

        JointSample head = in.joints.get(MocapJointId.HEAD);
        JointSample lFoot = in.joints.get(MocapJointId.LEFT_FOOT);
        JointSample rFoot = in.joints.get(MocapJointId.RIGHT_FOOT);
        if (head != null && (lFoot != null || rFoot != null)) {
            float footY = lFoot != null && rFoot != null
                ? Math.min(lFoot.worldPos.y, rFoot.worldPos.y)
                : (lFoot != null ? lFoot.worldPos.y : rFoot.worldPos.y);
            float heightSpan = head.worldPos.y - footY;
            if (heightSpan > 0.75f && heightSpan < 2.30f) {
                this.statureScale = Math.max(0.72f, Math.min(1.40f, 1.56f / heightSpan));
            }
        }

        this.neutralCalibrated = true;
        this.pendingNeutralCapture = false;
    }

    private static void rotateAroundPivot(Vector3f p, Vector3f pivot, Quaternionf rot) {
        p.sub(pivot);
        rot.transform(p);
        p.add(pivot);
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }
}
