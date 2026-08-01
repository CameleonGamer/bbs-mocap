package com.bbsmocap.client.devices;

import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Downloads the YOLOv8n-pose ONNX model used for pose estimation.
 *
 * The model is downloaded once from the official Ultralytics releases and
 * cached in the config folder.
 */
public class ModelDownloader {

    public static final String MODEL_URL = "https://github.com/ultralytics/assets/releases/download/v8.4.0/yolov8n-pose.onnx";
    public static final String MODEL_FILE = "yolov8n-pose.onnx";

    public static Path getModelPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("bbsmocap").resolve("models").resolve(MODEL_FILE);
    }

    public static boolean isModelPresent() {
        return Files.exists(getModelPath());
    }

    public static boolean download(ProgressListener listener) throws Exception {
        Path target = getModelPath();
        Path tmp = target.resolveSibling(MODEL_FILE + ".tmp");

        Files.createDirectories(target.getParent());

        HttpURLConnection connection = (HttpURLConnection) new URL(MODEL_URL).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "BBSMocap/1.0");

        int code = connection.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK) {
            throw new Exception("Model download failed: HTTP " + code);
        }

        long total = connection.getContentLengthLong();
        long downloaded = 0;

        try (InputStream in = connection.getInputStream(); OutputStream out = Files.newOutputStream(tmp)) {
            byte[] buffer = new byte[65536];
            int read;

            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                downloaded += read;

                if (listener != null && total > 0) {
                    listener.onProgress((float) downloaded / (float) total);
                }
            }
        }

        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);

        return true;
    }

    public interface ProgressListener {
        void onProgress(float progress);
    }
}
