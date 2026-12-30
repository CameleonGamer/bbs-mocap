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

    @Test
    void worldPositionsFollowTheJointRotations() throws Exception {
        VirtualMocapDevice device = new VirtualMocapDevice();
        device.getConfig().set("walk_speed", 4.0f);
        device.connect();
        float minZ = 1, maxZ = -1;
        for (int i = 0; i < 25; i++) {
            Thread.sleep(40);
            MocapPose pose = device.pollData();
            if (pose == null) continue;
            var foot = pose.getBone(MocapJointId.LEFT_FOOT);
            minZ = Math.min(minZ, foot.getWorldPosition3D().z);
            maxZ = Math.max(maxZ, foot.getWorldPosition3D().z);
            assertEquals(0.90f - foot.getWorldPosition3D().y * 0.44f, foot.getPreviewNormalizedPos().y, 1e-5f);

            // La direction de la cuisse au genou doit correspondre à la rotation de la cuisse
            var thigh = pose.getBone(MocapJointId.LEFT_THIGH);
            var expected = thigh.getRotation().transform(new org.joml.Vector3f(0, -1, 0));
            var actual = new org.joml.Vector3f(pose.getBone(MocapJointId.LEFT_LEG).getWorldPosition3D())
                .sub(thigh.getWorldPosition3D()).normalize();
            assertEquals(0, expected.distance(actual), 1e-4f);
        }
        assertTrue(maxZ - minZ > 0.3f, "foot swing " + (maxZ - minZ) + " m");
    }
}
