package com.bbsmocap.common.data;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MocapPoseDataTest {

    private static MocapPose roundTrip(MocapPose pose) {
        MocapPose out = new MocapPose();
        out.fromData(pose.toData());
        return out;
    }

    private static MocapPose onePose() {
        MocapPose pose = new MocapPose();
        pose.addBone(MocapJointId.PELVIS, new Vector3f(0.1f, 0.2f, 0.3f), new Quaternionf());
        return pose;
    }

    @Test
    void absentOptionalFieldsStayAbsent() {
        MocapPose out = roundTrip(onePose());
        assertFalse(out.hasSubjectBounds(), "bounds");
        assertFalse(out.getBone(MocapJointId.PELVIS).hasPreviewPos(), "preview position");
    }

    @Test
    void optionalFieldsSurvive() {
        MocapPose pose = onePose();
        pose.setSubjectBounds(0.1f, 0.2f, 0.8f, 0.9f);
        pose.getBone(MocapJointId.PELVIS).setPreviewNormalizedPos(0.3f, 0.4f);
        MocapPose out = roundTrip(pose);
        assertTrue(out.hasSubjectBounds());
        assertEquals(0.8f, out.getBoundMaxX(), 1e-5f);
        assertEquals(0.4f, out.getBone(MocapJointId.PELVIS).getPreviewNormalizedPos().y, 1e-5f);
    }

    @Test
    void floorSurvives() {
        MocapPose pose = onePose();
        pose.setFloorInfo(true, 0.83f, 7.5f);
        MocapPose out = roundTrip(pose);
        assertTrue(out.hasFloor());
        assertEquals(0.83f, out.getFloorNormY(), 1e-5f);
        assertEquals(7.5f, out.getCameraTiltDeg(), 1e-5f);
    }
}
