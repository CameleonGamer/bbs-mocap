package com.bbsmocap.client.devices;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Downloads the two-stage MediaPipe BlazePose 3D ONNX models from OpenCV Zoo
 * on first use and caches them in config/bbsmocap/models/.
 */
public class ModelDownloader {

    public static final String DETECTOR_URL =
        "https://huggingface.co/opencv/person_detection_mediapipe/resolve/main/person_detection_mediapipe_2023mar.onnx";
    public static final String DETECTOR_FILE = "person_detection_mediapipe_2023mar.onnx";

    public static final String POSE_URL =
        "https://huggingface.co/opencv/pose_estimation_mediapipe/resolve/main/pose_estimation_mediapipe_2023mar.onnx";
    public static final String POSE_FILE = "pose_estimation_mediapipe_2023mar.onnx";

    public static final String POSE_FULL_URL =
        "https://huggingface.co/unity/inference-engine-blaze-pose/resolve/main/models/pose_landmarks_detector_full.onnx";
    public static final String POSE_FULL_FILE = "pose_landmarks_detector_full.onnx";

    public static final String POSE_HEAVY_URL =
        "https://huggingface.co/unity/inference-engine-blaze-pose/resolve/main/models/pose_landmarks_detector_heavy.onnx";
    public static final String POSE_HEAVY_FILE = "pose_landmarks_detector_heavy.onnx";

    public static Path getModelsDir() {
        Path configRoot = null;
        try {
            configRoot = FabricLoader.getInstance().getConfigDir();
        } catch (Throwable ignored) {
        }
        if (configRoot == null) {
            configRoot = Path.of("config");
        }
        return configRoot.resolve("bbsmocap").resolve("models");
    }

    public static String normalizePoseTier(String tier) {
        if (tier == null) {
            return "full";
        }
        return switch (tier.toLowerCase()) {
            case "lite", "blazepose_lite" -> "lite";
            case "heavy", "blazepose_heavy" -> "heavy";
            default -> "full";
        };
    }

    public static String getPoseModelUrl(String tier) {
        return switch (normalizePoseTier(tier)) {
            case "lite" -> POSE_URL;
            case "heavy" -> POSE_HEAVY_URL;
            default -> POSE_FULL_URL;
        };
    }

    public static Path getDetectorModelPath() {
        return getModelsDir().resolve(DETECTOR_FILE);
    }

    public static Path getPoseModelPath() {
        return getPoseModelPath("full");
    }

    public static Path getPoseModelPath(String tier) {
        String file = switch (normalizePoseTier(tier)) {
            case "lite" -> POSE_FILE;
            case "heavy" -> POSE_HEAVY_FILE;
            default -> POSE_FULL_FILE;
        };
        return getModelsDir().resolve(file);
    }

    public static boolean areModelsPresent() {
        return areModelsPresent("full");
    }

    public static boolean areModelsPresent(String tier) {
        return Files.exists(getDetectorModelPath()) && Files.exists(getPoseModelPath(tier));
    }

    public static boolean ensureModelsDownloaded(ProgressListener listener) throws Exception {
        return ensureModelsDownloaded("full", listener);
    }

    /** Synchronized: two devices connecting at once must not write the same temporary file. */
    public static synchronized boolean ensureModelsDownloaded(String tier, ProgressListener listener) throws Exception {
        String normTier = normalizePoseTier(tier);
        Path posePath = getPoseModelPath(normTier);
        if (Files.exists(getDetectorModelPath()) && Files.exists(posePath)) {
            if (listener != null) {
                listener.onProgress(1.0f);
            }
            return true;
        }

        boolean needDet = !Files.exists(getDetectorModelPath());
        boolean needPose = !Files.exists(posePath);

        if (needDet) {
            downloadFile(DETECTOR_URL, getDetectorModelPath(), (p) -> {
                if (listener != null) {
                    listener.onProgress(needPose ? p * 0.35f : p);
                }
            });
        }

        if (needPose) {
            downloadFile(getPoseModelUrl(normTier), posePath, (p) -> {
                if (listener != null) {
                    listener.onProgress(needDet ? (0.35f + p * 0.65f) : p);
                }
            });
        }

        if (listener != null) {
            listener.onProgress(1.0f);
        }
        return true;
    }

    private static void downloadFile(String urlString, Path target, ProgressListener listener) throws Exception {
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        Files.createDirectories(target.getParent());

        HttpURLConnection connection = openFollowingRedirects(urlString, 5);
        long total = connection.getContentLengthLong();
        long downloaded = 0L;

        try (InputStream in = connection.getInputStream(); OutputStream out = Files.newOutputStream(tmp)) {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                downloaded += read;
                if (listener != null && total > 0L) {
                    listener.onProgress(Math.min(1.0f, (float) downloaded / (float) total));
                }
            }
            if (total > 0L && downloaded != total) {
                throw new IOException("Truncated model download (" + downloaded + "/" + total + "): " + urlString);
            }
        } catch (Exception e) {
            Files.deleteIfExists(tmp);
            throw e;
        } finally {
            connection.disconnect();
        }

        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static HttpURLConnection openFollowingRedirects(String urlString, int maxRedirects) throws Exception {
        String current = urlString;
        for (int i = 0; i <= maxRedirects; i++) {
            HttpURLConnection conn = (HttpURLConnection) URI.create(current).toURL().openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "BBSMocap/2.0");

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_TEMP
                || code == HttpURLConnection.HTTP_MOVED_PERM
                || code == HttpURLConnection.HTTP_SEE_OTHER
                || code == 307
                || code == 308)
            {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null) {
                    throw new Exception("Redirect without Location header for " + current);
                }
                String next = URI.create(current).resolve(location).toString();
                if (current.startsWith("https:") && !next.startsWith("https:")) {
                    throw new IOException("Refusing insecure model redirect to " + next);
                }
                current = next;
                continue;
            }
            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect();
                throw new Exception("Model download failed (" + code + "): " + current);
            }
            return conn;
        }
        throw new Exception("Too many redirects downloading " + urlString);
    }

    public interface ProgressListener {
        void onProgress(float progress);
    }
}
