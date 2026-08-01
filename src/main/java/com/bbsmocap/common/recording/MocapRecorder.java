package com.bbsmocap.common.recording;

import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.data.DataParser;
import mchorse.bbs_mod.data.DataStringifier;
import mchorse.bbs_mod.data.types.BaseType;
import mchorse.bbs_mod.data.types.ListType;
import mchorse.bbs_mod.data.types.MapType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Records motion capture data frames from devices.
 *
 * The recorder listens to the device manager and accumulates every
 * received pose into a buffer while recording is active. Recordings
 * can be saved to and loaded from JSON files.
 */
public class MocapRecorder implements MocapDeviceManager.DeviceListener {

    private static final int FORMAT_VERSION = 1;

    private final MocapDeviceManager manager;
    private final List<MocapPose> frames;
    private boolean recording;

    public MocapRecorder(MocapDeviceManager manager) {
        this.manager = manager;
        this.frames = new ArrayList<>();
        this.recording = false;

        this.manager.addListener(this);
    }

    public boolean isRecording() {
        return this.recording;
    }

    public int getFrameCount() {
        return this.frames.size();
    }

    public List<MocapPose> getFrames() {
        return this.frames;
    }

    public void start() {
        this.frames.clear();
        this.recording = true;
    }

    public void stop() {
        this.recording = false;
    }

    public MocapPose getLastFrame() {
        if (this.frames.isEmpty()) {
            return null;
        }

        return this.frames.get(this.frames.size() - 1);
    }

    public boolean save(Path file) {
        MapType root = new MapType();
        root.putInt("Version", FORMAT_VERSION);

        ListType framesList = new ListType();
        for (MocapPose pose : this.frames) {
            framesList.add(pose.toData());
        }
        root.put("Frames", framesList);

        DataStringifier stringifier = new DataStringifier();
        stringifier.jsonLike();

        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.write(file, stringifier.toString(root).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    public boolean load(Path file) {
        try {
            if (!Files.exists(file)) {
                return false;
            }

            BaseType data = DataParser.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (data == null || !data.isMap()) {
                return false;
            }

            MapType root = data.asMap();
            if (root.getInt("Version", 0) != FORMAT_VERSION) {
                return false;
            }

            this.frames.clear();

            ListType framesList = root.getList("Frames");
            if (framesList != null) {
                for (BaseType frameData : framesList) {
                    MocapPose pose = new MocapPose();
                    pose.fromData(frameData);
                    this.frames.add(pose);
                }
            }

            return true;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    @Override
    public void onDataReceived(MocapDevice device, MocapPose pose) {
        if (this.recording) {
            this.frames.add(pose.clonePose());
        }
    }
}
