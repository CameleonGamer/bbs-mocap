package com.bbsmocap.client.vision;

import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Estimates the physical ground plane and camera pitch/roll tilt:
 * 1) Directly in 3D via RANSAC + least-squares plane fitting on Kinect depth
 *    during Environment Capture.
 * 2) Adaptively from monocular grounded feet + upright standing spine when no
 *    depth floor points are visible (Webcam / Smartphone LAN / high-desk camera).
 *
 * Provides camera-to-gravity leveling so characters stay strictly vertical
 * even when the camera is tilted, plus floor-contact grounding for pelvis height.
 */
public class FloorDetector {

    private static final float KINECT_FX = 575.0f;
    private static final float KINECT_FY = 575.0f;
    private static final int RANSAC_ITERS = 70;
    private static final float INLIER_THRESH_M = 0.038f;

    private final Object lock = new Object();

    private boolean depthFloorFound;
    private boolean monocularFloorFound;
    private final Vector3f floorNormal = new Vector3f(0.0f, 1.0f, 0.0f);
    private final Quaternionf levelRotation = new Quaternionf();
    private float cameraHeightMeters = 1.1f;
    private float cameraTiltDeg;
    private float floorHorizonNormY = 0.90f;

    // Monocular / runtime floor & vertical hip grounding state
    private float standingLegSpanMeters = -1.0f;
    private float smoothedFootNormY = 0.90f;
    private boolean hasStandingBaseline;
    private boolean hasHipBaseline;
    private float standingHipLeveledY;
    private float standingFootLeveledY;
    // Latest hip and foot seen by the camera, before leveling
    private final Vector3f lastHipCam = new Vector3f();
    private final Vector3f lastFootCam = new Vector3f();

    public void reset() {
        synchronized (this.lock) {
            this.depthFloorFound = false;
            this.monocularFloorFound = false;
            this.floorNormal.set(0.0f, 1.0f, 0.0f);
            this.levelRotation.identity();
            this.cameraHeightMeters = 1.1f;
            this.cameraTiltDeg = 0.0f;
            this.floorHorizonNormY = 0.90f;
            this.standingLegSpanMeters = -1.0f;
            this.smoothedFootNormY = 0.90f;
            this.hasStandingBaseline = false;
            this.hasHipBaseline = false;
            this.standingHipLeveledY = 0.0f;
            this.standingFootLeveledY = -0.90f;
        }
    }

    public static float estimateFocalY(float imgHeight) {
        return imgHeight > 0.0f ? imgHeight * (KINECT_FY / 480.0f) : KINECT_FY;
    }

    public boolean hasVerticalBaseline() {
        synchronized (this.lock) {
            return this.hasHipBaseline || this.hasStandingBaseline || this.depthFloorFound;
        }
    }

    public boolean isFloorDetected() {
        synchronized (this.lock) {
            return this.depthFloorFound || this.monocularFloorFound;
        }
    }

    public boolean isDepthFloorDetected() {
        synchronized (this.lock) {
            return this.depthFloorFound;
        }
    }

    public float getCameraTiltDeg() {
        synchronized (this.lock) {
            return this.cameraTiltDeg;
        }
    }

    public float getCameraHeightMeters() {
        synchronized (this.lock) {
            return this.cameraHeightMeters;
        }
    }

    public float getFloorNormalizedY() {
        synchronized (this.lock) {
            return this.floorHorizonNormY;
        }
    }

    public Quaternionf getLevelRotation(Quaternionf out) {
        synchronized (this.lock) {
            return out.set(this.levelRotation);
        }
    }

