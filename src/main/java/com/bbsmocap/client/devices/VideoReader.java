package com.bbsmocap.client.devices;

import org.opencv.core.Mat;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;

/** Reads the frames of a video file in order, as BGR images. */
interface VideoReader extends AutoCloseable {

    /** Reads the next frame, or returns false at the end of the video. */
    boolean read(Mat frame);

    /** Skips the next frame, or returns false at the end of the video. */
    boolean skip();

    /** Goes back to the first frame. */
    void rewind();

    double getFps();

    /** Number of frames, or 0 when unknown. */
    long getFrameCount();

    /** Number of frames already read or skipped. */
    long getPosition();

    @Override
    void close();

    /** Reader of the bundled OpenCV: the decoders of Windows and macOS, but only MJPEG .avi files on Linux. */
    final class OpenCv implements VideoReader {

        private final VideoCapture capture;

        private OpenCv(VideoCapture capture) {
            this.capture = capture;
        }

        /** Returns null when OpenCV cannot read this file. */
        static VideoReader open(String path) {
            VideoCapture capture = new VideoCapture(path);
            if (!capture.isOpened()) {
                capture.release();
                return null;
            }
            return new OpenCv(capture);
        }

        @Override
        public boolean read(Mat frame) {
            return this.capture.read(frame) && !frame.empty();
        }

        @Override
        public boolean skip() {
            return this.capture.grab();
        }

        @Override
        public void rewind() {
            this.capture.set(Videoio.CAP_PROP_POS_FRAMES, 0.0);
        }

        @Override
        public double getFps() {
            return this.capture.get(Videoio.CAP_PROP_FPS);
        }

        @Override
        public long getFrameCount() {
            return Math.max(0L, Math.round(this.capture.get(Videoio.CAP_PROP_FRAME_COUNT)));
        }

        @Override
        public long getPosition() {
            return Math.max(0L, Math.round(this.capture.get(Videoio.CAP_PROP_POS_FRAMES)));
        }

        @Override
        public void close() {
            this.capture.release();
        }
    }
}
