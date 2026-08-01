package com.bbsmocap.client.devices;

import com.bbsmocap.common.devices.MocapDeviceManager;

/**
 * Scanner for Microsoft Kinect devices.
 *
 * Detects connected Kinect sensors and registers them with the
 * device manager. Uses libfreenect for cross-platform support.
 */
public class KinectScanner {

    private static final KinectScanner INSTANCE = new KinectScanner();

    private static final long SCAN_INTERVAL = 5000;

    private Thread scanThread;
    private volatile boolean running = false;
    private volatile boolean kinectRegistered = false;

    private KinectScanner() {
    }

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
            try {
                this.scanThread.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            this.scanThread = null;
        }
    }

    private void scanLoop() {
        while (this.running) {
            try {
                Thread.sleep(SCAN_INTERVAL);
            } catch (InterruptedException e) {
                break;
            }

            boolean kinectPresent = isKinectPresent();

            if (kinectPresent && !this.kinectRegistered) {
                MocapDeviceManager.getInstance().registerDevice(new KinectMocapDevice());
                this.kinectRegistered = true;
                System.out.println("[bbsmocap] Kinect detected and registered");
            } else if (!kinectPresent && this.kinectRegistered) {
                MocapDeviceManager.getInstance().unregisterDevice("kinect_0");
                this.kinectRegistered = false;
                System.out.println("[bbsmocap] Kinect disconnected");
            }
        }
    }

    private boolean isKinectPresent() {
        if (!KinectMocapDevice.isLibraryAvailable()) {
            return false;
        }

        return checkKinectNative();
    }

    private static native boolean checkKinectNative();
}