    /**
     * Fits the floor plane from averaged static depth pixels captured during Environment Calibration.
     * Camera space matches canonical tracking coordinates: +X right in image, +Y up, +Z toward camera (-depth).
     */
    public boolean fitFromDepthCloud(float[] depthMm, int width, int height) {
        if (depthMm == null || width <= 0 || height <= 0 || depthMm.length != width * height) {
            return false;
        }

        List<Vector3f> pts = new ArrayList<>();
        float cx = width * 0.5f;
        float cy = height * 0.5f;
        int startY = (int) (height * 0.45f);

        for (int y = startY; y < height; y += 4) {
            for (int x = 16; x < width - 16; x += 4) {
                float d = depthMm[y * width + x];
                if (d > 650.0f && d < 4800.0f) {
                    float zDist = d / 1000.0f;
                    float px = ((x - cx) / KINECT_FX) * zDist;
                    float py = ((cy - y) / KINECT_FY) * zDist;
                    float pz = -zDist;
                    pts.add(new Vector3f(px, py, pz));
                }
            }
        }

        if (pts.size() < 240) {
            return false;
        }

        Random rng = new Random(42L);
        int n = pts.size();
        Vector3f bestNormal = null;
        float bestD = 0.0f;
        int bestInliers = 0;

        Vector3f v1 = new Vector3f();
        Vector3f v2 = new Vector3f();
        Vector3f candN = new Vector3f();

        for (int it = 0; it < RANSAC_ITERS; it++) {
            int i0 = rng.nextInt(n);
            int i1 = rng.nextInt(n);
            int i2 = rng.nextInt(n);
            if (i0 == i1 || i1 == i2 || i0 == i2) {
                continue;
            }
            Vector3f p0 = pts.get(i0);
            Vector3f p1 = pts.get(i1);
            Vector3f p2 = pts.get(i2);

            v1.set(p1).sub(p0);
            v2.set(p2).sub(p0);
            candN.set(v1).cross(v2);
            float len = candN.length();
            if (len < 1e-4f) {
                continue;
            }
            candN.div(len);
            if (candN.y < 0.0f) {
                candN.negate();
            }
            // Must be roughly horizontal (within ~42 deg of horizontal floor)
            if (candN.y < 0.74f) {
                continue;
            }

            float d = -candN.dot(p0);
            int count = 0;
            for (Vector3f p : pts) {
                if (Math.abs(candN.dot(p) + d) <= INLIER_THRESH_M) {
                    count++;
                }
            }

            if (count > bestInliers) {
                bestInliers = count;
                bestNormal = new Vector3f(candN);
                bestD = d;
            }
        }

        if (bestNormal == null || bestInliers < Math.max(140, n / 6)) {
            return false;
        }

        // Refine plane centroid and normal over all inliers
        Vector3f centroid = new Vector3f();
        List<Vector3f> inliers = new ArrayList<>(bestInliers);
        for (Vector3f p : pts) {
            if (Math.abs(bestNormal.dot(p) + bestD) <= INLIER_THRESH_M) {
                inliers.add(p);
                centroid.add(p);
            }
        }
        centroid.div(inliers.size());

        Vector3f refinedN = fitPlaneNormal(inliers, centroid, bestNormal);
        float heightAboveFloor = centroid.dot(refinedN) < 0.0f ? -centroid.dot(refinedN) : centroid.dot(refinedN);
        // Since floor points sit below camera (p.y < 0), camera height = refinedN.dot(centroid) negated
        float signedD = -refinedN.dot(centroid);
        if (signedD < 0.15f || signedD > 3.2f) {
            return false;
        }

        // Compute normalized Y where floor hits a standard standing depth (e.g. centroid distance)
        float refDist = Math.max(1.2f, Math.min(3.5f, -centroid.z));
        float fy = estimateFocalY(height);
        // Point on floor directly below camera center x=0 at depth z = -refDist:
        // refinedN.y * y + refinedN.z * (-refDist) + signedD = 0
        float floorCamY = (refinedN.z * refDist - signedD) / Math.max(0.5f, refinedN.y);
        float normY = Math.max(0.55f, Math.min(0.97f, 0.5f - (floorCamY * fy / refDist) / height));

        Quaternionf level = new Quaternionf().rotationTo(refinedN, new Vector3f(0.0f, 1.0f, 0.0f)).normalize();
        // Pitch angle in degrees (+ = camera pitched downward seeing floor rising in -Z)
        float tiltDeg = (float) Math.toDegrees(Math.atan2(refinedN.z, refinedN.y));

        synchronized (this.lock) {
            this.floorNormal.set(refinedN);
            this.levelRotation.set(level);
            this.cameraHeightMeters = signedD;
            this.cameraTiltDeg = tiltDeg;
            this.floorHorizonNormY = normY;
            this.depthFloorFound = true;
        }
        return true;
    }

