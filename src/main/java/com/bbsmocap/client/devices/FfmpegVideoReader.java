package com.bbsmocap.client.devices;

import mchorse.bbs_mod.utils.FFMpegUtils;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the videos OpenCV cannot decode with the FFmpeg program that BBS already uses to export videos.
 * Frames come through a pipe in the YUV4MPEG format, whose header gives the size after rotation.
 */
final class FfmpegVideoReader implements VideoReader {

    /** FFmpeg itself is not installed, or not where BBS looks for it. */
    static final class MissingException extends IOException {
        MissingException(IOException cause) {
            super(cause);
        }
    }

    private static final Pattern DURATION = Pattern.compile("Duration: (\\d+):(\\d+):(\\d+(?:\\.\\d+)?)");
    private static final Pattern VIDEO_FPS = Pattern.compile("Stream #.*Video:.* (\\d+(?:\\.\\d+)?) fps");
    private static final double MAX_FPS = 60.0;
    private static final int MAX_SIDE = 16384;

    private final String program;
    private final String path;
    private double fps = 30.0;
    private double durationSec;

    private Process process;
    private InputStream frames;
    private int width;
    private int height;
    private byte[] buffer;
    private Mat yuv;
    private long position;

    static String findProgram() {
        try {
            String found = FFMpegUtils.getFFMPEG();
            return found == null || found.isBlank() ? "ffmpeg" : found;
        } catch (RuntimeException | LinkageError e) {
            return "ffmpeg";
        }
    }

    /** @throws IOException when the file has no readable video */
    FfmpegVideoReader(String program, String path) throws IOException {
        this.program = program;
        // "file:" keeps FFmpeg from reading a name such as "a:b.mp4" as a protocol
        this.path = "file:" + path;
        this.probe();
        try {
            this.start();
        } catch (IOException e) {
            this.close();
            throw e;
        }
    }

    private void probe() throws IOException {
        Process probe;
        try {
            probe = new ProcessBuilder(this.program, "-nostdin", "-hide_banner", "-i", this.path)
                .redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new MissingException(e);
        }
        String info;
        try (InputStream in = probe.getInputStream()) {
            info = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } finally {
            probe.destroy();
        }
        Matcher rate = VIDEO_FPS.matcher(info);
        if (rate.find()) {
            double value = Double.parseDouble(rate.group(1));
            if (value >= 1.0) {
                this.fps = Math.min(MAX_FPS, value);
            }
        }
        Matcher duration = DURATION.matcher(info);
        if (duration.find()) {
            this.durationSec = Integer.parseInt(duration.group(1)) * 3600.0
                + Integer.parseInt(duration.group(2)) * 60.0
                + Double.parseDouble(duration.group(3));
        }
    }

    private void start() throws IOException {
        // A constant rate, because phones record at a variable one and playback counts frames
        String filters = String.format(
            Locale.ROOT, "fps=%.3f,scale=trunc(iw/2)*2:trunc(ih/2)*2:out_color_matrix=bt601:out_range=tv", this.fps
        );
        this.process = new ProcessBuilder(
            this.program, "-nostdin", "-loglevel", "quiet", "-i", this.path,
            "-map", "0:v:0", "-vf", filters, "-pix_fmt", "yuv420p", "-f", "yuv4mpegpipe", "pipe:1"
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        this.frames = new BufferedInputStream(this.process.getInputStream(), 1 << 16);
        this.position = 0L;

        String header = this.readLine();
        if (header == null || !header.startsWith("YUV4MPEG2 ")) {
            throw new IOException("FFmpeg found no readable video");
        }
        int w = 0;
        int h = 0;
        for (String field : header.split(" ")) {
            if (field.startsWith("W")) {
                w = Integer.parseInt(field.substring(1));
            } else if (field.startsWith("H")) {
                h = Integer.parseInt(field.substring(1));
            }
        }
        if (w < 2 || h < 2 || w > MAX_SIDE || h > MAX_SIDE) {
            throw new IOException("Unsupported video size " + w + "x" + h);
        }
        if (w != this.width || h != this.height) {
            this.width = w;
            this.height = h;
            this.buffer = new byte[w * h * 3 / 2];
            if (this.yuv != null) {
                this.yuv.release();
            }
            this.yuv = new Mat(h * 3 / 2, w, CvType.CV_8UC1);
        }
    }

    private String readLine() throws IOException {
        StringBuilder line = new StringBuilder();
        for (int c = this.frames.read(); c != '\n'; c = this.frames.read()) {
            if (c < 0 || line.length() > 1024) {
                return null;
            }
            line.append((char) c);
        }
        return line.toString();
    }

    @Override
    public boolean skip() {
        if (this.frames == null) {
            return false;
        }
        try {
            String header = this.readLine();
            if (header == null || !header.startsWith("FRAME")
                || this.frames.readNBytes(this.buffer, 0, this.buffer.length) < this.buffer.length) {
                return false;
            }
        } catch (IOException e) {
            return false;
        }
        this.position++;
        return true;
    }

    @Override
    public boolean read(Mat frame) {
        if (!this.skip()) {
            return false;
        }
        this.yuv.put(0, 0, this.buffer);
        Imgproc.cvtColor(this.yuv, frame, Imgproc.COLOR_YUV2BGR_I420);
        return true;
    }

    @Override
    public void rewind() {
        this.stopProcess();
        try {
            this.start();
        } catch (IOException e) {
            this.stopProcess();
        }
    }

    @Override
    public double getFps() {
        return this.fps;
    }

    @Override
    public long getFrameCount() {
        return Math.round(this.durationSec * this.fps);
    }

    @Override
    public long getPosition() {
        return this.position;
    }

    private void stopProcess() {
        if (this.process != null) {
            this.process.destroyForcibly();
            this.process = null;
        }
        if (this.frames != null) {
            try {
                this.frames.close();
            } catch (IOException ignored) {}
            this.frames = null;
        }
    }

    @Override
    public void close() {
        this.stopProcess();
        if (this.yuv != null) {
            this.yuv.release();
            this.yuv = null;
        }
    }
}
