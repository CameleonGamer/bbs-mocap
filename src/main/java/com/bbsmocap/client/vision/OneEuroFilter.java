package com.bbsmocap.client.vision;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Velocity-adaptive One-Euro filters (scalar, Vec3, and Quaternion) with
 * optional micro-jitter deadzone suppression for ultra-steady stillness and
 * low-latency fast motion.
 */
public class OneEuroFilter {

    private float minCutoff;
    private float beta;
    private float dCutoff;
    private final float deadzone;

    private boolean initialized;
    private float prevX;
    private float prevDx;
    private double prevTimeSec;

    public OneEuroFilter(float minCutoff, float beta, float dCutoff) {
        this(minCutoff, beta, dCutoff, 0.0f);
    }

    public OneEuroFilter(float minCutoff, float beta, float dCutoff, float deadzone) {
        this.minCutoff = minCutoff;
        this.beta = beta;
        this.dCutoff = dCutoff;
        this.deadzone = Math.max(0.0f, deadzone);
    }

    public void setParameters(float minCutoff, float beta) {
        this.minCutoff = minCutoff;
        this.beta = beta;
    }

    public void setParameters(float minCutoff, float beta, float dCutoff) {
        this.minCutoff = minCutoff;
        this.beta = beta;
        this.dCutoff = Math.max(0.2f, dCutoff);
    }

    public boolean isInitialized() {
        return this.initialized;
    }

    public float peek() {
        return this.prevX;
    }

    public void reset() {
        this.initialized = false;
        this.prevDx = 0.0f;
    }

    public float filter(float x, double timeSec) {
        if (!this.initialized) {
            this.initialized = true;
            this.prevX = x;
            this.prevDx = 0.0f;
            this.prevTimeSec = timeSec;
            return x;
        }

        double dt = Math.max(1e-4, Math.min(0.25, timeSec - this.prevTimeSec));
        this.prevTimeSec = timeSec;

        float dx = (float) ((x - this.prevX) / dt);
        float alphaD = alpha(dt, this.dCutoff);
        float edx = this.prevDx + alphaD * (dx - this.prevDx);
        this.prevDx = edx;

        // Soft deadzone: suppress sub-threshold static sensor micro-jitter
        float cutoff = this.minCutoff + this.beta * Math.abs(edx);
        if (this.deadzone > 0.0f && Math.abs(x - this.prevX) < this.deadzone) {
            cutoff *= 0.35f;
        }

        float alpha = alpha(dt, cutoff);
        float filtered = this.prevX + alpha * (x - this.prevX);
        this.prevX = filtered;
        return filtered;
    }

    private static float alpha(double dt, float cutoff) {
        double tau = 1.0 / (2.0 * Math.PI * Math.max(0.01f, cutoff));
        return (float) (1.0 / (1.0 + tau / dt));
    }

    public static class Vec3Filter {
        private final OneEuroFilter x;
        private final OneEuroFilter y;
        private final OneEuroFilter z;

        public Vec3Filter(float minCutoff, float beta) {
            this(minCutoff, beta, 0.0f);
        }

        public Vec3Filter(float minCutoff, float beta, float deadzone) {
            this.x = new OneEuroFilter(minCutoff, beta, 2.4f, deadzone);
            this.y = new OneEuroFilter(minCutoff, beta, 2.4f, deadzone);
            this.z = new OneEuroFilter(minCutoff, beta, 2.4f, deadzone);
        }

        public boolean isInitialized() {
            return this.x.isInitialized() && this.y.isInitialized() && this.z.isInitialized();
        }

        public Vector3f peek(Vector3f out) {
            if (this.isInitialized()) {
                out.set(this.x.peek(), this.y.peek(), this.z.peek());
            }
            return out;
        }

        public void setParameters(float minCutoff, float beta) {
            this.x.setParameters(minCutoff, beta);
            this.y.setParameters(minCutoff, beta);
            this.z.setParameters(minCutoff, beta);
        }

        public Vector3f filter(Vector3f in, double timeSec, Vector3f out) {
            out.set(
                this.x.filter(in.x, timeSec),
                this.y.filter(in.y, timeSec),
                this.z.filter(in.z, timeSec)
            );
            return out;
        }

        public void reset() {
            this.x.reset();
            this.y.reset();
            this.z.reset();
        }
    }

    /**
     * Geodesic One-Euro SLERP filter for SO(3) orientations.
     */
    public static class QuatFilter {
        private float minCutoff;
        private float beta;
        private final float dCutoff;
        private final float angularDeadzoneRad;

        private boolean initialized;
        private final Quaternionf prev = new Quaternionf();
        private float prevOmega;
        private double prevTimeSec;

        public QuatFilter(float minCutoff, float beta, float angularDeadzoneRad) {
            this.minCutoff = minCutoff;
            this.beta = beta;
            this.dCutoff = 2.6f;
            this.angularDeadzoneRad = Math.max(0.0f, angularDeadzoneRad);
        }

        public boolean isInitialized() {
            return this.initialized;
        }

        public void setParameters(float minCutoff, float beta) {
            this.minCutoff = minCutoff;
            this.beta = beta;
        }

        public void reset() {
            this.initialized = false;
            this.prevOmega = 0.0f;
        }

        public Quaternionf peek(Quaternionf out) {
            return out.set(this.initialized ? this.prev : new Quaternionf());
        }

        public Quaternionf filter(Quaternionf targetIn, double timeSec, Quaternionf out) {
            Quaternionf target = new Quaternionf(targetIn).normalize();
            if (!this.initialized) {
                this.initialized = true;
                this.prev.set(target);
                this.prevOmega = 0.0f;
                this.prevTimeSec = timeSec;
                return out.set(target);
            }

            if (this.prev.dot(target) < 0.0f) {
                target.set(-target.x, -target.y, -target.z, -target.w);
            }

            double dt = Math.max(1e-4, Math.min(0.25, timeSec - this.prevTimeSec));
            this.prevTimeSec = timeSec;

            float dot = Math.max(-1.0f, Math.min(1.0f, Math.abs(this.prev.dot(target))));
            float angle = (float) (2.0 * Math.acos(dot));
            float omega = (float) (angle / dt);

            float alphaD = alpha(dt, this.dCutoff);
            float eOmega = this.prevOmega + alphaD * (omega - this.prevOmega);
            this.prevOmega = eOmega;

            float cutoff = this.minCutoff + this.beta * eOmega;
            if (this.angularDeadzoneRad > 0.0f && angle < this.angularDeadzoneRad) {
                cutoff *= 0.30f;
            }

            float t = alpha(dt, cutoff);
            this.prev.slerp(target, t).normalize();
            return out.set(this.prev);
        }
    }
}
