package com.bbsmocap.client.devices;

import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/**
 * Detects webcams in the background and registers/unregisters them in the
 * device manager, so that the Mocap Setup menu always lists the cameras
 * actually plugged in.
 */
public class WebcamScanner {

    private static final int MAX_INDEX = 5;
    private static final long INTERVAL = 4000;

    private static WebcamScanner instance;

    private volatile Thread thread;
    private volatile boolean running;

    public static synchronized WebcamScanner getInstance() {
        if (instance == null) {
            instance = new WebcamScanner();
        }
        return instance;
    }

    public synchronized void start() {
        if (this.thread != null && this.thread.isAlive()) {
            return;
        }

        OpenCVNativeLoader.load();

        this.running = true;
        this.thread = new Thread(this::loop, "bbsmocap-webcam-scanner");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    public void stop() {
        this.running = false;
    }

    private void loop() {
        while (this.running) {
            try {
                this.scan();
            } catch (Exception ignored) {
            }

            try {
                Thread.sleep(INTERVAL);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void scan() {
        MocapDeviceManager manager = MocapDeviceManager.getInstance();

        for (int i = 0; i < MAX_INDEX; i++) {
            String id = "webcam_" + i;
            MocapDevice existing = manager.getDevice(id);

            boolean connected = existing != null && existing.isConnected();
            boolean present = connected || isCameraPresent(i);

            if (present && existing == null) {
                manager.registerDevice(new WebcamMocapDevice(i));
            } else if (!present && existing != null && !connected) {
                manager.unregisterDevice(id);
            }
        }
    }

    private static boolean isCameraPresent(int index) {
        VideoCapture capture = new VideoCapture(index, Videoio.CAP_DSHOW);
        if (!capture.isOpened()) {
            capture.release();
            capture = new VideoCapture(index, Videoio.CAP_MSMF);
        }
        if (!capture.isOpened()) {
            capture.release();
            capture = new VideoCapture(index);
        }

        boolean opened = capture.isOpened();
        capture.release();
        return opened;
    }
}
