package com.bbsmocap.client.vision;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** L'inclinaison de la caméra est affinée pendant des secondes : la hauteur du bassin ne doit pas la suivre. */
class FloorTiltTest {

    private static float step(FloorDetector floor, boolean feet, float hipPx) {
        floor.observeUprightSpine(new Vector3f(0, 0.99f, 0.14f)); // caméra inclinée d'environ 8°
        return floor.updateAndComputeGroundedPelvisY(
            new Vector3f(0, 0.8f, 0), new Vector3f(), 0.95f, feet, 2.6f, hipPx, 720, 0.99f);
    }

    private static void motionless(boolean feet) {
        FloorDetector floor = new FloorDetector();
        for (int i = 0; i < 300; i++) {
            assertEquals(0.0f, step(floor, feet, 400), 0.02f, "frame " + i);
        }
        assertEquals(8.0f, floor.getCameraTiltDeg(), 0.5f);
    }

    @Test
    void motionlessWithFeetOutOfFrame() {
        motionless(false);
    }

    @Test
    void motionlessWithFeetVisible() {
        motionless(true);
    }

    @Test
    void crouchingIsStillMeasured() {
        FloorDetector floor = new FloorDetector();
        for (int i = 0; i < 300; i++) step(floor, false, 400);
        // 100 px plus bas à 2,6 m : environ 0,30 m
        assertEquals(-0.30f, step(floor, false, 500), 0.03f);
    }
}
