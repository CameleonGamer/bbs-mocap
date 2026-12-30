package com.bbsmocap.client.vision;

import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RootDepthTest {

    private static CanonicalPoseSolver.JointSample sample(float x, float y, float z) {
        CanonicalPoseSolver.JointSample js = new CanonicalPoseSolver.JointSample();
        js.worldPos.set(x, y, z);
        js.confidence = 1;
        js.nx = 0.5f;
        js.ny = 0.5f;
        return js;
    }

    /** Sujet immobile debout, vu à la distance donnée. */
    private static float pelvisZ(CanonicalPoseSolver solver, SubjectDepth depth) {
        CanonicalPoseSolver.CanonicalInput in = new CanonicalPoseSolver.CanonicalInput();
        MocapPose rest = MocapPose.createCanonicalSkeleton();
        for (String joint : MocapJointId.ALL) {
            MocapBone bone = rest.getBone(joint);
            var p = bone.getWorldPosition3D();
            in.joints.put(joint, sample(p.x, p.y, p.z));
        }
        in.leftHip = sample(0.11f, 0.92f, 0);
        in.rightHip = sample(-0.11f, 0.92f, 0);
        in.leftEar = sample(0.08f, 1.66f, 0);
        in.rightEar = sample(-0.08f, 1.66f, 0);
        in.eyesMid = sample(0, 1.68f, 0.09f);
        in.nose = sample(0, 1.64f, 0.11f);
        in.earsMid = sample(0, 1.66f, 0);
        in.imgWidth = 640;
        in.imgHeight = 480;
        in.pelvisPxX = 320;
        in.pelvisPxY = 240;
        in.depthMeters = depth.get();
        in.depthKnown = depth.isKnown();
        MocapPose out = new MocapPose();
        solver.solve(in, null, out);
        return out.getBone(MocapJointId.PELVIS).getPosition().z;
    }

    @Test
    void motionlessSubjectStaysAtTheOrigin() throws Exception {
        CanonicalPoseSolver solver = new CanonicalPoseSolver();
        SubjectDepth depth = new SubjectDepth();
        for (int i = 0; i < 30; i++) {
            depth.update(2.65f, 0.2f);
            assertEquals(0.0f, pelvisZ(solver, depth), 0.01f, "frame " + i);
            Thread.sleep(5);
        }
    }

    @Test
    void framesWithoutMeasurementDoNotSetTheReference() throws Exception {
        CanonicalPoseSolver solver = new CanonicalPoseSolver();
        SubjectDepth depth = new SubjectDepth();
        for (int i = 0; i < 20; i++) {
            if (i >= 3) depth.updateFromSensor(3.0f);
            assertEquals(0.0f, pelvisZ(solver, depth), 0.01f, "frame " + i);
            Thread.sleep(5);
        }
    }

    @Test
    void walkingForwardStillMovesThePelvis() throws Exception {
        CanonicalPoseSolver solver = new CanonicalPoseSolver();
        SubjectDepth depth = new SubjectDepth();
        float z = 0;
        for (int i = 0; i < 60; i++) {
            depth.update(i < 5 ? 2.6f : 2.0f, 0.2f);
            z = pelvisZ(solver, depth);
            Thread.sleep(10);
        }
        assertEquals(0.6f, z, 0.08f);
    }
}
