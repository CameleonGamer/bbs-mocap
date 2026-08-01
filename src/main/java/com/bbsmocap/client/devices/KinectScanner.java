package com.bbsmocap.client.devices;

import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/**
 * Background USB scanner for Microsoft Kinect (Xbox 360) sensors.
 *
 * Uses libfreenect when available and also detects physical Microsoft Kinect
 * USB hardware (VID_045E) on Windows so the device appears in the selector
 * with actionable power/driver diagnostics when native streaming isn't ready yet.
 */
public class KinectScanner {

    private static final KinectScanner INSTANCE = new KinectScanner();
    private static final long SCAN_INTERVAL_MS = 5000L;

    private Thread scanThread;
    private volatile boolean running;

    private KinectScanner() {}

    public static KinectScanner getInstance() {
        return INSTANCE;
    }

    public synchronized void start() {
        if (this.scanThread != null && this.scanThread.isAlive()) {
            return;
        }
        this.running = true;
        this.scanThread = new Thread(this::scanLoop, "bbsmocap-kinect-scanner");
        this.scanThread.setDaemon(true);
        this.scanThread.start();
    }

    public synchronized void stop() {
        this.running = false;
        if (this.scanThread != null) {
            this.scanThread.interrupt();
            this.scanThread = null;
        }
    }

    private void scanLoop() {
        while (this.running) {
            try {
                this.scanNow();
            } catch (Exception ignored) {
            }

            try {
                Thread.sleep(SCAN_INTERVAL_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    public synchronized void scanNow() {
        boolean nativeReady = this.isKinectNativeReady();
        WindowsKinectUsb usb = nativeReady ? WindowsKinectUsb.NONE : queryWindowsKinectUsb();
        boolean present = nativeReady || usb.anyPresent;

        MocapDeviceManager manager = MocapDeviceManager.getInstance();
        MocapDevice existing = manager.getDevice("kinect_0");
        boolean connected = existing != null && (existing.isConnected() || existing.getStatus() == MocapDevice.DeviceStatus.CONNECTING);

        if (present) {
            KinectMocapDevice dev;
            if (existing instanceof KinectMocapDevice) {
                dev = (KinectMocapDevice) existing;
            } else {
                dev = new KinectMocapDevice();
                manager.registerDevice(dev);
            }
            dev.setUsbDiagnostic(nativeReady ? null : buildDiagnostic(usb));
        } else if (existing != null && !connected) {
            manager.unregisterDevice("kinect_0");
        }
    }

    private boolean isKinectNativeReady() {
        if (!KinectMocapDevice.isLibraryAvailable()) {
            return false;
        }
        try {
            return KinectMocapDevice.checkKinectNative();
        } catch (UnsatisfiedLinkError e) {
            return false;
        }
    }

    private static String buildDiagnostic(WindowsKinectUsb usb) {
        int backendStatus = -1;
        if (KinectMocapDevice.isLibraryAvailable()) {
            try {
                backendStatus = KinectMocapDevice.getBackendStatusNative();
            } catch (UnsatisfiedLinkError ignored) {
            }
        }

        if (usb.motorPresent && !usb.cameraPresent) {
            return "Camera offline: check 12V power / USB";
        }
        if (backendStatus == 2) {
            return "Need Kinect v1.8 Runtime or freenect.dll";
        }
        if (usb.cameraErr == 28 || usb.motorErr == 28 || backendStatus == 1) {
            return "Kinect driver/init error: check USB or SDK v1.8";
        }
        return "Kinect USB present, backend unavailable";
    }

    private static WindowsKinectUsb queryWindowsKinectUsb() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (!os.contains("win")) {
            return WindowsKinectUsb.NONE;
        }

        Process proc = null;
        try {
            String script = "$ProgressPreference = 'SilentlyContinue'\n"
                + "Get-CimInstance Win32_PnPEntity | Where-Object { $_.DeviceID -match 'VID_045E' } | "
                + "ForEach-Object { \"$($_.Present)|$($_.Status)|$($_.ConfigManagerErrorCode)|$($_.DeviceID)\" }";
            String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            proc = new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-EncodedCommand",
                encoded
            ).redirectError(ProcessBuilder.Redirect.DISCARD).start();

            boolean any = false;
            boolean cameraPresent = false;
            boolean motorPresent = false;
            int cameraErr = 0;
            int motorErr = 0;

            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String[] parts = line.trim().split("\\|", 4);
                    if (parts.length < 4 || !"True".equalsIgnoreCase(parts[0])) {
                        continue;
                    }
                    String deviceId = parts[3].toUpperCase();
                    int errCode = 0;
                    try {
                        errCode = Integer.parseInt(parts[2].trim());
                    } catch (NumberFormatException ignored) {
                    }

                    if (deviceId.contains("PID_02AE") || deviceId.contains("PID_02C2") || deviceId.contains("PID_02BF") || deviceId.contains("PID_02C4")) {
                        any = true;
                        cameraPresent = true;
                        cameraErr = errCode;
                    } else if (deviceId.contains("PID_02B0") || deviceId.contains("PID_02BB") || deviceId.contains("PID_02AD")) {
                        any = true;
                        motorPresent = true;
                        if (deviceId.contains("PID_02B0")) {
                            motorErr = errCode;
                        }
                    }
                }
            }
            proc.waitFor(3000L, TimeUnit.MILLISECONDS);
            return any ? new WindowsKinectUsb(true, cameraPresent, motorPresent, cameraErr, motorErr) : WindowsKinectUsb.NONE;
        } catch (Exception ignored) {
            return WindowsKinectUsb.NONE;
        } finally {
            if (proc != null) {
                proc.destroyForcibly();
            }
        }
    }

    private record WindowsKinectUsb(boolean anyPresent, boolean cameraPresent, boolean motorPresent, int cameraErr, int motorErr) {
        static final WindowsKinectUsb NONE = new WindowsKinectUsb(false, false, false, 0, 0);
    }
}
