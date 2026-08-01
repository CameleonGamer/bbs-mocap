package com.bbsmocap.client.devices;

import net.fabricmc.loader.api.FabricLoader;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Microsoft Kinect (Xbox 360) capture device via libfreenect JNI.
 *
 * Streams both RGB (640x480) and Depth (640x480 in mm) simultaneously,
 * exposes Pitch Up / Pitch Down motor controls, LED selection, and dual
 * camera previews with camera swap support.
 */
public class KinectMocapDevice extends VideoCaptureDeviceBase {

    public static final int KINECT_WIDTH = 640;
    public static final int KINECT_HEIGHT = 480;

    private volatile double motorAngle = 0.0;
    private volatile String usbDiagnostic;

    private final Object inferSlotLock = new Object();
    private Mat pendingInferBgr;
    private short[] pendingInferDepth;
    private volatile Thread inferThread;

    private final Object tiltLock = new Object();
    private boolean tiltTaskActive;
    private double targetMotorAngle = 0.0;

    private static final int DEPTH_LUT_MAX_MM = 4501;
    private static final byte[] DEPTH_LUT_RGB = buildDepthLut();
    private static volatile boolean libraryAvailable;

    static {
        loadNativeLibrary();
    }

    private static byte[] buildDepthLut() {
        byte[] lut = new byte[DEPTH_LUT_MAX_MM * 3];
        for (int mm = 400; mm < DEPTH_LUT_MAX_MM; mm++) {
            float t = 1.0f - Math.max(0.0f, Math.min(1.0f, (mm - 500.0f) / 3500.0f));
            lut[mm * 3] = (byte) (int) (Math.min(1.0f, Math.max(0.0f, t * 2.0f - 0.8f)) * 255);
            lut[mm * 3 + 1] = (byte) (int) (Math.sin(t * Math.PI) * 230);
            lut[mm * 3 + 2] = (byte) (int) ((1.0f - t * 0.7f) * 220);
        }
        return lut;
    }

    public KinectMocapDevice() {
        super("kinect_0", "Kinect Xbox 360", DeviceCategory.KINECT_XBOX_360);
        this.config.set("tilt", 0.0f);
        this.config.set("led_mode", 1);
        this.config.set("swap_cameras", false);
        this.config.set("use_depth_3d", true);
    }

    public static boolean isLibraryAvailable() {
        return libraryAvailable;
    }

    public void setUsbDiagnostic(String diagnostic) {
        this.usbDiagnostic = diagnostic;
    }

    public String getUsbDiagnostic() {
        return this.usbDiagnostic;
    }

    @Override
    public boolean hasSecondaryPreview() {
        return true;
    }

    public double getMotorAngle() {
        return this.motorAngle;
    }

    public void pitchUp() {
        this.setMotorAngle(this.motorAngle + 3.0);
    }

    public void pitchDown() {
        this.setMotorAngle(this.motorAngle - 3.0);
    }

    public void setMotorAngle(double angle) {
        double clamped = Math.max(-27.0, Math.min(27.0, angle));
        if (Math.abs(clamped - this.motorAngle) > 0.1) {
            this.motorAngle = clamped;
            this.config.set("tilt", (float) clamped);
            this.invalidateEnvironmentCapture();
            if (this.running) {
                this.dispatchMotorTiltAsync(clamped);
            }
        }
    }

    private void dispatchMotorTiltAsync(double angle) {
        synchronized (this.tiltLock) {
            this.targetMotorAngle = angle;
            if (this.tiltTaskActive) {
                return;
            }
            this.tiltTaskActive = true;
        }
        Thread t = new Thread(() -> {
            while (this.running) {
                double deg;
                synchronized (this.tiltLock) {
                    deg = this.targetMotorAngle;
                }
                setTiltNative(deg);
                synchronized (this.tiltLock) {
                    if (Math.abs(this.targetMotorAngle - deg) < 0.05 || !this.running) {
                        this.tiltTaskActive = false;
                        return;
                    }
                }
            }
            synchronized (this.tiltLock) {
                this.tiltTaskActive = false;
            }
        }, "bbsmocap-kinect-tilt");
        t.setDaemon(true);
        t.start();
    }

    public void setLedMode(int mode) {
        this.config.set("led_mode", mode);
        if (this.running) {
            setLedNative(mode);
        }
    }

    @Override
    public boolean connect() {
        if (this.isConnected()) {
            return true;
        }
        if (!libraryAvailable) {
            String diag = this.usbDiagnostic;
            this.fail(diag != null && !diag.isEmpty()
                ? diag
                : "Kinect native bridge (bbs_freenect) missing");
            return false;
        }

        OpenCVNativeLoader.load();
        this.status = DeviceStatus.CONNECTING;
        this.errorMessage = null;
        this.running = true;

        this.workerThread = new Thread(this::captureLoop, "bbsmocap-kinect");
        this.workerThread.setDaemon(true);
        this.workerThread.start();
        return true;
    }

