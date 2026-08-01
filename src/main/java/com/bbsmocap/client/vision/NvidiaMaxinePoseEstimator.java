package com.bbsmocap.client.vision;

import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import net.fabricmc.loader.api.FabricLoader;
import org.opencv.core.Mat;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * NVIDIA Maxine AR SDK 3D Body Pose Estimation backend (RTX TensorRT GPU acceleration).
 *
 * Uses the lightweight JNI bridge (bbs_nvar.dll) which dynamically loads NVCVImage.dll and
 * nvARPose.dll from the user's local NVIDIA Maxine AR SDK installation when present, with zero
 * crash or proprietary binary bundling when absent.
 */
public class NvidiaMaxinePoseEstimator implements PoseEstimator {

    // NVIDIA Maxine BodyPoseEstimation 34-keypoint indices
    private static final int NV_PELVIS = 0;
    private static final int NV_LEFT_HIP = 1;
    private static final int NV_RIGHT_HIP = 2;
    private static final int NV_TORSO = 3;
    private static final int NV_LEFT_KNEE = 4;
    private static final int NV_RIGHT_KNEE = 5;
    private static final int NV_NECK = 6;
    private static final int NV_LEFT_ANKLE = 7;
    private static final int NV_RIGHT_ANKLE = 8;
    private static final int NV_LEFT_BIG_TOE = 9;
    private static final int NV_RIGHT_BIG_TOE = 10;
    private static final int NV_LEFT_HEEL = 13;
    private static final int NV_RIGHT_HEEL = 14;
    private static final int NV_NOSE = 15;
    private static final int NV_LEFT_EYE = 16;
    private static final int NV_RIGHT_EYE = 17;
    private static final int NV_LEFT_EAR = 18;
    private static final int NV_RIGHT_EAR = 19;
    private static final int NV_LEFT_SHOULDER = 20;
    private static final int NV_RIGHT_SHOULDER = 21;
    private static final int NV_LEFT_ELBOW = 22;
    private static final int NV_RIGHT_ELBOW = 23;
    private static final int NV_LEFT_WRIST = 24;
    private static final int NV_RIGHT_WRIST = 25;
    private static final int NV_LEFT_PINKY = 26;
    private static final int NV_RIGHT_PINKY = 27;
    private static final int NV_LEFT_INDEX = 30;
    private static final int NV_RIGHT_INDEX = 31;

    private static final int MAX_KP = 128;

    private static volatile boolean bridgeLoaded;
    private static volatile boolean sdkAvailable;
    private static volatile String cachedSdkPath = "";
    private static volatile String cachedGpuName = "";

    static {
        loadNativeBridge();
    }

    private long nativeHandle;
    private final CanonicalPoseSolver solver = new CanonicalPoseSolver();
    private float prevDepthMeters = 1.8f;

    private final float[] kp2dBuf = new float[MAX_KP * 2];
    private final float[] kp3dBuf = new float[MAX_KP * 3];
    private final float[] confBuf = new float[MAX_KP];
    private final float[] bboxBuf = new float[5];
    private final int[] metaBuf = new int[2];
    private byte[] bgrWorkBuf;

