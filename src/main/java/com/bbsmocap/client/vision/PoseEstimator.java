package com.bbsmocap.client.vision;

import com.bbsmocap.common.data.MocapPose;
import org.opencv.core.Mat;

/**
 * Common interface for 3D human pose inference engines (BlazePose ONNX tiers
 * and NVIDIA Maxine AR SDK TensorRT GPU engine).
 */
public interface PoseEstimator extends AutoCloseable {

    /**
     * Estimates a 3D skeletal pose from a single BGR camera frame.
     *
     * @param bgrFrame      raw camera BGR image
     * @param fgMask        optional calibrated foreground silhouette (255 = foreground)
     * @param depthMm       optional aligned depth buffer in millimetres (uint16 stored in short[])
     * @param depthWidth    depth image width
     * @param depthHeight   depth image height
     * @param floorDetector optional floor & tilt estimator from EnvironmentCalibration (may be null)
     * @param outPose       output populated pose
     * @param outStats      [0] = tracking quality (0..100), [1] = inference time (ms)
     * @return true if a person was detected
     */
    boolean estimate(
        Mat bgrFrame,
        Mat fgMask,
        short[] depthMm,
        int depthWidth,
        int depthHeight,
        FloorDetector floorDetector,
        MocapPose outPose,
        float[] outStats
    );

    default boolean estimate(
        Mat bgrFrame,
        Mat fgMask,
        short[] depthMm,
        int depthWidth,
        int depthHeight,
        MocapPose outPose,
        float[] outStats
    ) {
        return this.estimate(bgrFrame, fgMask, depthMm, depthWidth, depthHeight, null, outPose, outStats);
    }

    String getEngineDisplayName();

    default void requestNeutralCalibration() {}

    default void resetNeutralCalibration() {}

    /** Forgets the subject and every reference: the next frame comes from another scene. */
    default void resetTracking() {}

    default boolean isNeutralCalibrated() {
        return false;
    }

    @Override
    void close();
}