    @Override
    public void disconnect() {
        this.running = false;
        synchronized (this.inferSlotLock) {
            this.inferSlotLock.notifyAll();
        }
        Thread thread = this.workerThread;
        if (thread != null) {
            try {
                thread.join(2500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        Thread ai = this.inferThread;
        if (ai != null) {
            try {
                ai.join(2500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        synchronized (this.inferSlotLock) {
            if (this.pendingInferBgr != null) {
                this.pendingInferBgr.release();
                this.pendingInferBgr = null;
            }
            this.pendingInferDepth = null;
        }
        this.workerThread = null;
        this.inferThread = null;
        this.closeEstimator();
        this.invalidateEnvironmentCapture();
        this.status = DeviceStatus.DISCONNECTED;
        this.lastPose = null;
    }

    private void captureLoop() {
        if (!initNative()) {
            this.fail(this.buildInitFailureMessage());
            return;
        }

        try {
            setTiltNative(this.motorAngle);
            setLedNative(this.config.getInt("led_mode", 1));

            if (!this.initModels()) {
                return;
            }

            this.status = DeviceStatus.STREAMING;

            // Dedicated AI thread processes freshest captured frame immediately without slowing camera grab/preview
            Thread aiThread = new Thread(this::inferenceLoop, "bbsmocap-kinect-ai");
            aiThread.setDaemon(true);
            this.inferThread = aiThread;
            aiThread.start();

            byte[] rgbBytes = new byte[KINECT_WIDTH * KINECT_HEIGHT * 3];
            short[] depthMm = new short[KINECT_WIDTH * KINECT_HEIGHT];
            byte[] depthPreviewRgba = new byte[PREVIEW_WIDTH * PREVIEW_HEIGHT * 4];

            Mat rgbMat = new Mat(KINECT_HEIGHT, KINECT_WIDTH, CvType.CV_8UC3);
            Mat bgrMat = new Mat(KINECT_HEIGHT, KINECT_WIDTH, CvType.CV_8UC3);

            while (this.running) {
                if (!grabFramesNative(rgbBytes, depthMm)) {
                    try {
                        Thread.sleep(2L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }

                rgbMat.put(0, 0, rgbBytes);
                Imgproc.cvtColor(rgbMat, bgrMat, Imgproc.COLOR_RGB2BGR);

                this.renderDepthPreview(depthMm, depthPreviewRgba);
                this.writeSecondaryPreviewRgba(depthPreviewRgba);

                Mat prepared = this.prepareWorkingFrame(bgrMat);
                boolean ownPrepared = prepared != bgrMat;
                this.writePrimaryPreviewFromBgr(prepared);

                boolean useDepth = this.config.getBoolean("use_depth_3d", true);
                short[] depthArg = useDepth ? depthMm : null;

                if (this.calibration.isCapturing() || !this.environmentCaptured) {
                    this.processPreparedFrame(prepared, depthArg, KINECT_WIDTH, KINECT_HEIGHT, true);
                    if (ownPrepared) {
                        prepared.release();
                    }
                } else {
                    Mat handoffMat = ownPrepared ? prepared : prepared.clone();
                    short[] handoffDepth = depthArg != null ? java.util.Arrays.copyOf(depthArg, depthArg.length) : null;
                    synchronized (this.inferSlotLock) {
                        if (this.pendingInferBgr != null) {
                            this.pendingInferBgr.release();
                        }
                        this.pendingInferBgr = handoffMat;
                        this.pendingInferDepth = handoffDepth;
                        this.inferSlotLock.notifyAll();
                    }
                }
            }

            rgbMat.release();
            bgrMat.release();
        } catch (Exception e) {
            e.printStackTrace();
            this.fail(e.getMessage());
        } finally {
            synchronized (this.inferSlotLock) {
                this.inferSlotLock.notifyAll();
            }
            shutdownNative();
            if (this.running) {
                this.running = false;
                this.status = DeviceStatus.ERROR;
            }
        }
    }

    private void inferenceLoop() {
        while (this.running) {
            Mat frame;
            short[] depth;
            synchronized (this.inferSlotLock) {
                while (this.running && this.pendingInferBgr == null) {
                    try {
                        this.inferSlotLock.wait(50L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                if (!this.running) {
                    return;
                }
                frame = this.pendingInferBgr;
                depth = this.pendingInferDepth;
                this.pendingInferBgr = null;
                this.pendingInferDepth = null;
            }
            if (frame != null) {
                try {
                    this.processPreparedFrame(frame, depth, KINECT_WIDTH, KINECT_HEIGHT, true);
                } finally {
                    frame.release();
                }
            }
        }
    }

    private void renderDepthPreview(short[] depthMm, byte[] rgbaOut) {
        int pw = PREVIEW_WIDTH;
        int ph = PREVIEW_HEIGHT;

        for (int py = 0; py < ph; py++) {
            int sy = py * KINECT_HEIGHT / ph;
            for (int px = 0; px < pw; px++) {
                int sx = px * KINECT_WIDTH / pw;
                int mm = depthMm[sy * KINECT_WIDTH + sx] & 0xFFFF;
                int dst = (py * pw + px) * 4;

                if (mm < 400 || mm >= DEPTH_LUT_MAX_MM) {
                    rgbaOut[dst] = 16;
                    rgbaOut[dst + 1] = 20;
                    rgbaOut[dst + 2] = 28;
                    rgbaOut[dst + 3] = (byte) 255;
                    continue;
                }

                int lutIdx = mm * 3;
                rgbaOut[dst] = DEPTH_LUT_RGB[lutIdx];
                rgbaOut[dst + 1] = DEPTH_LUT_RGB[lutIdx + 1];
                rgbaOut[dst + 2] = DEPTH_LUT_RGB[lutIdx + 2];
                rgbaOut[dst + 3] = (byte) 255;
            }
        }
    }

    private String buildInitFailureMessage() {
        String diag = this.usbDiagnostic;
        if (diag != null && !diag.isEmpty()) {
            return diag;
        }
        if (libraryAvailable) {
            try {
                int status = getBackendStatusNative();
                if (status == 2) {
                    return "Need Kinect v1.8 Runtime or freenect.dll";
                }
                if (status == 1) {
                    return "Kinect not opened: check USB / driver";
                }
            } catch (UnsatisfiedLinkError ignored) {
            }
        }
        return "Failed to initialize Kinect Xbox 360";
    }

    private static void loadNativeLibrary() {
        String os = System.getProperty("os.name", "").toLowerCase();
        String osDir;
        String fileName;
        if (os.contains("win")) {
            osDir = "windows";
            fileName = "bbs_freenect.dll";
        } else if (os.contains("mac")) {
            osDir = "macos";
            fileName = "libbbs_freenect.dylib";
        } else {
            osDir = "linux";
            fileName = "libbbs_freenect.so";
        }

        // 1. Check / refresh into config/bbsmocap/natives/<os>/ from bundled mod resource
        try {
            Path configRoot;
            try {
                configRoot = FabricLoader.getInstance().getConfigDir();
            } catch (Throwable t) {
                configRoot = Path.of("config");
            }
            Path cfgDir = configRoot.resolve("bbsmocap").resolve("natives").resolve(osDir);
            Path cfgNative = cfgDir.resolve(fileName);
            String resPath = "/assets/bbsmocap/natives/" + osDir + "/" + fileName;
            try (InputStream in = KinectMocapDevice.class.getResourceAsStream(resPath)) {
                if (in != null) {
                    byte[] bundled = in.readAllBytes();
                    boolean needsWrite = !Files.exists(cfgNative) || Files.size(cfgNative) != bundled.length;
                    if (!needsWrite) {
                        byte[] disk = Files.readAllBytes(cfgNative);
                        needsWrite = !java.util.Arrays.equals(bundled, disk);
                    }
                    if (needsWrite) {
                        Files.createDirectories(cfgDir);
                        Files.write(cfgNative, bundled);
                    }
                }
            }
            if (Files.exists(cfgNative)) {
                System.load(cfgNative.toAbsolutePath().toString());
                libraryAvailable = true;
                return;
            }
        } catch (Throwable ignored) {
        }

        // 2. Check run/natives/<os>/
        try {
            Path localNative = Path.of("natives", osDir, fileName);
            if (Files.exists(localNative)) {
                System.load(localNative.toAbsolutePath().toString());
                libraryAvailable = true;
                return;
            }
        } catch (Throwable ignored) {
        }

        // 3. Fallback to system library path
        try {
            System.loadLibrary("bbs_freenect");
            libraryAvailable = true;
        } catch (UnsatisfiedLinkError e) {
            try {
                System.loadLibrary("freenect");
                libraryAvailable = true;
            } catch (UnsatisfiedLinkError ignored) {
                libraryAvailable = false;
            }
        }
    }

    private static native boolean initNative();
    private static native void shutdownNative();
    private static native boolean grabFramesNative(byte[] rgbOut, short[] depthMmOut);
    private static native void setTiltNative(double angle);
    private static native void setLedNative(int mode);
    static native int getBackendStatusNative();
    static native boolean checkKinectNative();
}