    /**
     * Updates monocular foot-floor reference when depth floor wasn't captured,
     * and refines live pelvis height relative to floor / standing leg stature.
     *
     * @param pelvisWorld hip center world pos (leveled)
     * @param lowFootWorld lowest foot/ankle world pos (leveled)
     * @param footScreenNormY lowest foot/ankle screen normalized Y (0..1)
     * @param feetConfident true when ankles/feet are clearly tracked in frame
     * @return grounded pelvis Y offset in blocks/meters (0 when standing upright, negative on crouch/squat)
     */
    public float updateAndComputeGroundedPelvisY(
        Vector3f pelvisWorld,
        Vector3f lowFootWorld,
        float footScreenNormY,
        boolean feetConfident,
        float depthMeters,
        float pelvisScreenY,
        float imgHeight
    ) {
        return this.updateAndComputeGroundedPelvisY(
            pelvisWorld, lowFootWorld, footScreenNormY, feetConfident,
            depthMeters, pelvisScreenY, imgHeight, 1.0f
        );
    }

    /**
     * Computes true gravity-leveled vertical pelvis displacement (blocks/meters) for both
     * jumping (+Y upward in air even if knees tuck) and crouching (-Y down to floor without
     * drifting back up when holding a squat).
     */
    public float updateAndComputeGroundedPelvisY(
        Vector3f pelvisWorld,
        Vector3f lowFootWorld,
        float footScreenNormY,
        boolean feetConfident,
        float depthMeters,
        float pelvisScreenY,
        float imgHeight,
        float spineUpY
    ) {
        synchronized (this.lock) {
            float d = Math.max(0.55f, depthMeters);
            float fy = estimateFocalY(imgHeight > 0.0f ? imgHeight : 480.0f);
            float hPx = imgHeight > 0.0f ? imgHeight : 480.0f;

            Vector3f hipCam = new Vector3f(0.0f, ((hPx * 0.5f - pelvisScreenY) / fy) * d, -d);
            this.lastHipCam.set(hipCam);
            this.lastFootCam.set(hipCam).sub(0.0f, 0.90f, 0.0f);
            this.levelRotation.transform(hipCam);
            float hipLeveledY = hipCam.y;

            float footLeveledY = hipLeveledY - 0.90f;
            if (feetConfident && Float.isFinite(footScreenNormY)) {
                Vector3f footCam = new Vector3f(0.0f, ((hPx * 0.5f - footScreenNormY * hPx) / fy) * d, -d);
                this.lastFootCam.set(footCam);
                this.levelRotation.transform(footCam);
                footLeveledY = footCam.y;
            }

            float hipToFoot = -1.0f;
            if (feetConfident && pelvisWorld != null && lowFootWorld != null) {
                float span = pelvisWorld.y - lowFootWorld.y;
                if (span > 0.25f && span < 1.35f) {
                    hipToFoot = span;
                }
            }

            if (hipToFoot > 0.45f) {
                if (!this.hasStandingBaseline) {
                    this.standingLegSpanMeters = hipToFoot;
                    this.hasStandingBaseline = true;
                }
                if (!this.hasHipBaseline) {
                    this.standingHipLeveledY = hipLeveledY;
                    this.standingFootLeveledY = footLeveledY;
                    this.smoothedFootNormY = footScreenNormY;
                    this.hasHipBaseline = true;
                } else {
                    float footLift = footLeveledY - this.standingFootLeveledY;
                    boolean legsStraight = hipToFoot >= this.standingLegSpanMeters * 0.93f;
                    boolean onFloor = Math.abs(footLift) < 0.07f;

                    // Update baseline ONLY while standing upright on the ground (never mid-squat or mid-jump)
                    if (legsStraight && onFloor && spineUpY > 0.88f) {
                        if (hipToFoot > this.standingLegSpanMeters) {
                            this.standingLegSpanMeters = this.standingLegSpanMeters * 0.85f + hipToFoot * 0.15f;
                        }
                        this.standingHipLeveledY = this.standingHipLeveledY * 0.96f + hipLeveledY * 0.04f;
                        this.standingFootLeveledY = this.standingFootLeveledY * 0.94f + footLeveledY * 0.06f;
                        if (footScreenNormY > 0.25f && footScreenNormY < 0.99f) {
                            this.smoothedFootNormY = this.smoothedFootNormY * 0.92f + footScreenNormY * 0.08f;
                        }
                    } else if (legsStraight && footLift < -0.035f && spineUpY > 0.88f) {
                        // Recover seamlessly whenever feet stand lower than stored baseline (closes deadband trap)
                        float alpha = footLift < -0.10f ? 0.14f : 0.09f;
                        this.standingHipLeveledY = this.standingHipLeveledY * (1.0f - alpha) + hipLeveledY * alpha;
                        this.standingFootLeveledY = this.standingFootLeveledY * (1.0f - alpha) + footLeveledY * alpha;
                        if (footScreenNormY > 0.25f && footScreenNormY < 0.99f) {
                            this.smoothedFootNormY = this.smoothedFootNormY * (1.0f - alpha) + footScreenNormY * alpha;
                        }
                    }
                }

                if (!this.depthFloorFound) {
                    this.monocularFloorFound = true;
                    this.floorHorizonNormY = Math.max(0.50f, Math.min(0.97f, this.smoothedFootNormY));
                }
            } else if (!this.hasHipBaseline) {
                if (this.depthFloorFound) {
                    this.standingFootLeveledY = -this.cameraHeightMeters;
                    this.standingHipLeveledY = -this.cameraHeightMeters + 0.90f;
                    this.hasHipBaseline = true;
                } else if (pelvisWorld != null && spineUpY > 0.88f) {
                    this.standingHipLeveledY = hipLeveledY;
                    this.standingFootLeveledY = hipLeveledY - 0.90f;
                    this.hasHipBaseline = true;
                }
            }

            if (!this.hasHipBaseline) {
                return 0.0f;
            }

            float worldDeltaY = hipLeveledY - this.standingHipLeveledY;
            float footLift = (feetConfident && this.hasStandingBaseline) ? (footLeveledY - this.standingFootLeveledY) : 0.0f;
            float legDelta = (hipToFoot > 0.0f && this.hasStandingBaseline) ? (hipToFoot - this.standingLegSpanMeters) : 0.0f;

            // 1. Jumping / airborne: true gravity-leveled pelvis rise (+ small foot-lift blend when knees tuck)
            if (worldDeltaY > 0.050f || footLift > 0.065f) {
                float rawJump = worldDeltaY > 0.04f
                    ? (footLift > 0.04f ? (worldDeltaY * 0.82f + footLift * 0.18f) : worldDeltaY)
                    : footLift * 0.85f;
                return Math.max(0.0f, Math.min(1.05f, applySoftDeadzone(rawJump, 0.032f)));
            }

            // 2. Crouching / squatting: fuse world drop and 3D leg compression while keeping feet above floor
            if (worldDeltaY < -0.045f || legDelta < -0.045f) {
                if (feetConfident && this.hasStandingBaseline && legDelta > -0.030f && footLift <= 0.06f && spineUpY > 0.90f) {
                    // Legs are still straight and planted on the floor: suppress depth jitter fake-crouch
                    return 0.0f;
                }
                float rawCrouch;
                if (hipToFoot > 0.0f && this.hasStandingBaseline && footLift < 0.07f) {
                    if (worldDeltaY < -0.045f && legDelta < -0.045f) {
                        rawCrouch = worldDeltaY * 0.55f + legDelta * 0.45f;
                    } else if (legDelta < -0.045f) {
                        rawCrouch = legDelta;
                    } else {
                        rawCrouch = worldDeltaY;
                    }
                    // Hips cannot physically sink lower than leg compression allows without putting feet below floor
                    float physicalMin = Math.max(-0.78f, legDelta - 0.06f);
                    rawCrouch = Math.max(physicalMin, rawCrouch);
                } else {
                    rawCrouch = worldDeltaY;
                }
                return Math.max(-0.78f, Math.min(0.0f, -applySoftDeadzone(-rawCrouch, 0.032f)));
            }

            return 0.0f;
        }
    }

