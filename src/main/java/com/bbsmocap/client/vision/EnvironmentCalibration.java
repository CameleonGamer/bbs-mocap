package com.bbsmocap.client.vision;

import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/**
 * Session-only environment (background) calibration and foreground extraction.
 *
 * Captures N static frames without the user present, builds an averaged RGB
 * background reference (plus optional Kinect depth reference in millimeters),
 * and produces a clean foreground mask to suppress static background clutter
 * before 3D pose inference. Never persisted to disk so calibration resets
 * cleanly on every BBS restart as specified.
 */
public class EnvironmentCalibration {

    private static final int REQUIRED_SAMPLES = 12;
    private static final double RGB_DIFF_THRESHOLD = 16.0;
    private static final int DEPTH_DIFF_MM = 120;

    private final Object lock = new Object();

    private volatile boolean capturing;
    private volatile boolean captured;
    private int sampleCount;
    private int width;
    private int height;

    private Mat accumulatorRgb;
    private Mat backgroundBlurred;
    private float[] backgroundDepthMm;
    private int[] depthSampleCounts;
    private final FloorDetector floorDetector = new FloorDetector();

    private volatile float progress;

    public FloorDetector getFloorDetector() {
        return this.floorDetector;
    }

    public boolean isCaptured() {
        return this.captured;
    }

    public boolean isCapturing() {
        return this.capturing;
    }

    public float getProgress() {
        return this.progress;
    }

    public void beginCapture() {
        synchronized (this.lock) {
            this.releaseMats();
            this.floorDetector.reset();
            this.captured = false;
            this.capturing = true;
            this.sampleCount = 0;
            this.progress = 0.0f;
            this.width = 0;
            this.height = 0;
        }
    }

    public void reset() {
        synchronized (this.lock) {
            this.capturing = false;
            this.captured = false;
            this.sampleCount = 0;
            this.progress = 0.0f;
            this.floorDetector.reset();
            this.releaseMats();
        }
    }

    /**
     * Feeds a static frame while calibration is running.
     *
     * @return true once all samples have been gathered and the background model is ready
     */
    public boolean feedCalibrationFrame(Mat bgrFrame, short[] depthMm) {
        synchronized (this.lock) {
            if (!this.capturing || bgrFrame == null || bgrFrame.empty()) {
                return false;
            }

            int w = bgrFrame.cols();
            int h = bgrFrame.rows();
            Mat blurred = new Mat();
            Imgproc.GaussianBlur(bgrFrame, blurred, new Size(7, 7), 0);

            if (this.accumulatorRgb == null || this.width != w || this.height != h) {
                this.releaseMats();
                // Samples of another size are gone: averaging must restart with them
                this.sampleCount = 0;
                this.width = w;
                this.height = h;
                this.accumulatorRgb = Mat.zeros(h, w, CvType.CV_32FC3);
                if (depthMm != null && depthMm.length == w * h) {
                    this.backgroundDepthMm = new float[w * h];
                    this.depthSampleCounts = new int[w * h];
                }
            }

            Mat floatFrame = new Mat();
            blurred.convertTo(floatFrame, CvType.CV_32FC3);
            Core.add(this.accumulatorRgb, floatFrame, this.accumulatorRgb);
            floatFrame.release();
            blurred.release();

            if (depthMm != null && this.backgroundDepthMm != null && depthMm.length == this.backgroundDepthMm.length) {
                for (int i = 0; i < depthMm.length; i++) {
                    int d = depthMm[i] & 0xFFFF;
                    if (d > 300 && d < 6000) {
                        this.backgroundDepthMm[i] += d;
                        this.depthSampleCounts[i]++;
                    }
                }
            }

            this.sampleCount++;
            this.progress = Math.min(1.0f, (float) this.sampleCount / REQUIRED_SAMPLES);

            if (this.sampleCount >= REQUIRED_SAMPLES) {
                Mat avg = new Mat();
                this.accumulatorRgb.convertTo(avg, CvType.CV_8UC3, 1.0 / this.sampleCount);
                this.backgroundBlurred = avg;

                this.accumulatorRgb.release();
                this.accumulatorRgb = null;

                if (this.backgroundDepthMm != null && this.depthSampleCounts != null) {
                    for (int i = 0; i < this.backgroundDepthMm.length; i++) {
                        int count = this.depthSampleCounts[i];
                        this.backgroundDepthMm[i] = count > 0 ? this.backgroundDepthMm[i] / count : 0.0f;
                    }
                    this.floorDetector.fitFromDepthCloud(this.backgroundDepthMm, this.width, this.height);
                }

                this.capturing = false;
                this.captured = true;
                this.progress = 1.0f;
                return true;
            }
            return false;
        }
    }

