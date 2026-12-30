package com.bbsmocap.client.vision;

/**
 * Smoothed camera-to-subject distance. It starts from the first measurement: starting from an
 * arbitrary distance would drift towards the real one and shift the whole pelvis track.
 */
final class SubjectDepth {

    private static final float DEFAULT_METERS = 1.8f;

    private float meters;
    private boolean known;

    void reset() {
        this.known = false;
    }

    boolean isKnown() {
        return this.known;
    }

    float get() {
        return this.known ? this.meters : DEFAULT_METERS;
    }

    /** Previous distance, or 0 when there is none to compare with. */
    float previousOrZero() {
        return this.known ? this.meters : 0.0f;
    }

    float update(float measured, float weight) {
        this.meters = this.known ? this.meters * (1.0f - weight) + measured * weight : measured;
        this.known = true;
        return this.meters;
    }

    /** Depth sensor measurement: large jumps are usually an arm or an object passing in front. */
    float updateFromSensor(float measured) {
        return this.update(measured, Math.abs(measured - this.previousOrZero()) < 0.55f ? 0.35f : 0.10f);
    }
}
