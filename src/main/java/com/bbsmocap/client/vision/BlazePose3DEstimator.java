package com.bbsmocap.client.vision;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import com.bbsmocap.common.BBSMocapAddon;
import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Real-time two-stage 3D human pose estimator using MediaPipe BlazePose ONNX models
 * (OpenCV Zoo person_detection_mediapipe + pose_estimation_mediapipe) via ONNX Runtime.
 *
 * Outputs 33 3D metric world landmarks, maps them to the 19 canonical mocap joints
 * (head, neck, torso, abdomen, pelvis, shoulders, arms, forearms, hands, thighs,
 * legs, feet), computes 3D parent-local bone rotations and pelvis translation,
 * and fuses optional Kinect depth measurements.
 */
public class BlazePose3DEstimator implements PoseEstimator {

    private static final int DET_SIZE = 224;
    private static final int POSE_SIZE = 256;
    private static final float DET_SCORE_THRESHOLD = 0.28f;
    private static final float POSE_CONF_ACQUIRE = 0.32f;
    private static final float POSE_CONF_TRACK = 0.22f;
    private static final float VISIBILITY_THRESHOLD = 0.25f;
    private static final float FOREGROUND_MIN_RATIO = 0.022f;
    private static final float ROI_ENLARGE_FACTOR = 1.34f;

    // MediaPipe 33 Pose Landmark indices
    private static final int MP_NOSE = 0;
    private static final int MP_LEFT_EYE = 2;
    private static final int MP_RIGHT_EYE = 5;
    private static final int MP_LEFT_EAR = 7;
    private static final int MP_RIGHT_EAR = 8;
    private static final int MP_LEFT_SHOULDER = 11;
    private static final int MP_RIGHT_SHOULDER = 12;
    private static final int MP_LEFT_ELBOW = 13;
    private static final int MP_RIGHT_ELBOW = 14;
    private static final int MP_LEFT_WRIST = 15;
    private static final int MP_RIGHT_WRIST = 16;
    private static final int MP_LEFT_PINKY = 17;
    private static final int MP_RIGHT_PINKY = 18;
    private static final int MP_LEFT_INDEX = 19;
    private static final int MP_RIGHT_INDEX = 20;
    private static final int MP_LEFT_HIP = 23;
    private static final int MP_RIGHT_HIP = 24;
    private static final int MP_LEFT_KNEE = 25;
    private static final int MP_RIGHT_KNEE = 26;
    private static final int MP_LEFT_ANKLE = 27;
    private static final int MP_RIGHT_ANKLE = 28;
    private static final int MP_LEFT_HEEL = 29;
    private static final int MP_RIGHT_HEEL = 30;
    private static final int MP_LEFT_FOOT_INDEX = 31;
    private static final int MP_RIGHT_FOOT_INDEX = 32;

    private final OrtEnvironment env;
    private final OrtSession detSession;
    private final OrtSession poseSession;
    private final String detInputName;
    private final boolean detInputNchw;
    private final String poseInputName;
    private final boolean poseInputNchw;

    private final FloatBuffer detBuffer;
    private final FloatBuffer poseBuffer;

    private final String engineLabel;
    private final CanonicalPoseSolver solver = new CanonicalPoseSolver();

    // Cached ROI from previous pose frame to keep tracking fast & locked on single subject
    private boolean hasPrevRoi;
    private float prevHipX, prevHipY;
    private float prevFullX, prevFullY;
    private float roiVelX, roiVelY;
    private final SubjectDepth subjectDepth = new SubjectDepth();

    public BlazePose3DEstimator(Path detModelPath, Path poseModelPath) throws OrtException {
        this(detModelPath, poseModelPath, "BlazePose 3D");
    }

    public BlazePose3DEstimator(Path detModelPath, Path poseModelPath, String engineLabel) throws OrtException {
        this.engineLabel = engineLabel != null ? engineLabel : "BlazePose 3D";
        this.env = OrtEnvironment.getEnvironment();

        try (OrtSession.SessionOptions opts = new OrtSession.SessionOptions()) {
            opts.setIntraOpNumThreads(Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() / 2)));

