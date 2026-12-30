package com.bbsmocap.common.recording;

import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TakeOriginTest {

    /** Prise commencée loin de la référence du suivi, avec un pas de 0,5 m vers la gauche. */
    private static MocapClip clip() {
        MocapClip clip = new MocapClip();
        clip.setTargetFps(10);
        for (int i = 0; i <= 10; i++) {
            MocapPose pose = MocapPose.createCanonicalSkeleton();
            pose.getBone(MocapJointId.PELVIS).setPosition(0.3f + i * 0.05f, -0.1f, -1.12f);
            pose.setTimeMs(i * 100L);
            clip.addFrame(pose);
        }
        return clip;
    }

    @Test
    void bvhStartsAtTheOriginAndKeepsTheHeight() {
        String[] lines = BvhExporter.serialize(clip()).split("Frame Time: .*\n")[1].split("\n");
        assertTrue(lines[0].startsWith("0.0000 0.8200 0.0000 "), lines[0]);
        assertTrue(lines[10].startsWith("0.5000 0.8200 0.0000 "), lines[10]);
    }

    @Test
    void sampleFromStartLeavesTheClipUntouched() {
        MocapClip clip = clip();
        var p = clip.sampleFromStart(500).getBone(MocapJointId.PELVIS).getPosition();
        assertEquals(0.25f, p.x, 1e-5f);
        assertEquals(-0.1f, p.y, 1e-5f);
        assertEquals(0.0f, p.z, 1e-5f);
        assertEquals(0.3f, clip.getFrames().get(0).getBone(MocapJointId.PELVIS).getPosition().x, 1e-6f);
        assertNull(new MocapClip().sampleFromStart(0));
    }
}
