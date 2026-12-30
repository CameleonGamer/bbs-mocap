package com.bbsmocap.client.vision;

/**
 * Generates the exact 2254 SSD anchor centers used by OpenCV Zoo's
 * person_detection_mediapipe_2023mar.onnx (224x224 input):
 *   - 28x28 grid x 2 anchors/cell = 1568
 *   - 14x14 grid x 2 anchors/cell = 392
 *   -  7x7  grid x 6 anchors/cell = 294
 * Total = 2254 normalized (cx, cy) anchors.
 */
public final class BlazePoseAnchors {

    public static final int NUM_ANCHORS = 2254;
    private static final float[] ANCHORS = buildAnchors();

    private BlazePoseAnchors() {}

    public static float getCenterX(int index) {
        return ANCHORS[index * 2];
    }

    public static float getCenterY(int index) {
        return ANCHORS[index * 2 + 1];
    }

    private static float[] buildAnchors() {
        float[] anchors = new float[NUM_ANCHORS * 2];
        int ptr = 0;

        ptr = fillGrid(anchors, ptr, 28, 2);
        ptr = fillGrid(anchors, ptr, 14, 2);
        fillGrid(anchors, ptr, 7, 6);

        return anchors;
    }

    private static int fillGrid(float[] anchors, int ptr, int gridSize, int perCell) {
        for (int y = 0; y < gridSize; y++) {
            float cy = (y + 0.5f) / gridSize;
            for (int x = 0; x < gridSize; x++) {
                float cx = (x + 0.5f) / gridSize;
                for (int k = 0; k < perCell; k++) {
                    anchors[ptr++] = cx;
                    anchors[ptr++] = cy;
                }
            }
        }
        return ptr;
    }
}