            this.detSession = this.env.createSession(detModelPath.toString(), opts);
            try {
                this.poseSession = this.env.createSession(poseModelPath.toString(), opts);
            } catch (OrtException e) {
                this.detSession.close();
                throw e;
            }
        }

        InputSpec detSpec = inspectInput(this.detSession, "input", true);
        this.detInputName = detSpec.name;
        this.detInputNchw = detSpec.nchw;

        InputSpec poseSpec = inspectInput(this.poseSession, "input_1", false);
        this.poseInputName = poseSpec.name;
        this.poseInputNchw = poseSpec.nchw;

        this.detBuffer = ByteBuffer.allocateDirect(DET_SIZE * DET_SIZE * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
        this.poseBuffer = ByteBuffer.allocateDirect(POSE_SIZE * POSE_SIZE * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    private static InputSpec inspectInput(OrtSession session, String fallbackName, boolean defaultNchw) throws OrtException {
        for (Map.Entry<String, NodeInfo> entry : session.getInputInfo().entrySet()) {
            String name = entry.getKey();
            TensorInfo info = (TensorInfo) entry.getValue().getInfo();
            long[] shape = info.getShape();
            boolean nchw = defaultNchw;
            if (shape.length == 4) {
                if (shape[1] == 3) {
                    nchw = true;
                } else if (shape[3] == 3) {
                    nchw = false;
                }
            }
            return new InputSpec(name, nchw);
        }
        return new InputSpec(fallbackName, defaultNchw);
    }

    @Override
    public String getEngineDisplayName() {
        return this.engineLabel;
    }

    /**
     * Runs 3D pose detection & estimation on a single BGR frame.
     *
     * @param bgrFrame          raw camera BGR frame
     * @param fgMask            optional foreground mask from EnvironmentCalibration (255 = subject)
     * @param depthMm           optional Kinect depth buffer (640x480 uint16 in mm)
     * @param depthWidth        depth width (typically 640)
     * @param depthHeight       depth height (typically 480)
     * @param outPose           populated MocapPose if a person is detected
     * @param outStats          [0] = trackingQuality (0..100), [1] = processingTimeMs
     * @return true if a person was detected
     */
    @Override
    public boolean estimate(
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

    @Override
    public boolean estimate(
        Mat bgrFrame,
        Mat fgMask,
        short[] depthMm,
        int depthWidth,
        int depthHeight,
        FloorDetector floorDetector,
        MocapPose outPose,
        float[] outStats
    ) {
        long startNs = System.nanoTime();
        int width = bgrFrame.cols();
        int height = bgrFrame.rows();
        Mat inferFrame = prepareInferenceFrame(bgrFrame);

        try {
            PoseResult result = null;
            if (this.hasPrevRoi) {
                // Velocity-predictive ROI keeps fast jumps/sidesteps inside crop window
                float predHipX = Math.max(0.0f, Math.min(width, this.prevHipX + this.roiVelX * 0.65f));
                float predHipY = Math.max(0.0f, Math.min(height, this.prevHipY + this.roiVelY * 0.65f));
                float predFullX = this.prevFullX + (predHipX - this.prevHipX);
                float predFullY = this.prevFullY + (predHipY - this.prevHipY);
                PersonRoi prevRoi = new PersonRoi(predHipX, predHipY, predFullX, predFullY);
                result = this.runPoseLandmark(inferFrame, prevRoi, POSE_CONF_TRACK);
                if (result != null && !passesForegroundCheck(result, fgMask, width, height)) {
                    result = null;
                }
            }

            if (result == null) {
                // Immediately drop stale ROI on miss so detector/foreground re-acquire on next attempt
                this.hasPrevRoi = false;
                this.roiVelX = 0.0f;
                this.roiVelY = 0.0f;
                java.util.List<PersonRoi> candidates = this.detectPersonCandidates(inferFrame, 3);
                for (PersonRoi cand : candidates) {
                    PoseResult candRes = this.runPoseLandmark(inferFrame, cand, POSE_CONF_ACQUIRE);
                    if (candRes != null && passesForegroundCheck(candRes, fgMask, width, height)) {
                        result = candRes;
                        break;
                    }
                }
            }

            if (result == null && fgMask != null && !fgMask.empty()) {
                // Fallback for close-up / seated / fast-blur body using foreground silhouette ROI
                PersonRoi fgRoi = detectRoiFromForegroundMask(fgMask, width, height);
                if (fgRoi != null) {
                    PoseResult fgRes = this.runPoseLandmark(inferFrame, fgRoi, POSE_CONF_ACQUIRE);
                    if (fgRes != null && passesForegroundCheck(fgRes, fgMask, width, height)) {
                        result = fgRes;
                    }
                }
            }

            if (result == null) {
                outStats[0] = 0.0f;
                outStats[1] = (System.nanoTime() - startNs) / 1_000_000.0f;
                return false;
            }

            // Update next-frame ROI from auxiliary circle (33,34) expanded to enclose fast limb swings
            float auxHipX = result.screen[33 * 5];
            float auxHipY = result.screen[33 * 5 + 1];
            float auxFullX = result.screen[34 * 5];
            float auxFullY = result.screen[34 * 5 + 1];
            float auxDist = (float) Math.hypot(auxFullX - auxHipX, auxFullY - auxHipY);

            // Guarantee ROI circle encloses entire 2D skeleton bounding box even on sudden jumps/arm throws
            float bboxRadius = Math.max(
                Math.max(Math.abs(result.maxX - auxHipX), Math.abs(result.minX - auxHipX)),
                Math.max(Math.abs(result.maxY - auxHipY), Math.abs(result.minY - auxHipY))
            ) * 1.10f;
            float speedPx = this.hasPrevRoi ? (float) Math.hypot(auxHipX - this.prevHipX, auxHipY - this.prevHipY) : 0.0f;
            float speedMargin = 1.0f + Math.min(0.16f, speedPx * 0.0045f);
            float targetRadius = Math.max(auxDist, bboxRadius) * speedMargin;
            if (auxDist > 16.0f && targetRadius > auxDist && Float.isFinite(auxDist)) {
                float scaleR = targetRadius / auxDist;
                auxFullX = auxHipX + (auxFullX - auxHipX) * scaleR;
                auxFullY = auxHipY + (auxFullY - auxHipY) * scaleR;
                auxDist = targetRadius;
            }

            if (auxDist > 16.0f && Float.isFinite(auxHipX) && Float.isFinite(auxFullX)) {
                if (this.hasPrevRoi) {
                    this.roiVelX = Math.max(-45.0f, Math.min(45.0f, auxHipX - this.prevHipX));
                    this.roiVelY = Math.max(-45.0f, Math.min(45.0f, auxHipY - this.prevHipY));
                    // Calm blend when nearly still, instant snap when subject moves fast (>14 px/frame)
                    float blend = Math.max(0.55f, Math.min(1.0f, 0.55f + (speedPx / 18.0f) * 0.45f));
                    this.prevHipX = this.prevHipX + (auxHipX - this.prevHipX) * blend;
                    this.prevHipY = this.prevHipY + (auxHipY - this.prevHipY) * blend;
                    this.prevFullX = this.prevFullX + (auxFullX - this.prevFullX) * blend;
                    this.prevFullY = this.prevFullY + (auxFullY - this.prevFullY) * blend;
                } else {
                    this.hasPrevRoi = true;
                    this.roiVelX = 0.0f;
                    this.roiVelY = 0.0f;
                    this.prevHipX = auxHipX;
                    this.prevHipY = auxHipY;
                    this.prevFullX = auxFullX;
                    this.prevFullY = auxFullY;
                }
            } else {
                this.hasPrevRoi = false;
                this.roiVelX = 0.0f;
                this.roiVelY = 0.0f;
            }

            float quality = this.buildCanonical3DPose(
                result, width, height, depthMm, depthWidth, depthHeight, floorDetector, outPose
            );
            outStats[0] = quality;
            outStats[1] = (System.nanoTime() - startNs) / 1_000_000.0f;
            return true;
        } catch (Exception e) {
            this.hasPrevRoi = false;
            outStats[0] = 0.0f;
            outStats[1] = (System.nanoTime() - startNs) / 1_000_000.0f;
            return false;
        } finally {
            if (inferFrame != bgrFrame) {
                inferFrame.release();
            }
        }
    }

    private static Mat prepareInferenceFrame(Mat bgrFrame) {
        Scalar meanScalar = Core.mean(bgrFrame);
        double avgLuma = (meanScalar.val[0] + meanScalar.val[1] + meanScalar.val[2]) / 3.0;
        if (avgLuma >= 82.0 || avgLuma < 4.0) {
            return bgrFrame;
        }
        // Gently brighten low-light indoor feeds (such as Xbox 360 Kinect at ~45 luma)
        double gain = Math.min(2.3, 102.0 / avgLuma);
        Mat boosted = new Mat();
        bgrFrame.convertTo(boosted, -1, gain, 8.0);
        return boosted;
    }

    private static boolean passesForegroundCheck(PoseResult result, Mat fgMask, int width, int height) {
        if (fgMask == null || fgMask.empty()) {
            return true;
        }
        float minNx = clamp01(result.minX / width);
        float minNy = clamp01(result.minY / height);
        float maxNx = clamp01(result.maxX / width);
        float maxNy = clamp01(result.maxY / height);
        if (maxNx <= minNx || maxNy <= minNy) {
            return true;
        }
        int x1 = Math.max(0, Math.round(minNx * fgMask.cols()));
        int y1 = Math.max(0, Math.round(minNy * fgMask.rows()));
        int x2 = Math.min(fgMask.cols(), Math.max(x1 + 1, Math.round(maxNx * fgMask.cols())));
        int y2 = Math.min(fgMask.rows(), Math.max(y1 + 1, Math.round(maxNy * fgMask.rows())));
        Mat sub = fgMask.submat(y1, y2, x1, x2);
        float ratio = (float) Core.countNonZero(sub) / (float) ((x2 - x1) * (y2 - y1));
        sub.release();
        return ratio >= FOREGROUND_MIN_RATIO;
    }

    private static PersonRoi detectRoiFromForegroundMask(Mat fgMask, int imgW, int imgH) {
        java.util.List<org.opencv.core.MatOfPoint> contours = new java.util.ArrayList<>();
        Mat hierarchy = new Mat();
        Mat maskCopy = fgMask.clone();
        Imgproc.findContours(maskCopy, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);
        maskCopy.release();
        hierarchy.release();

        double bestArea = (imgW * imgH) * 0.025; // Must cover >= 2.5% of frame
        Rect bestRect = null;
        for (org.opencv.core.MatOfPoint c : contours) {
            double area = Imgproc.contourArea(c);
            if (area > bestArea) {
                bestArea = area;
                bestRect = Imgproc.boundingRect(c);
            }
            c.release();
        }
        if (bestRect == null || bestRect.width < 24 || bestRect.height < 36) {
            return null;
        }

        float cx = (bestRect.x + bestRect.width * 0.5f) * ((float) imgW / fgMask.cols());
        float topY = bestRect.y * ((float) imgH / fgMask.rows());
        float botY = (bestRect.y + bestRect.height) * ((float) imgH / fgMask.rows());
        float hipY = topY + (botY - topY) * 0.52f;
        float radius = Math.max(bestRect.width * ((float) imgW / fgMask.cols()), botY - topY) * 0.52f;
        return new PersonRoi(cx, hipY, cx, hipY - radius);
    }

    private java.util.List<PersonRoi> detectPersonCandidates(Mat bgr, int maxCandidates) throws OrtException {
        int imgW = bgr.cols();
        int imgH = bgr.rows();

        float ratio = Math.min((float) DET_SIZE / imgW, (float) DET_SIZE / imgH);
        int resizedW = Math.max(1, Math.round(imgW * ratio));
        int resizedH = Math.max(1, Math.round(imgH * ratio));
        int padW = DET_SIZE - resizedW;
        int padH = DET_SIZE - resizedH;
        int left = padW / 2;
        int top = padH / 2;

        Mat resized = new Mat();
        Imgproc.resize(bgr, resized, new Size(resizedW, resizedH), 0, 0, Imgproc.INTER_LINEAR);

        Mat padded = new Mat();
        Core.copyMakeBorder(resized, padded, top, padH - top, left, padW - left, Core.BORDER_CONSTANT, new Scalar(0, 0, 0));
        resized.release();

        Mat rgb = new Mat();
        Imgproc.cvtColor(padded, rgb, Imgproc.COLOR_BGR2RGB);
        padded.release();

        byte[] bytes = new byte[DET_SIZE * DET_SIZE * 3];
        rgb.get(0, 0, bytes);
        rgb.release();

        this.detBuffer.clear();
        int pixels = DET_SIZE * DET_SIZE;
        if (this.detInputNchw) {
            for (int p = 0; p < pixels; p++) {
                float r = ((bytes[p * 3] & 0xFF) / 127.5f) - 1.0f;
                float g = ((bytes[p * 3 + 1] & 0xFF) / 127.5f) - 1.0f;
                float b = ((bytes[p * 3 + 2] & 0xFF) / 127.5f) - 1.0f;
                this.detBuffer.put(p, r);
                this.detBuffer.put(pixels + p, g);
                this.detBuffer.put(pixels * 2 + p, b);
            }
        } else {
            for (int i = 0; i < bytes.length; i++) {
                this.detBuffer.put(i, ((bytes[i] & 0xFF) / 127.5f) - 1.0f);
            }
        }

        long[] inputShape = this.detInputNchw
            ? new long[] {1, 3, DET_SIZE, DET_SIZE}
            : new long[] {1, DET_SIZE, DET_SIZE, 3};

        float[] regressors = null;
        float[] scores = null;

        try (OnnxTensor tensor = OnnxTensor.createTensor(this.env, this.detBuffer, inputShape);
             OrtSession.Result res = this.detSession.run(Map.of(this.detInputName, tensor)))
        {
            for (Map.Entry<String, OnnxValue> entry : res) {
                OnnxTensor out = (OnnxTensor) entry.getValue();
                FloatBuffer fb = out.getFloatBuffer();
                float[] arr = new float[fb.remaining()];
                fb.duplicate().get(arr);
                if (arr.length == BlazePoseAnchors.NUM_ANCHORS * 12) {
                    regressors = arr;
                } else if (arr.length == BlazePoseAnchors.NUM_ANCHORS) {
                    scores = arr;
                }
            }
        }

        java.util.List<PersonRoi> result = new java.util.ArrayList<>();
        if (regressors == null || scores == null) {
            return result;
        }

        float scale = Math.max(imgW, imgH);
        float padBiasX = left / ratio;
        float padBiasY = top / ratio;

        java.util.List<float[]> scored = new java.util.ArrayList<>();
        for (int i = 0; i < BlazePoseAnchors.NUM_ANCHORS; i++) {
            float s = sigmoid(scores[i]);
            if (s >= DET_SCORE_THRESHOLD) {
                float ax = BlazePoseAnchors.getCenterX(i);
                float ay = BlazePoseAnchors.getCenterY(i);
                int base = i * 12;
                float hipX = (regressors[base + 4] / DET_SIZE + ax) * scale - padBiasX;
                float hipY = (regressors[base + 5] / DET_SIZE + ay) * scale - padBiasY;
                float fullX = (regressors[base + 6] / DET_SIZE + ax) * scale - padBiasX;
                float fullY = (regressors[base + 7] / DET_SIZE + ay) * scale - padBiasY;
                scored.add(new float[] {s, hipX, hipY, fullX, fullY});
            }
        }
        scored.sort((a, b) -> Float.compare(b[0], a[0]));

        // Deduplicate spatially close candidates so retries probe distinct regions
        for (float[] item : scored) {
            boolean duplicate = false;
            for (PersonRoi existing : result) {
                if (Math.hypot(item[1] - existing.hipX, item[2] - existing.hipY) < 40.0) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                result.add(new PersonRoi(item[1], item[2], item[3], item[4]));
                if (result.size() >= maxCandidates) {
                    break;
                }
            }
        }
        return result;
    }

    private PoseResult runPoseLandmark(Mat bgr, PersonRoi roi, float minConf) throws OrtException {
        int imgW = bgr.cols();
        int imgH = bgr.rows();

        float fullDist = (float) Math.hypot(roi.fullX - roi.hipX, roi.fullY - roi.hipY) * ROI_ENLARGE_FACTOR;
        if (fullDist < 8.0f) {
            return null;
        }

        int fullMinX = Math.round(roi.hipX - fullDist);
        int fullMinY = Math.round(roi.hipY - fullDist);
        int fullMaxX = Math.round(roi.hipX + fullDist);
        int fullMaxY = Math.round(roi.hipY + fullDist);

        int cropMinX = Math.max(0, Math.min(imgW, fullMinX));
        int cropMinY = Math.max(0, Math.min(imgH, fullMinY));
        int cropMaxX = Math.max(0, Math.min(imgW, fullMaxX));
        int cropMaxY = Math.max(0, Math.min(imgH, fullMaxY));

        if (cropMaxX <= cropMinX || cropMaxY <= cropMinY) {
            return null;
        }

        Mat cropped = new Mat(bgr, new Rect(cropMinX, cropMinY, cropMaxX - cropMinX, cropMaxY - cropMinY));
        int padLeft = cropMinX - fullMinX;
        int padTop = cropMinY - fullMinY;
        int padRight = fullMaxX - cropMaxX;
        int padBottom = fullMaxY - cropMaxY;

        Mat square = new Mat();
        Core.copyMakeBorder(cropped, square, padTop, padBottom, padLeft, padRight, Core.BORDER_CONSTANT, new Scalar(0, 0, 0));
        cropped.release();

        int sqW = square.cols();
        int sqH = square.rows();
        if (sqW <= 0 || sqH <= 0) {
            square.release();
            return null;
        }

        float padBiasX = cropMinX - padLeft;
        float padBiasY = cropMinY - padTop;
        float hipLocalX = roi.hipX - padBiasX;
        float hipLocalY = roi.hipY - padBiasY;
        float fullLocalX = roi.fullX - padBiasX;
        float fullLocalY = roi.fullY - padBiasY;

        double radians = Math.PI / 2.0 - Math.atan2(-(fullLocalY - hipLocalY), fullLocalX - hipLocalX);
        radians = radians - 2.0 * Math.PI * Math.floor((radians + Math.PI) / (2.0 * Math.PI));
        double angleDeg = Math.toDegrees(radians);

        Mat rotMat = Imgproc.getRotationMatrix2D(new Point(hipLocalX, hipLocalY), angleDeg, 1.0);
        Mat rotated = new Mat();
        Imgproc.warpAffine(square, rotated, rotMat, new Size(sqW, sqH));
        square.release();

        Mat resized = new Mat();
        Imgproc.resize(rotated, resized, new Size(POSE_SIZE, POSE_SIZE), 0, 0, Imgproc.INTER_AREA);
        rotated.release();

        Mat rgb = new Mat();
        Imgproc.cvtColor(resized, rgb, Imgproc.COLOR_BGR2RGB);
        resized.release();

        byte[] bytes = new byte[POSE_SIZE * POSE_SIZE * 3];
        rgb.get(0, 0, bytes);
        rgb.release();

        this.poseBuffer.clear();
        int pixels = POSE_SIZE * POSE_SIZE;
        if (this.poseInputNchw) {
            for (int p = 0; p < pixels; p++) {
                this.poseBuffer.put(p, (bytes[p * 3] & 0xFF) / 255.0f);
                this.poseBuffer.put(pixels + p, (bytes[p * 3 + 1] & 0xFF) / 255.0f);
                this.poseBuffer.put(pixels * 2 + p, (bytes[p * 3 + 2] & 0xFF) / 255.0f);
            }
        } else {
            for (int i = 0; i < bytes.length; i++) {
                this.poseBuffer.put(i, (bytes[i] & 0xFF) / 255.0f);
            }
        }

        long[] inputShape = this.poseInputNchw
            ? new long[] {1, 3, POSE_SIZE, POSE_SIZE}
            : new long[] {1, POSE_SIZE, POSE_SIZE, 3};

        float[] landmarks = null;
        float[] landmarksWorld = null;
        float conf = 0.0f;

        try (OnnxTensor tensor = OnnxTensor.createTensor(this.env, this.poseBuffer, inputShape);
             OrtSession.Result res = this.poseSession.run(Map.of(this.poseInputName, tensor)))
        {
            for (Map.Entry<String, OnnxValue> entry : res) {
                OnnxTensor out = (OnnxTensor) entry.getValue();
                FloatBuffer fb = out.getFloatBuffer();
                int len = fb.remaining();
                if (len == 1) {
                    conf = fb.get(0);
                } else if (len == 195) {
                    landmarks = new float[195];
                    fb.duplicate().get(landmarks);
                } else if (len == 117) {
                    landmarksWorld = new float[117];
                    fb.duplicate().get(landmarksWorld);
                }
            }
        }

        double[] rm = new double[6];
        rotMat.get(0, 0, rm);
        rotMat.release();

        if (conf < minConf || landmarks == null || landmarksWorld == null) {
            return null;
        }

        // Inverse affine rotation mapping from rotated square coords back into full image coords
        double r00 = rm[0], r01 = rm[1], t0 = rm[2];
        double r10 = rm[3], r11 = rm[4], t1 = rm[5];
        double invT0 = -(r00 * t0 + r10 * t1);
        double invT1 = -(r01 * t0 + r11 * t1);

        double cx = sqW * 0.5;
        double cy = sqH * 0.5;
        double origCx = r00 * cx + r10 * cy + invT0;
        double origCy = r01 * cx + r11 * cy + invT1;

        float scaleX = (float) sqW / POSE_SIZE;
        float scaleY = (float) sqH / POSE_SIZE;
        float maxScale = Math.max(scaleX, scaleY);

        // 2D rotation matrix for landmark coordinates around ROI center
        double rad = Math.toRadians(angleDeg);
        double cosA = Math.cos(rad);
        double sinA = Math.sin(rad);

        PoseResult result = new PoseResult();
        result.confidence = conf;
        result.minX = Float.MAX_VALUE;
        result.minY = Float.MAX_VALUE;
        result.maxX = -Float.MAX_VALUE;
        result.maxY = -Float.MAX_VALUE;

        for (int i = 0; i < 39; i++) {
            float lx = (landmarks[i * 5] - POSE_SIZE * 0.5f) * scaleX;
            float ly = (landmarks[i * 5 + 1] - POSE_SIZE * 0.5f) * scaleY;
            float lz = landmarks[i * 5 + 2] * maxScale;
            float vis = sigmoid(landmarks[i * 5 + 3]);
            float pres = sigmoid(landmarks[i * 5 + 4]);

            // Rotate by angle (matching mp_pose.py np.dot(landmarks[:, :2], coords_rot[:, :2]))
            double rx = lx * cosA - ly * sinA;
            double ry = lx * sinA + ly * cosA;

            float px = (float) (rx + origCx + padBiasX);
            float py = (float) (ry + origCy + padBiasY);

            result.screen[i * 5] = px;
            result.screen[i * 5 + 1] = py;
            result.screen[i * 5 + 2] = lz;
            result.screen[i * 5 + 3] = vis;
            result.screen[i * 5 + 4] = pres;

            if (i < 33) {
                result.minX = Math.min(result.minX, px);
                result.minY = Math.min(result.minY, py);
                result.maxX = Math.max(result.maxX, px);
                result.maxY = Math.max(result.maxY, py);
            }

            float wx = landmarksWorld[i * 3];
            float wy = landmarksWorld[i * 3 + 1];
            float wz = landmarksWorld[i * 3 + 2];
            double rwx = wx * cosA - wy * sinA;
            double rwy = wx * sinA + wy * cosA;

            // Convert MediaPipe (+X right, +Y down, +Z away) to right-handed +Y up, +Z forward
            result.world[i * 3] = (float) rwx;
            result.world[i * 3 + 1] = (float) (-rwy);
            result.world[i * 3 + 2] = (float) (-wz);
        }

        // Pad bounding box slightly around subject
        float bw = (result.maxX - result.minX) * 0.12f;
        float bh = (result.maxY - result.minY) * 0.12f;
        result.minX -= bw;
        result.maxX += bw;
        result.minY -= bh;
        result.maxY += bh;
        return result;
    }

    private float buildCanonical3DPose(
        PoseResult r,
        int imgW,
        int imgH,
        short[] depthMm,
        int depthW,
        int depthH,
        FloorDetector floorDetector,
        MocapPose outPose
    ) {
        CanonicalPoseSolver.CanonicalInput in = new CanonicalPoseSolver.CanonicalInput();
        in.imgWidth = imgW;
        in.imgHeight = imgH;

        CanonicalPoseSolver.JointSample lHipSample = singleSample(r, MP_LEFT_HIP, imgW, imgH);
        CanonicalPoseSolver.JointSample rHipSample = singleSample(r, MP_RIGHT_HIP, imgW, imgH);
        CanonicalPoseSolver.JointSample lEarSample = singleSample(r, MP_LEFT_EAR, imgW, imgH);
        CanonicalPoseSolver.JointSample rEarSample = singleSample(r, MP_RIGHT_EAR, imgW, imgH);
        CanonicalPoseSolver.JointSample eyesMid = midSample(r, MP_LEFT_EYE, MP_RIGHT_EYE, imgW, imgH);
        CanonicalPoseSolver.JointSample nose = singleSample(r, MP_NOSE, imgW, imgH);
        CanonicalPoseSolver.JointSample earsMid = lerpSample(lEarSample, rEarSample, 0.5f);

        in.leftHip = lHipSample;
        in.rightHip = rHipSample;
        in.leftEar = lEarSample;
        in.rightEar = rEarSample;
        in.eyesMid = eyesMid;
        in.nose = nose;
        in.earsMid = earsMid;

        CanonicalPoseSolver.JointSample pelvis = lerpSample(lHipSample, rHipSample, 0.5f);
        CanonicalPoseSolver.JointSample torso = midSample(r, MP_LEFT_SHOULDER, MP_RIGHT_SHOULDER, imgW, imgH);
        in.joints.put(MocapJointId.PELVIS, pelvis);
        in.joints.put(MocapJointId.TORSO, torso);
        in.joints.put(MocapJointId.ABDOMEN, lerpSample(pelvis, torso, 0.5f));
        in.joints.put(MocapJointId.NECK, lerpSample(torso, earsMid, 0.35f));
        in.joints.put(MocapJointId.HEAD, lerpSample(earsMid, eyesMid, 0.40f));

        in.joints.put(MocapJointId.LEFT_SHOULDER, singleSample(r, MP_LEFT_SHOULDER, imgW, imgH));
        in.joints.put(MocapJointId.LEFT_ARM, singleSample(r, MP_LEFT_ELBOW, imgW, imgH));
        in.joints.put(MocapJointId.LEFT_FOREARM, singleSample(r, MP_LEFT_WRIST, imgW, imgH));
        in.joints.put(MocapJointId.LEFT_HAND, midSample(r, MP_LEFT_INDEX, MP_LEFT_PINKY, imgW, imgH));

        in.joints.put(MocapJointId.RIGHT_SHOULDER, singleSample(r, MP_RIGHT_SHOULDER, imgW, imgH));
        in.joints.put(MocapJointId.RIGHT_ARM, singleSample(r, MP_RIGHT_ELBOW, imgW, imgH));
        in.joints.put(MocapJointId.RIGHT_FOREARM, singleSample(r, MP_RIGHT_WRIST, imgW, imgH));
        in.joints.put(MocapJointId.RIGHT_HAND, midSample(r, MP_RIGHT_INDEX, MP_RIGHT_PINKY, imgW, imgH));

        in.joints.put(MocapJointId.LEFT_THIGH, singleSample(r, MP_LEFT_KNEE, imgW, imgH));
        in.joints.put(MocapJointId.LEFT_LEG, singleSample(r, MP_LEFT_ANKLE, imgW, imgH));
        in.joints.put(MocapJointId.LEFT_FOOT, midSample(r, MP_LEFT_HEEL, MP_LEFT_FOOT_INDEX, imgW, imgH));

        in.joints.put(MocapJointId.RIGHT_THIGH, singleSample(r, MP_RIGHT_KNEE, imgW, imgH));
        in.joints.put(MocapJointId.RIGHT_LEG, singleSample(r, MP_RIGHT_ANKLE, imgW, imgH));
        in.joints.put(MocapJointId.RIGHT_FOOT, midSample(r, MP_RIGHT_HEEL, MP_RIGHT_FOOT_INDEX, imgW, imgH));

        in.pelvisPxX = (r.screen[MP_LEFT_HIP * 5] + r.screen[MP_RIGHT_HIP * 5]) * 0.5f;
        in.pelvisPxY = (r.screen[MP_LEFT_HIP * 5 + 1] + r.screen[MP_RIGHT_HIP * 5 + 1]) * 0.5f;
        in.depthMeters = this.estimateDepthMeters(r, imgW, imgH, depthMm, depthW, depthH);
        in.depthKnown = this.subjectDepth.isKnown();
        in.minX = r.minX;
        in.minY = r.minY;
        in.maxX = r.maxX;
        in.maxY = r.maxY;

        return this.solver.solve(in, floorDetector, outPose);
    }

    private float estimateDepthMeters(
        PoseResult r, int imgW, int imgH, short[] depthMm, int depthW, int depthH
    ) {
        if (depthMm != null && depthW > 0 && depthH > 0) {
            float hx = (r.screen[MP_LEFT_HIP * 5] + r.screen[MP_RIGHT_HIP * 5]) * 0.5f;
            float hy = (r.screen[MP_LEFT_HIP * 5 + 1] + r.screen[MP_RIGHT_HIP * 5 + 1]) * 0.5f;
            float shX = (r.screen[MP_LEFT_SHOULDER * 5] + r.screen[MP_RIGHT_SHOULDER * 5]) * 0.5f;
            float shY = (r.screen[MP_LEFT_SHOULDER * 5 + 1] + r.screen[MP_RIGHT_SHOULDER * 5 + 1]) * 0.5f;
            int medianMm = NvidiaMaxinePoseEstimator.sampleTorsoDepthMm(
                depthMm, depthW, depthH, imgW, imgH, hx, hy, shX, shY, this.subjectDepth.previousOrZero()
            );
            if (medianMm > 400 && medianMm < 5000) {
                float cand = medianMm / 1000.0f;
                return this.subjectDepth.updateFromSensor(cand);
            }
        }

        float sx1 = r.screen[MP_LEFT_SHOULDER * 5];
        float sy1 = r.screen[MP_LEFT_SHOULDER * 5 + 1];
        float sx2 = r.screen[MP_RIGHT_SHOULDER * 5];
        float sy2 = r.screen[MP_RIGHT_SHOULDER * 5 + 1];
        float hx = (r.screen[MP_LEFT_HIP * 5] + r.screen[MP_RIGHT_HIP * 5]) * 0.5f;
        float hy = (r.screen[MP_LEFT_HIP * 5 + 1] + r.screen[MP_RIGHT_HIP * 5 + 1]) * 0.5f;
        float shPx = (float) Math.hypot(sx1 - sx2, sy1 - sy2);
        float torsoPx = (float) Math.hypot((sx1 + sx2) * 0.5f - hx, (sy1 + sy2) * 0.5f - hy);
        float pxPerMeter = Math.max(shPx / 0.40f, torsoPx / 0.52f);
        if (pxPerMeter > 20.0f) {
            float fy = FloorDetector.estimateFocalY(imgH);
            float est = Math.max(0.55f, Math.min(6.0f, fy / pxPerMeter));
            this.subjectDepth.update(est, 0.2f);
        }
        return this.subjectDepth.get();
    }

    @SuppressWarnings("unused")
    private static Quaternionf upperLimbOrientation(
        Vector3f start, Vector3f mid, Vector3f childEnd, Quaternionf parentRot, boolean isArm
    ) {
        return CanonicalPoseSolver.upperLimbOrientation(start, mid, childEnd, parentRot, isArm);
    }

    @SuppressWarnings("unused")
    private static Quaternionf childLimbOrientation(
        Vector3f start, Vector3f end, Quaternionf parentWorld, Vector3f fallbackRight
    ) {
        return CanonicalPoseSolver.childLimbOrientation(start, end, parentWorld, fallbackRight);
    }

    private static CanonicalPoseSolver.JointSample singleSample(PoseResult r, int idx, int imgW, int imgH) {
        CanonicalPoseSolver.JointSample s = new CanonicalPoseSolver.JointSample();
        s.nx = r.screen[idx * 5] / imgW;
        s.ny = r.screen[idx * 5 + 1] / imgH;
        s.confidence = Math.min(r.screen[idx * 5 + 3], r.screen[idx * 5 + 4]);
        s.worldPos.set(r.world[idx * 3], r.world[idx * 3 + 1], r.world[idx * 3 + 2]);
        return s;
    }

    private static CanonicalPoseSolver.JointSample midSample(PoseResult r, int a, int b, int imgW, int imgH) {
        return lerpSample(singleSample(r, a, imgW, imgH), singleSample(r, b, imgW, imgH), 0.5f);
    }

    private static CanonicalPoseSolver.JointSample lerpSample(
        CanonicalPoseSolver.JointSample a, CanonicalPoseSolver.JointSample b, float t
    ) {
        CanonicalPoseSolver.JointSample s = new CanonicalPoseSolver.JointSample();
        s.nx = a.nx + (b.nx - a.nx) * t;
        s.ny = a.ny + (b.ny - a.ny) * t;
        s.confidence = Math.min(a.confidence, b.confidence);
        s.worldPos.set(a.worldPos).lerp(b.worldPos, t);
        return s;
    }

    private static float sigmoid(float x) {
        if (x > 20.0f) { return 1.0f; }
        if (x < -20.0f) { return 0.0f; }
        return (float) (1.0 / (1.0 + Math.exp(-x)));
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    @Override
    public void requestNeutralCalibration() {
        this.solver.requestNeutralCalibration();
    }

    @Override
    public void resetNeutralCalibration() {
        this.solver.resetNeutralCalibration();
    }

    @Override
    public void resetTracking() {
        this.solver.reset();
        this.subjectDepth.reset();
        this.hasPrevRoi = false;
        this.roiVelX = 0.0f;
        this.roiVelY = 0.0f;
    }

    @Override
    public boolean isNeutralCalibrated() {
        return this.solver.isNeutralCalibrated();
    }

    @Override
    public void close() {
        try {
            this.detSession.close();
        } catch (OrtException ignored) {}
        try {
            this.poseSession.close();
        } catch (OrtException ignored) {}
    }

    private record InputSpec(String name, boolean nchw) {}

    private static class PersonRoi {
        final float hipX, hipY, fullX, fullY;
        PersonRoi(float hipX, float hipY, float fullX, float fullY) {
            this.hipX = hipX;
            this.hipY = hipY;
            this.fullX = fullX;
            this.fullY = fullY;
        }
    }

    private static class PoseResult {
        float confidence;
        final float[] screen = new float[39 * 5];
        final float[] world = new float[39 * 3];
        float minX, minY, maxX, maxY;
    }
}
