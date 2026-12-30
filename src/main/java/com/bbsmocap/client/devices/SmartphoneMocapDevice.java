package com.bbsmocap.client.devices;

import com.bbsmocap.client.network.SmartphoneLanServer;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.imgcodecs.Imgcodecs;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Smartphone LAN camera device connected over local HTTPS/WSS.
 *
 * Automatically registered when a smartphone joins the LAN server and unregistered
 * when it disconnects. Supports remote control of zoom, lens switching,
 * front/rear camera selection, torch, resolution, and exposure.
 */
public class SmartphoneMocapDevice extends VideoCaptureDeviceBase {

    private final SmartphoneLanServer.ClientSession session;
    private final BlockingQueue<byte[]> incomingJpegs = new LinkedBlockingQueue<>(2);

    public SmartphoneMocapDevice(String id, String label, SmartphoneLanServer.ClientSession session) {
        super(id, label, DeviceCategory.SMARTPHONE_LAN);
        this.session = session;
        this.config.set("zoom", 1.0f);
        this.config.set("zoom_min", 1.0f);
        this.config.set("zoom_max", 4.0f);
        this.config.set("camera_facing", "environment");
        this.config.set("lens_index", 0);
        this.config.set("resolution", "640x480");
        this.config.set("torch", false);
        this.config.set("exposure", 0.0f);
    }

    public void updateReportedCapabilities(
        String deviceLabel,
        List<String> lensIds,
        List<String> lensLabels,
        float zoomMin,
        float zoomMax,
        float currentZoom,
        String facing,
        boolean torchSupported
    ) {
        if (deviceLabel != null && !deviceLabel.isEmpty()) {
            this.deviceName = "Smartphone (" + deviceLabel + ")";
        }
        this.config.set("lens_ids", lensIds);
        this.config.set("lens_labels", lensLabels);
        this.config.set("zoom_min", zoomMin);
        this.config.set("zoom_max", zoomMax);
        this.config.set("zoom", currentZoom);
        if (facing != null) {
            this.config.set("camera_facing", facing);
        }
        this.config.set("torch_supported", torchSupported);
    }

    public void pushIncomingJpeg(byte[] jpegBytes) {
        if (!this.running || jpegBytes == null || jpegBytes.length == 0) {
            return;
        }
        // Keep only the freshest frame to minimize latency
        while (this.incomingJpegs.remainingCapacity() == 0) {
            this.incomingJpegs.poll();
        }
        this.incomingJpegs.offer(jpegBytes);
    }

    public void setZoom(float zoom) {
        float min = this.config.getFloat("zoom_min", 1.0f);
        float max = this.config.getFloat("zoom_max", 4.0f);
        float clamped = Math.max(min, Math.min(max, zoom));
        this.config.set("zoom", clamped);
        this.session.sendCommand("{\"cmd\":\"setZoom\",\"value\":" + clamped + "}");
    }

    public void cycleLens() {
        List<String> lensIds = this.config.getStringList("lens_ids");
        if (lensIds.isEmpty()) {
            return;
        }
        int next = (this.config.getInt("lens_index", 0) + 1) % lensIds.size();
        this.config.set("lens_index", next);
        this.invalidateEnvironmentCapture();
        String id = lensIds.get(next);
        this.session.sendCommand("{\"cmd\":\"setLens\",\"deviceId\":\"" + escapeJson(id) + "\"}");
    }

    public String getCurrentLensLabel() {
        List<String> labels = this.config.getStringList("lens_labels");
        int idx = this.config.getInt("lens_index", 0);
        if (labels.isEmpty()) {
            return "Default Lens";
        }
        return labels.get(Math.max(0, Math.min(idx, labels.size() - 1)));
    }

    public void toggleFrontRear() {
        String current = this.config.getString("camera_facing", "environment");
        String next = "user".equals(current) ? "environment" : "user";
        this.config.set("camera_facing", next);
        this.invalidateEnvironmentCapture();
        this.session.sendCommand("{\"cmd\":\"setFacing\",\"facing\":\"" + next + "\"}");
    }

    public void setResolution(String res) {
        this.config.set("resolution", res);
        this.invalidateEnvironmentCapture();
        int w = 640;
        int h = 480;
        if ("1920x1080".equals(res)) {
            w = 1920;
            h = 1080;
        } else if ("1280x720".equals(res)) {
            w = 1280;
            h = 720;
        }
        this.session.sendCommand("{\"cmd\":\"setResolution\",\"width\":" + w + ",\"height\":" + h + "}");
    }

    public void toggleTorch() {
        boolean next = !this.config.getBoolean("torch", false);
        this.config.set("torch", next);
        this.session.sendCommand("{\"cmd\":\"setTorch\",\"enabled\":" + next + "}");
    }

    public void setExposure(float val) {
        this.config.set("exposure", val);
        this.session.sendCommand("{\"cmd\":\"setExposure\",\"value\":" + val + "}");
    }

    public void setRemoteFps(int fps) {
        this.config.set("capture_fps", fps);
        this.session.sendCommand("{\"cmd\":\"setFps\",\"fps\":" + fps + "}");
    }

    @Override
    public boolean connect() {
        if (this.isConnected()) {
            return true;
        }
        OpenCVNativeLoader.load();
        this.status = DeviceStatus.CONNECTING;
        this.errorMessage = null;
        this.running = true;

        this.workerThread = new Thread(this::processingLoop, "bbsmocap-phone-" + this.deviceId);
        this.workerThread.setDaemon(true);
        this.workerThread.start();
        this.session.sendCommand("{\"cmd\":\"startStream\"}");
        return true;
    }

    @Override
    public void disconnect() {
        this.running = false;
        this.session.sendCommand("{\"cmd\":\"stopStream\"}");
        Thread thread = this.workerThread;
        if (thread != null) {
            try {
                thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        this.workerThread = null;
        this.incomingJpegs.clear();
        this.closeEstimator();
        this.invalidateEnvironmentCapture();
        this.status = DeviceStatus.DISCONNECTED;
        this.lastPose = null;
    }

    private void processingLoop() {
        if (!this.initModels()) {
            return;
        }

        this.status = DeviceStatus.STREAMING;

        while (this.running) {
            try {
                byte[] jpeg = this.incomingJpegs.poll(100, TimeUnit.MILLISECONDS);
                if (jpeg == null) {
                    continue;
                }

                MatOfByte encoded = new MatOfByte(jpeg);
                Mat decoded = Imgcodecs.imdecode(encoded, Imgcodecs.IMREAD_COLOR);
                encoded.release();

                if (decoded != null && !decoded.empty()) {
                    this.processFrame(decoded, null, 0, 0);
                    decoded.release();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