    /**
     * Builds a binary foreground mask (255 = subject moving/closer than captured
     * background) without mutating or darkening the natural camera image.
     */
    public void computeForegroundMask(Mat bgrFrame, short[] depthMm, Mat outForegroundMask) {
        if (outForegroundMask == null || bgrFrame == null || bgrFrame.empty()) {
            return;
        }
        synchronized (this.lock) {
            if (!this.captured || this.backgroundBlurred == null
                || bgrFrame.cols() != this.width || bgrFrame.rows() != this.height)
            {
                Mat ones = new Mat(bgrFrame.rows(), bgrFrame.cols(), CvType.CV_8UC1, new Scalar(255));
                ones.copyTo(outForegroundMask);
                ones.release();
                return;
            }

            Mat liveBlur = new Mat();
            Imgproc.GaussianBlur(bgrFrame, liveBlur, new Size(7, 7), 0);

            Mat diff = new Mat();
            Core.absdiff(liveBlur, this.backgroundBlurred, diff);
            liveBlur.release();

            Mat grayDiff = new Mat();
            Imgproc.cvtColor(diff, grayDiff, Imgproc.COLOR_BGR2GRAY);
            diff.release();

            Mat mask = new Mat();
            Imgproc.threshold(grayDiff, mask, RGB_DIFF_THRESHOLD, 255, Imgproc.THRESH_BINARY);
            grayDiff.release();

            // Fuse depth foreground when Kinect depth stream is present
            if (depthMm != null && this.backgroundDepthMm != null && depthMm.length == this.width * this.height) {
                byte[] maskBytes = new byte[depthMm.length];
                mask.get(0, 0, maskBytes);
                for (int i = 0; i < depthMm.length; i++) {
                    int liveD = depthMm[i] & 0xFFFF;
                    float bgD = this.backgroundDepthMm[i];
                    if (liveD > 300 && liveD < 4800) {
                        if (bgD <= 1.0f || (bgD - liveD) > DEPTH_DIFF_MM) {
                            maskBytes[i] = (byte) 255;
                        }
                    }
                }
                mask.put(0, 0, maskBytes);
            }

            Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(9, 9));
            Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel);
            Imgproc.dilate(mask, mask, kernel, new org.opencv.core.Point(-1, -1), 2);
            kernel.release();

            mask.copyTo(outForegroundMask);
            mask.release();
        }
    }

    /**
     * Legacy helper that returns an unmodified copy of bgrFrame alongside the mask.
     */
    public Mat extractForegroundFrame(Mat bgrFrame, short[] depthMm, Mat outForegroundMask) {
        this.computeForegroundMask(bgrFrame, depthMm, outForegroundMask);
        return bgrFrame.clone();
    }

    /**
     * Checks what fraction of pixels inside a normalized box belong to foreground.
     */
    public float computeForegroundRatio(Mat fgMask, float minX, float minY, float maxX, float maxY) {
        if (!this.captured || fgMask == null || fgMask.empty()) {
            return 1.0f;
        }
        int w = fgMask.cols();
        int h = fgMask.rows();
        int x1 = Math.max(0, Math.min(w - 1, Math.round(minX * w)));
        int y1 = Math.max(0, Math.min(h - 1, Math.round(minY * h)));
        int x2 = Math.max(x1 + 1, Math.min(w, Math.round(maxX * w)));
        int y2 = Math.max(y1 + 1, Math.min(h, Math.round(maxY * h)));

        Mat sub = fgMask.submat(y1, y2, x1, x2);
        int nonZero = Core.countNonZero(sub);
        sub.release();
        return (float) nonZero / (float) ((x2 - x1) * (y2 - y1));
    }

    private void releaseMats() {
        if (this.accumulatorRgb != null) {
            this.accumulatorRgb.release();
            this.accumulatorRgb = null;
        }
        if (this.backgroundBlurred != null) {
            this.backgroundBlurred.release();
            this.backgroundBlurred = null;
        }
        this.backgroundDepthMm = null;
        this.depthSampleCounts = null;
    }
}
