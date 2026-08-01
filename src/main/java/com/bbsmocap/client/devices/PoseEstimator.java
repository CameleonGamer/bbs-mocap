package com.bbsmocap.client.devices;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapPose;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Human pose estimation using YOLOv8n-pose (ONNX) through ONNX Runtime.
 *
 * Detects a single person (as specified: only one person can be captured
 * at a time) and produces a MocapPose in the mocap skeleton hierarchy.
 * Keypoint confidence below the threshold marks the joint as lost.
 */
public class PoseEstimator {

    public static final int DEFAULT_INPUT_SIZE = 640;
    public static final int NUM_POINTS = 17;
    public static final int NUM_ATTRS = 4 + 1 + NUM_POINTS * 3;

    public static final float DETECTION_THRESHOLD = 0.3f;
    public static final float KEYPOINT_THRESHOLD = 0.35f;

    private static float sigmoid(float x) {
        if (x > 20) { return 1.0f; }
        if (x < -20) { return 0.0f; }
        return (float) (1.0 / (1.0 + Math.exp(-x)));
    }

    private final OrtSession session;
    private final String inputName;
    private final Map<Integer, double[]> previousPoints = new HashMap<>();

    private final int inputSize;
    private final FloatBuffer chwDirect;

    public PoseEstimator(Path modelPath) throws OrtException {
        OpenCVNativeLoader.load();

        OrtEnvironment env = OrtEnvironment.getEnvironment();

        OrtSession.SessionOptions options = new OrtSession.SessionOptions();
        options.setIntraOpNumThreads(2);

        this.session = env.createSession(modelPath.toString(), options);

        String name = "images";
        int size = DEFAULT_INPUT_SIZE;
        for (Map.Entry<String, NodeInfo> entry : this.session.getInputInfo().entrySet()) {
            name = entry.getKey();
            TensorInfo tensorInfo = (TensorInfo) entry.getValue().getInfo();
            long[] shape = tensorInfo.getShape();
            if (shape.length >= 4 && shape[2] > 0 && shape[2] == shape[3]) {
                size = (int) shape[2];
            }
            break;
        }
        this.inputName = name;
        this.inputSize = size;

        this.chwDirect = ByteBuffer.allocateDirect(this.inputSize * this.inputSize * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    public void close() {
        try {
            this.session.close();
        } catch (OrtException ignored) {
        }
    }

    /**
     * Detects the person in the given BGR frame and fills the pose.
     *
     * @param stats out[0] = tracking quality (0..100), out[1] = processing time (ms)
     * @return true when a person is detected
     */
    public boolean detect(Mat bgr, MocapPose pose, Set<String> lostJoints, float[] stats) {
        long start = System.nanoTime();

        int width = bgr.cols();
        int height = bgr.rows();

        try {
            Mat resized = new Mat();
            Imgproc.resize(bgr, resized, new Size(this.inputSize, this.inputSize));

            Mat floatMat = new Mat();
            resized.convertTo(floatMat, CvType.CV_32FC3, 1.0 / 255.0);
            resized.release();

            float[] hwc = new float[this.inputSize * this.inputSize * 3];
            floatMat.get(0, 0, hwc);
            floatMat.release();

            int pixels = this.inputSize * this.inputSize;
            this.chwDirect.clear();
            for (int p = 0, i = 0; p < pixels; p++) {
                float b = hwc[i++];
                float g = hwc[i++];
                float r = hwc[i++];

                this.chwDirect.put(p, r);
                this.chwDirect.put(pixels + p, g);
                this.chwDirect.put(pixels * 2 + p, b);
            }

            float[] data;
            try (OnnxTensor input = OnnxTensor.createTensor(OrtEnvironment.getEnvironment(),
                this.chwDirect, new long[] {1, 3, this.inputSize, this.inputSize}))
            {
                try (OrtSession.Result result = this.session.run(Map.of(this.inputName, input))) {
                    OnnxTensor output = (OnnxTensor) result.get(0);

                    FloatBuffer buffer = output.getFloatBuffer();
                    data = new float[buffer.remaining()];
                    buffer.duplicate().get(data);
                }
            }

            float processingMs = (System.nanoTime() - start) / 1_000_000.0f;
            stats[1] = processingMs;

            int detections = data.length / NUM_ATTRS;

            int bestIndex = -1;
            float bestConfidence = 0;

            for (int n = 0; n < detections; n++) {
                float confidence = sigmoid(data[n * NUM_ATTRS + 4]);
                if (confidence > bestConfidence) {
                    bestConfidence = confidence;
                    bestIndex = n;
                }
            }

            if (bestIndex == -1 || bestConfidence < DETECTION_THRESHOLD) {
                stats[0] = 0;
                return false;
            }

            double[] points = new double[NUM_POINTS * 3];
            int base = bestIndex * NUM_ATTRS;

            for (int j = 0; j < NUM_POINTS; j++) {
                points[j * 3] = data[base + 5 + j * 3] / this.inputSize * width;
                points[j * 3 + 1] = data[base + 6 + j * 3] / this.inputSize * height;
                points[j * 3 + 2] = sigmoid(data[base + 7 + j * 3]);
            }

            float averageConfidence = 0;
            int counted = 0;

            for (int j = 0; j < NUM_POINTS; j++) {
                double conf = points[j * 3 + 2];
                if (conf < KEYPOINT_THRESHOLD) {
                    double[] previous = this.previousPoints.get(j);
                    if (previous != null) {
                        points[j * 3] = previous[0];
                        points[j * 3 + 1] = previous[1];
                        points[j * 3 + 2] = previous[2] * 0.6;
                        conf = points[j * 3 + 2];
                    }
                }

                if (conf >= KEYPOINT_THRESHOLD) {
                    this.previousPoints.put(j, new double[] {points[j * 3], points[j * 3 + 1], points[j * 3 + 2]});
                    averageConfidence += conf;
                    counted++;
                } else {
                    this.previousPoints.remove(j);
                }
            }

            stats[0] = counted > 0 ? averageConfidence / counted * 100.0f : 0;

            this.buildPose(points, pose, lostJoints);
            return true;
        } catch (OrtException e) {
            System.out.println("[bbsmocap] PoseEstimator detect error: " + e);
            stats[0] = 0;
            stats[1] = (System.nanoTime() - start) / 1_000_000.0f;
            return false;
        }
    }

    private void buildPose(double[] points, MocapPose pose, Set<String> lostJoints) {
        double[] neck = midpoint(points, 5, 6);
        double[] root = midpoint(points, 11, 12);
        double[] spine = midpoint(root, neck);
        double[] chest = midpoint(spine, neck);

        Map<String, double[]> world = new HashMap<>();
        double scale = this.computeScale(points);

        world.put("root", new double[] {0, 0, 0});
        world.put("spine", toWorld(spine, root, scale));
        world.put("chest", toWorld(chest, root, scale));
        world.put("neck", toWorld(neck, root, scale));
        world.put("head", toWorld(point(points, 0), root, scale));

        world.put("left_shoulder", toWorld(point(points, 5), root, scale));
        world.put("left_arm", toWorld(point(points, 7), root, scale));
        world.put("left_forearm", toWorld(point(points, 9), root, scale));
        world.put("right_shoulder", toWorld(point(points, 6), root, scale));
        world.put("right_arm", toWorld(point(points, 8), root, scale));
        world.put("right_forearm", toWorld(point(points, 10), root, scale));

        world.put("left_hip", toWorld(point(points, 11), root, scale));
        world.put("left_thigh", toWorld(point(points, 13), root, scale));
        world.put("left_shin", toWorld(point(points, 15), root, scale));
        world.put("right_hip", toWorld(point(points, 12), root, scale));
        world.put("right_thigh", toWorld(point(points, 14), root, scale));
        world.put("right_shin", toWorld(point(points, 16), root, scale));

        lostJoints.clear();

        this.addBone(pose, world, lostJoints, "root", null, points, 0);
        this.addBone(pose, world, lostJoints, "spine", "root", points, 0);
        this.addBone(pose, world, lostJoints, "chest", "spine", points, 0);
        this.addBone(pose, world, lostJoints, "neck", "chest", points, 0);
        this.addBone(pose, world, lostJoints, "head", "neck", points, 0);

        this.addBone(pose, world, lostJoints, "left_shoulder", "chest", points, 5);
        this.addBone(pose, world, lostJoints, "left_arm", "left_shoulder", points, 7);
        this.addBone(pose, world, lostJoints, "left_forearm", "left_arm", points, 9);
        this.addBone(pose, world, lostJoints, "right_shoulder", "chest", points, 6);
        this.addBone(pose, world, lostJoints, "right_arm", "right_shoulder", points, 8);
        this.addBone(pose, world, lostJoints, "right_forearm", "right_arm", points, 10);

        this.addBone(pose, world, lostJoints, "left_hip", "root", points, 11);
        this.addBone(pose, world, lostJoints, "left_thigh", "left_hip", points, 13);
        this.addBone(pose, world, lostJoints, "left_shin", "left_thigh", points, 15);
        this.addBone(pose, world, lostJoints, "right_hip", "root", points, 12);
        this.addBone(pose, world, lostJoints, "right_thigh", "right_hip", points, 14);
        this.addBone(pose, world, lostJoints, "right_shin", "right_thigh", points, 16);

        pose.setRootBone("root");
    }

    private void addBone(MocapPose pose, Map<String, double[]> world, Set<String> lostJoints,
        String name, String parentName, double[] points, int pointIndex)
    {
        double[] worldPos = world.get(name);
        if (worldPos == null) {
            lostJoints.add(name);
            return;
        }

        boolean lost = pointIndex > 0 && points[pointIndex * 3 + 2] < KEYPOINT_THRESHOLD;
        if (lost) {
            lostJoints.add(name);
        }

        Vector3f local = new Vector3f(0, 0, 0);
        Quaternionf rotation = new Quaternionf().identity();

        if (parentName != null) {
            double[] parentPos = world.get(parentName);
            if (parentPos != null) {
                double dx = worldPos[0] - parentPos[0];
                double dy = worldPos[1] - parentPos[1];
                double length = Math.sqrt(dx * dx + dy * dy);

                if (length > 0.0001) {
                    local.y = (float) length;
                    rotation.rotationTo(new Vector3f(0, 1, 0), new Vector3f((float) (dx / length), (float) (dy / length), 0));
                }
            }
        }

        MocapBone bone = pose.addBone(name, local, rotation);
        if (parentName != null) {
            MocapBone parent = pose.getBone(parentName);
            if (parent != null) {
                bone.setParent(parent);
            }
        }
    }

    private double computeScale(double[] points) {
        double[] ls = point(points, 5);
        double[] rs = point(points, 6);

        if (ls != null && rs != null) {
            double dx = ls[0] - rs[0];
            double dy = ls[1] - rs[1];
            double dist = Math.sqrt(dx * dx + dy * dy);
            if (dist > 4) {
                return 0.45 / dist;
            }
        }

        return 1.8 / 640.0;
    }

    private static double[] toWorld(double[] pixel, double[] root, double scale) {
        if (pixel == null) {
            return null;
        }

        return new double[] {(pixel[0] - root[0]) * scale, -(pixel[1] - root[1]) * scale, 0};
    }

    private static double[] midpoint(double[] points, int a, int b) {
        double[] pa = point(points, a);
        double[] pb = point(points, b);

        if (pa == null || pb == null) {
            return null;
        }

        return new double[] {(pa[0] + pb[0]) / 2, (pa[1] + pb[1]) / 2};
    }

    private static double[] midpoint(double[] a, double[] b) {
        if (a == null || b == null) {
            return null;
        }

        return new double[] {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2};
    }

    private static double[] point(double[] points, int index) {
        if (index < 0 || index >= NUM_POINTS) {
            return null;
        }

        double conf = points[index * 3 + 2];
        if (conf < KEYPOINT_THRESHOLD) {
            return null;
        }

        return new double[] {points[index * 3], points[index * 3 + 1]};
    }
}