    public NvidiaMaxinePoseEstimator(int initWidth, int initHeight) {
        if (!bridgeLoaded) {
            throw new IllegalStateException("NVIDIA Maxine JNI bridge (bbs_nvar.dll) not loaded");
        }
        long handle = initNative(initWidth > 0 ? initWidth : 640, initHeight > 0 ? initHeight : 480);
        if (handle == 0L) {
            throw new IllegalStateException("NVIDIA Maxine AR SDK initialization failed or SDK/models missing");
        }
        this.nativeHandle = handle;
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
    public boolean isNeutralCalibrated() {
        return this.solver.isNeutralCalibrated();
    }

    public static boolean isBridgeLoaded() {
        return bridgeLoaded;
    }

    public static boolean isSdkAvailable() {
        return bridgeLoaded && sdkAvailable;
    }

    public static String getDetectedSdkPath() {
        return cachedSdkPath != null ? cachedSdkPath : "";
    }

    public static String getDetectedGpuName() {
        return cachedGpuName != null ? cachedGpuName : "";
    }

    public static void rescanSdk() {
        if (!bridgeLoaded) {
            loadNativeBridge();
            return;
        }
        try {
            cachedGpuName = safeString(getGpuNameNative());
            cachedSdkPath = safeString(detectSdkPathNative());
            sdkAvailable = isSdkAvailableNative();
        } catch (Throwable t) {
            sdkAvailable = false;
        }
    }

    @Override
    public String getEngineDisplayName() {
        String gpu = getDetectedGpuName();
        return gpu.isEmpty() ? "NVIDIA Maxine AR (RTX)" : "NVIDIA Maxine (" + gpu + ")";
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
        if (this.nativeHandle == 0L || bgrFrame == null || bgrFrame.empty()) {
            outStats[0] = 0.0f;
            outStats[1] = 0.0f;
            return false;
        }

        int width = bgrFrame.cols();
        int height = bgrFrame.rows();
        int needed = width * height * 3;
        if (this.bgrWorkBuf == null || this.bgrWorkBuf.length != needed) {
            this.bgrWorkBuf = new byte[needed];
        }

        Mat cont = bgrFrame.isContinuous() ? bgrFrame : bgrFrame.clone();
        try {
            cont.get(0, 0, this.bgrWorkBuf);
        } finally {
            if (cont != bgrFrame) {
                cont.release();
            }
        }

        boolean ok = processBgrNative(
            this.nativeHandle,
            this.bgrWorkBuf,
            width,
            height,
            this.kp2dBuf,
            this.kp3dBuf,
            this.confBuf,
            this.bboxBuf,
            this.metaBuf
        );

        if (!ok || this.metaBuf[1] < 32) {
            outStats[0] = 0.0f;
            outStats[1] = (System.nanoTime() - startNs) / 1_000_000.0f;
            return false;
        }

        // Determine if 3D output is centimetre-scaled vs metric and normalize to metres
        float dyNeckPelvis = Math.abs(this.kp3dBuf[NV_NECK * 3 + 1] - this.kp3dBuf[NV_PELVIS * 3 + 1]);
        float worldScale = dyNeckPelvis > 5.0f ? 0.01f : 1.0f;

        CanonicalPoseSolver.CanonicalInput in = new CanonicalPoseSolver.CanonicalInput();
        in.imgWidth = width;
        in.imgHeight = height;

        CanonicalPoseSolver.JointSample lHip = singleSample(NV_LEFT_HIP, width, height, worldScale);
        CanonicalPoseSolver.JointSample rHip = singleSample(NV_RIGHT_HIP, width, height, worldScale);
        CanonicalPoseSolver.JointSample lEar = singleSample(NV_LEFT_EAR, width, height, worldScale);
        CanonicalPoseSolver.JointSample rEar = singleSample(NV_RIGHT_EAR, width, height, worldScale);
        CanonicalPoseSolver.JointSample lEye = singleSample(NV_LEFT_EYE, width, height, worldScale);
        CanonicalPoseSolver.JointSample rEye = singleSample(NV_RIGHT_EYE, width, height, worldScale);

        in.leftHip = lHip;
        in.rightHip = rHip;
        in.leftEar = lEar;
        in.rightEar = rEar;
        in.eyesMid = lerpSample(lEye, rEye, 0.5f);
        in.nose = singleSample(NV_NOSE, width, height, worldScale);
        in.earsMid = lerpSample(lEar, rEar, 0.5f);

        CanonicalPoseSolver.JointSample pelvis = singleSample(NV_PELVIS, width, height, worldScale);
        CanonicalPoseSolver.JointSample neck = singleSample(NV_NECK, width, height, worldScale);
        CanonicalPoseSolver.JointSample torsoMid = singleSample(NV_TORSO, width, height, worldScale);
        CanonicalPoseSolver.JointSample lSh = singleSample(NV_LEFT_SHOULDER, width, height, worldScale);
        CanonicalPoseSolver.JointSample rSh = singleSample(NV_RIGHT_SHOULDER, width, height, worldScale);
        CanonicalPoseSolver.JointSample shMid = lerpSample(lSh, rSh, 0.5f);

        in.joints.put(MocapJointId.PELVIS, pelvis);
        in.joints.put(MocapJointId.ABDOMEN, torsoMid);
        in.joints.put(MocapJointId.TORSO, shMid);
        in.joints.put(MocapJointId.NECK, neck);
        in.joints.put(MocapJointId.HEAD, lerpSample(in.earsMid, in.eyesMid, 0.40f));

        in.joints.put(MocapJointId.LEFT_SHOULDER, lSh);
        in.joints.put(MocapJointId.LEFT_ARM, singleSample(NV_LEFT_ELBOW, width, height, worldScale));
        in.joints.put(MocapJointId.LEFT_FOREARM, singleSample(NV_LEFT_WRIST, width, height, worldScale));
        in.joints.put(MocapJointId.LEFT_HAND, midSample(NV_LEFT_INDEX, NV_LEFT_PINKY, width, height, worldScale));

        in.joints.put(MocapJointId.RIGHT_SHOULDER, rSh);
        in.joints.put(MocapJointId.RIGHT_ARM, singleSample(NV_RIGHT_ELBOW, width, height, worldScale));
        in.joints.put(MocapJointId.RIGHT_FOREARM, singleSample(NV_RIGHT_WRIST, width, height, worldScale));
        in.joints.put(MocapJointId.RIGHT_HAND, midSample(NV_RIGHT_INDEX, NV_RIGHT_PINKY, width, height, worldScale));

        in.joints.put(MocapJointId.LEFT_THIGH, singleSample(NV_LEFT_KNEE, width, height, worldScale));
        in.joints.put(MocapJointId.LEFT_LEG, singleSample(NV_LEFT_ANKLE, width, height, worldScale));
        in.joints.put(MocapJointId.LEFT_FOOT, midSample(NV_LEFT_HEEL, NV_LEFT_BIG_TOE, width, height, worldScale));

        in.joints.put(MocapJointId.RIGHT_THIGH, singleSample(NV_RIGHT_KNEE, width, height, worldScale));
        in.joints.put(MocapJointId.RIGHT_LEG, singleSample(NV_RIGHT_ANKLE, width, height, worldScale));
        in.joints.put(MocapJointId.RIGHT_FOOT, midSample(NV_RIGHT_HEEL, NV_RIGHT_BIG_TOE, width, height, worldScale));

        in.pelvisPxX = this.kp2dBuf[NV_PELVIS * 2];
        in.pelvisPxY = this.kp2dBuf[NV_PELVIS * 2 + 1];
        in.minX = this.bboxBuf[0];
        in.minY = this.bboxBuf[1];
        in.maxX = this.bboxBuf[0] + this.bboxBuf[2];
        in.maxY = this.bboxBuf[1] + this.bboxBuf[3];
        in.depthMeters = this.estimateDepthMeters(width, height, depthMm, depthWidth, depthHeight);

        float quality = this.solver.solve(in, floorDetector, outPose);
        outStats[0] = quality;
        outStats[1] = (System.nanoTime() - startNs) / 1_000_000.0f;
        return true;
    }

    private float estimateDepthMeters(int imgW, int imgH, short[] depthMm, int depthW, int depthH) {
        if (depthMm != null && depthW > 0 && depthH > 0) {
            float pelvisX = this.kp2dBuf[NV_PELVIS * 2];
            float pelvisY = this.kp2dBuf[NV_PELVIS * 2 + 1];
            float torsoX = (this.kp2dBuf[NV_LEFT_SHOULDER * 2] + this.kp2dBuf[NV_RIGHT_SHOULDER * 2]) * 0.5f;
            float torsoY = (this.kp2dBuf[NV_LEFT_SHOULDER * 2 + 1] + this.kp2dBuf[NV_RIGHT_SHOULDER * 2 + 1]) * 0.5f;
            int medianMm = sampleTorsoDepthMm(
                depthMm, depthW, depthH, imgW, imgH, pelvisX, pelvisY, torsoX, torsoY, this.prevDepthMeters
            );
            if (medianMm > 400 && medianMm < 5000) {
                float cand = medianMm / 1000.0f;
                if (Math.abs(cand - this.prevDepthMeters) < 0.55f) {
                    this.prevDepthMeters = this.prevDepthMeters * 0.65f + cand * 0.35f;
                } else {
                    this.prevDepthMeters = this.prevDepthMeters * 0.90f + cand * 0.10f;
                }
                return this.prevDepthMeters;
            }
        }
        float zRaw = this.kp3dBuf[NV_PELVIS * 3 + 2];
        float zMeters = Math.abs(zRaw) > 10.0f ? Math.abs(zRaw) * 0.01f : Math.abs(zRaw);
        if (zMeters > 0.55f && zMeters < 6.0f) {
            this.prevDepthMeters = this.prevDepthMeters * 0.75f + zMeters * 0.25f;
        }
        return this.prevDepthMeters;
    }

    static int sampleTorsoDepthMm(
        short[] depthMm, int depthW, int depthH, int imgW, int imgH,
        float pelvisPxX, float pelvisPxY, float shMidPxX, float shMidPxY, float prevDepthMeters
    ) {
        if (depthMm == null || depthW <= 0 || depthH <= 0 || imgW <= 0 || imgH <= 0) {
            return 0;
        }
        float[][] fracPts = {
            {pelvisPxX, pelvisPxY},
            {pelvisPxX * 0.5f + shMidPxX * 0.5f, pelvisPxY * 0.5f + shMidPxY * 0.5f},
            {pelvisPxX * 0.2f + shMidPxX * 0.8f, pelvisPxY * 0.2f + shMidPxY * 0.8f}
        };
        int[] samples = new int[3];
        int valid = 0;
        for (float[] pt : fracPts) {
            if (!Float.isFinite(pt[0]) || !Float.isFinite(pt[1])) continue;
            int dx = Math.max(0, Math.min(depthW - 1, Math.round((pt[0] / imgW) * depthW)));
            int dy = Math.max(0, Math.min(depthH - 1, Math.round((pt[1] / imgH) * depthH)));
            int d = sampleDepthMedian5x5(depthMm, depthW, depthH, dx, dy);
            if (d > 400 && d < 5000) {
                samples[valid++] = d;
            }
        }
        if (valid == 0) {
            return 0;
        }
        Arrays.sort(samples, 0, valid);
        if (valid == 1) {
            return samples[0];
        }
        // If an arm/hand crosses closely in front of pelvis or abdomen, prefer torso sample consistent with prevDepth
        int prevMm = Math.round(prevDepthMeters * 1000.0f);
        int closestIdx = 0;
        int closestDiff = Integer.MAX_VALUE;
        for (int i = 0; i < valid; i++) {
            int diff = Math.abs(samples[i] - prevMm);
            if (diff < closestDiff) {
                closestDiff = diff;
                closestIdx = i;
            }
        }
        // Pick median unless median itself jumped closer by > 350mm while another torso sample matches previous depth
        int median = samples[valid / 2];
        if (prevMm > 450 && (prevMm - median) > 350 && Math.abs(samples[valid - 1] - prevMm) < 300) {
            return samples[valid - 1];
        }
        if (prevMm > 450 && (prevMm - samples[0]) > 350 && closestDiff < 300) {
            return samples[closestIdx];
        }
        return median;
    }

    static int sampleDepthMedian5x5(short[] depthMm, int w, int h, int cx, int cy) {
        int[] vals = new int[25];
        int count = 0;
        for (int dy = -2; dy <= 2; dy++) {
            int y = cy + dy;
            if (y < 0 || y >= h) continue;
            for (int dx = -2; dx <= 2; dx++) {
                int x = cx + dx;
                if (x < 0 || x >= w) continue;
                int d = depthMm[y * w + x] & 0xFFFF;
                if (d > 400 && d < 5000) {
                    vals[count++] = d;
                }
            }
        }
        if (count == 0) {
            return 0;
        }
        Arrays.sort(vals, 0, count);
        return vals[count / 2];
    }

    private CanonicalPoseSolver.JointSample singleSample(int idx, int imgW, int imgH, float worldScale) {
        CanonicalPoseSolver.JointSample s = new CanonicalPoseSolver.JointSample();
        s.nx = this.kp2dBuf[idx * 2] / Math.max(1, imgW);
        s.ny = this.kp2dBuf[idx * 2 + 1] / Math.max(1, imgH);
        s.confidence = Math.max(0.0f, Math.min(1.0f, this.confBuf[idx]));
        // NVIDIA pinhole coords (+X right, +Y down, +Z away) -> canonical (+X left, +Y up, +Z toward cam)
        s.worldPos.set(
            this.kp3dBuf[idx * 3] * worldScale,
            -this.kp3dBuf[idx * 3 + 1] * worldScale,
            -this.kp3dBuf[idx * 3 + 2] * worldScale
        );
        return s;
    }

    private CanonicalPoseSolver.JointSample midSample(int a, int b, int imgW, int imgH, float worldScale) {
        return lerpSample(singleSample(a, imgW, imgH, worldScale), singleSample(b, imgW, imgH, worldScale), 0.5f);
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

    @Override
    public void close() {
        if (this.nativeHandle != 0L) {
            try {
                shutdownNative(this.nativeHandle);
            } catch (Throwable ignored) {
            }
            this.nativeHandle = 0L;
        }
    }

    private static String safeString(String s) {
        return s == null ? "" : s.trim();
    }

    private static void loadNativeBridge() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (!os.contains("win")) {
            bridgeLoaded = false;
            return;
        }

        String fileName = "bbs_nvar.dll";
        try {
            Path configRoot;
            try {
                configRoot = FabricLoader.getInstance().getConfigDir();
            } catch (Throwable t) {
                configRoot = Path.of("config");
            }
            Path cfgDir = configRoot.resolve("bbsmocap").resolve("natives").resolve("windows");
            Path cfgNative = cfgDir.resolve(fileName);
            String resPath = "/assets/bbsmocap/natives/windows/" + fileName;
            try (InputStream in = NvidiaMaxinePoseEstimator.class.getResourceAsStream(resPath)) {
                if (in != null) {
                    byte[] bundled = in.readAllBytes();
                    boolean needsWrite = !Files.exists(cfgNative) || Files.size(cfgNative) != bundled.length;
                    if (!needsWrite) {
                        byte[] disk = Files.readAllBytes(cfgNative);
                        needsWrite = !Arrays.equals(bundled, disk);
                    }
                    if (needsWrite) {
                        Files.createDirectories(cfgDir);
                        Files.write(cfgNative, bundled);
                    }
                }
            }
            if (Files.exists(cfgNative)) {
                System.load(cfgNative.toAbsolutePath().toString());
                bridgeLoaded = true;
                rescanSdk();
                return;
            }
        } catch (Throwable ignored) {
        }

        try {
            Path localNative = Path.of("natives", "windows", fileName);
            if (Files.exists(localNative)) {
                System.load(localNative.toAbsolutePath().toString());
                bridgeLoaded = true;
                rescanSdk();
                return;
            }
        } catch (Throwable ignored) {
        }

        try {
            System.loadLibrary("bbs_nvar");
            bridgeLoaded = true;
            rescanSdk();
        } catch (Throwable ignored) {
            bridgeLoaded = false;
            sdkAvailable = false;
        }
    }

    private static native String getGpuNameNative();
    private static native String detectSdkPathNative();
    private static native boolean isSdkAvailableNative();
    private static native long initNative(int width, int height);
    private static native boolean processBgrNative(
        long handle,
        byte[] bgrBytes,
        int width,
        int height,
        float[] outKp2d,
        float[] outKp3d,
        float[] outConf,
        float[] outBbox,
        int[] outMeta
    );
    private static native void shutdownNative(long handle);
}