    private static float applySoftDeadzone(float mag, float deadzone) {
        if (mag <= deadzone) {
            return 0.0f;
        }
        // Smooth transition from 0 at deadzone to full magnitude by 3*deadzone
        float rampEnd = deadzone * 3.0f;
        if (mag >= rampEnd) {
            return mag;
        }
        float t = (mag - deadzone) / (rampEnd - deadzone);
        return mag * t;
    }

    /**
     * Fallback camera tilt estimation from upright standing posture when no depth floor was visible.
     */
    public void observeUprightSpine(Vector3f spineDirRaw) {
        if (this.depthFloorFound || spineDirRaw == null || spineDirRaw.lengthSquared() < 1e-4f) {
            return;
        }
        Vector3f s = new Vector3f(spineDirRaw).normalize();
        // Only adapt slowly when subject is clearly standing near vertical (< 14 deg)
        if (s.y > 0.97f && Math.abs(s.x) < 0.12f) {
            synchronized (this.lock) {
                Vector3f blended = new Vector3f(this.floorNormal).lerp(s, 0.015f).normalize();
                this.floorNormal.set(blended);
                float hipBefore = this.levelRotation.transform(new Vector3f(this.lastHipCam)).y;
                float footBefore = this.levelRotation.transform(new Vector3f(this.lastFootCam)).y;
                this.levelRotation.rotationTo(blended, new Vector3f(0.0f, 1.0f, 0.0f)).normalize();
                // The standing heights are leveled too: without this, refining the tilt looks like a crouch
                this.standingHipLeveledY += this.levelRotation.transform(new Vector3f(this.lastHipCam)).y - hipBefore;
                this.standingFootLeveledY += this.levelRotation.transform(new Vector3f(this.lastFootCam)).y - footBefore;
                this.cameraTiltDeg = (float) Math.toDegrees(Math.atan2(blended.z, blended.y));
            }
        }
    }

    private static Vector3f fitPlaneNormal(List<Vector3f> pts, Vector3f mean, Vector3f init) {
        double xx = 0, xy = 0, xz = 0, yy = 0, yz = 0, zz = 0;
        for (Vector3f p : pts) {
            double dx = p.x - mean.x;
            double dy = p.y - mean.y;
            double dz = p.z - mean.z;
            xx += dx * dx;
            xy += dx * dy;
            xz += dx * dz;
            yy += dy * dy;
            yz += dy * dz;
            zz += dz * dz;
        }
        // Power iteration on smallest eigenvector via inverse covariance or Solve normal z/x given y dominant
        // Since y-axis is dominant floor normal (~1.0), solve nx*dx + ny*dy + nz*dz = 0 -> dy ~ a*dx + b*dz
        double det = xx * zz - xz * xz;
        if (Math.abs(det) > 1e-8) {
            double a = (xy * zz - yz * xz) / det;
            double b = (xx * yz - xz * xy) / det;
            Vector3f n = new Vector3f((float) -a, 1.0f, (float) -b);
            if (n.lengthSquared() > 1e-6f) {
                return n.normalize();
            }
        }
        return new Vector3f(init).normalize();
    }
}
