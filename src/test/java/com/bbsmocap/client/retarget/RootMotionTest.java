package com.bbsmocap.client.retarget;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RootMotionTest {

    /** Même repère que FilmEntityRenderer de BBS : translate(position).rotateY(-bodyYaw). */
    @Test
    void worldRootFollowsTheDirectionTheActorFaces() {
        Vector3f offset = new Vector3f(0.3f, 0.1f, 0.8f);
        for (float yaw : new float[] {0, 45, 90, 180, -90, 200}) {
            Vector3f expected = new Matrix4f().rotateY((float) Math.toRadians(-yaw)).transformPosition(new Vector3f(offset));
            Vector3f actual = SkeletonRetargeter.rootOffsetToWorld(new Vector3f(offset), yaw);
            assertEquals(0, expected.distance(actual), 1e-5f, "yaw " + yaw);
        }
    }

    @Test
    void forwardIsSouthAtYawZero() {
        assertEquals(1.0f, SkeletonRetargeter.rootOffsetToWorld(new Vector3f(0, 0, 1), 0).z, 1e-6f);
    }
}
