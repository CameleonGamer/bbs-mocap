package com.bbsmocap.common.devices;

import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VirtualMocapDeviceTest {

    private static MocapPose firstPose(VirtualMocapDevice device) throws Exception {
        device.connect();
        Thread.sleep(60);
        MocapPose pose = device.pollData();
        assertNotNull(pose);
        return pose;
    }

    @Test
    void aPoseIsDeliveredOnlyOnce() throws Exception {
        VirtualMocapDevice device = new VirtualMocapDevice();
        device.getConfig().set("capture_fps", 5);
        device.connect();
        Thread.sleep(220);
        assertNotNull(device.pollData());
        assertNull(device.pollData(), "same pose returned twice");
    }

    @Test
    void idlePelvisHasNoOffsetFromTheGround() throws Exception {
        VirtualMocapDevice device = new VirtualMocapDevice();
        device.getConfig().set("motion_type", "idle");
        // La position du bassin est un décalage par rapport au repos (cf. CanonicalPoseSolver), pas une hauteur.
        assertEquals(0.0f, firstPose(device).getBone(MocapJointId.PELVIS).getPosition().y, 0.05f);
    }

    @Test
    void canonicalSkeletonHasLeftOnPositiveX() {
        MocapPose pose = MocapPose.createCanonicalSkeleton();
        assertTrue(pose.getBone(MocapJointId.LEFT_ARM).getWorldPosition3D().x > 0);
        assertTrue(pose.getBone(MocapJointId.RIGHT_FOOT).getWorldPosition3D().x < 0);
    }
}
