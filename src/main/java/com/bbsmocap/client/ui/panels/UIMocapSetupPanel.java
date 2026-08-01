package com.bbsmocap.client.ui.panels;

import com.bbsmocap.client.ui.elements.UIMocapSkeletonView;
import com.bbsmocap.common.devices.DeviceConfig;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import com.bbsmocap.common.devices.VirtualMocapDevice;
import com.bbsmocap.common.recording.MocapRecorder;
import mchorse.bbs_mod.BBS;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.settings.Settings;
import mchorse.bbs_mod.settings.values.numeric.ValueBoolean;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.dashboard.panels.UIDashboardPanel;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.list.UILabelList;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.Label;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Mocap Setup menu.
 *
 * Allows picking the capture device (detected automatically when plugged
 * in or unplugged), connecting it, viewing the motion tracking preview,
 * adjusting quick camera settings (brightness, contrast, saturation) and
 * recording the capture into a .mocap.json file.
 */
public class UIMocapSetupPanel extends UIDashboardPanel {

    public static final String VIRTUAL_DEVICE_ID = "virtual";

    private final MocapDeviceManager manager;
    private final MocapRecorder recorder;

    private final UILabel titleLabel;
    private final UILabel statusLabel;
    private final UILabelList<MocapDevice> deviceList;
    private final UIButton connectButton;
    private final UIButton streamButton;
    private final UIButton recordButton;
    private final UIButton saveButton;
    private final UIButton loadButton;
    private final UITrackpad recordDelay;
    private final UITrackpad brightness;
    private final UITrackpad contrast;
    private final UITrackpad saturation;
    private final UILabel fpsLabel;
    private final UILabel timeLabel;
    private final UILabel qualityLabel;
    private final UIMocapSkeletonView skeletonView;

    private boolean streaming;
    private int countdown;

    public UIMocapSetupPanel(UIDashboard dashboard) {
        super(dashboard);

        this.manager = MocapDeviceManager.getInstance();
        this.recorder = new MocapRecorder(this.manager);

        this.ensureVirtualDevice();

        this.titleLabel = new UILabel(L10n.lang("bbsmocap.setup.title"));
        this.titleLabel.relative(this).xy(10, 8);
        this.titleLabel.color(0xFF55AAFF);

        this.statusLabel = new UILabel(L10n.lang("bbsmocap.setup.disconnected"));
        this.statusLabel.relative(this).xy(10, 26);

        this.deviceList = new UILabelList<>((list) -> this.pickDevice(list));
        this.deviceList.relative(this).xy(10, 48).wh(250, 120);
        this.deviceList.background();

        this.connectButton = new UIButton(L10n.lang("bbsmocap.setup.connect"), (button) -> this.toggleConnection());
        this.connectButton.relative(this).xy(10, 176).wh(121, 20);

        this.streamButton = new UIButton(L10n.lang("bbsmocap.setup.start"), (button) -> this.toggleStreaming());
        this.streamButton.relative(this).xy(139, 176).wh(121, 20);

        this.recordDelay = new UITrackpad((value) -> {});
        this.recordDelay.relative(this).xy(10, 204).wh(121, 20);
        this.recordDelay.integer().limit(0, 30).values(1, 5, 10).setValue(3);
        this.recordDelay.forcedLabel(L10n.lang("bbsmocap.setup.delay"));

        this.recordButton = new UIButton(L10n.lang("bbsmocap.setup.record"), (button) -> this.toggleRecording());
        this.recordButton.relative(this).xy(139, 204).wh(121, 20);

        this.saveButton = new UIButton(L10n.lang("bbsmocap.setup.save"), (button) -> this.saveRecording());
        this.saveButton.relative(this).xy(10, 232).wh(121, 20);

        this.loadButton = new UIButton(L10n.lang("bbsmocap.setup.load"), (button) -> this.loadRecording());
        this.loadButton.relative(this).xy(139, 232).wh(121, 20);

        UILabel quickHeader = new UILabel(L10n.lang("bbsmocap.setup.quick"));
        quickHeader.relative(this).xy(10, 262);

        this.brightness = this.createCameraTrackpad(268, "brightness");
        this.contrast = this.createCameraTrackpad(292, "contrast");
        this.saturation = this.createCameraTrackpad(316, "saturation");

        this.fpsLabel = new UILabel(L10n.lang("bbsmocap.setup.fps").format("0"));
        this.fpsLabel.relative(this).xy(10, 348);

        this.timeLabel = new UILabel(L10n.lang("bbsmocap.setup.time").format("0"));
        this.timeLabel.relative(this).xy(10, 366);

        this.qualityLabel = new UILabel(L10n.lang("bbsmocap.setup.quality").format("0"));
        this.qualityLabel.relative(this).xy(10, 384);

        this.skeletonView = new UIMocapSkeletonView();
        this.skeletonView.relative(this).xy(270, 10).w(1.0F, -280).h(1.0F, -20);

        this.add(this.titleLabel);
        this.add(this.statusLabel);
        this.add(this.deviceList);
        this.add(this.connectButton);
        this.add(this.streamButton);
        this.add(this.recordDelay);
        this.add(this.recordButton);
        this.add(this.saveButton);
        this.add(this.loadButton);
        this.add(quickHeader);
        this.add(this.brightness);
        this.add(this.contrast);
        this.add(this.saturation);
        this.add(this.fpsLabel);
        this.add(this.timeLabel);
        this.add(this.qualityLabel);
        this.add(this.skeletonView);
    }

    private UITrackpad createCameraTrackpad(int y, String key) {
        UITrackpad trackpad = new UITrackpad((value) -> this.updateCameraSetting(key, value));
        trackpad.relative(this).xy(10, y).wh(250, 20);
        trackpad.limit(0, 1).values(0.1, 0.5, 1).setValue(0.5);
        trackpad.forcedLabel(L10n.lang("bbsmocap.setup." + key));
        return trackpad;
    }

    @Override
    public void update() {
        super.update();

        this.refreshDeviceList();

        MocapDevice active = this.manager.getActiveDevice();

        if (this.streaming) {
            this.manager.pollAllDevices();
        }

        if (this.countdown > 0) {
            this.countdown--;
            this.statusLabel.label = L10n.lang("bbsmocap.setup.countdown").format(this.countdown / 20.0f + 1);
            if (this.countdown <= 0) {
                this.startRecording();
            }
        }

        if (active != null) {
            this.skeletonView.setDevice(active);
            this.fpsLabel.label = L10n.lang("bbsmocap.setup.fps").format(active.getFPS());
            this.timeLabel.label = L10n.lang("bbsmocap.setup.time").format((int) active.getProcessingTime());
            this.qualityLabel.label = L10n.lang("bbsmocap.setup.quality").format((int) active.getTrackingQuality());

            this.connectButton.label = active.isConnected() || active.getStatus() == MocapDevice.DeviceStatus.CONNECTING
                ? L10n.lang("bbsmocap.setup.disconnect")
                : L10n.lang("bbsmocap.setup.connect");

            if (active instanceof com.bbsmocap.client.devices.WebcamMocapDevice webcam) {
                if (webcam.getStatus() == MocapDevice.DeviceStatus.ERROR) {
                    this.statusLabel.label = L10n.lang("bbsmocap.setup.error").format(webcam.getErrorMessage());
                } else if (webcam.getStatus() == MocapDevice.DeviceStatus.CONNECTING && webcam.isDownloadingModel()) {
                    this.statusLabel.label = L10n.lang("bbsmocap.setup.downloading").format((int) (webcam.getModelProgress() * 100));
                }
            }
        }

        boolean showStats = this.isShowStatsEnabled();
        this.fpsLabel.setVisible(showStats);
        this.timeLabel.setVisible(showStats);
        this.qualityLabel.setVisible(showStats);
    }

    private boolean isShowStatsEnabled() {
        Settings settings = BBS.getSettings().modules.get("bbsmocap");
        if (settings == null) {
            return false;
        }

        mchorse.bbs_mod.settings.values.base.BaseValue value = settings.get("bbsmocap", "show_stats");
        return value instanceof ValueBoolean && ((ValueBoolean) value).get();
    }

    private void ensureVirtualDevice() {
        if (this.manager.getDevice(VIRTUAL_DEVICE_ID) == null) {
            this.manager.registerDevice(new VirtualMocapDevice(VIRTUAL_DEVICE_ID, "Virtual Device"));
        }
    }

    private void refreshDeviceList() {
        Set<String> known = new HashSet<>();
        for (Label<MocapDevice> label : this.deviceList.getList()) {
            known.add(label.value.getDeviceId());
        }

        Set<String> present = new HashSet<>();
        for (MocapDevice device : this.manager.getAllDevices()) {
            present.add(device.getDeviceId());
        }

        if (known.equals(present)) {
            return;
        }

        this.deviceList.clear();
        for (MocapDevice device : this.manager.getAllDevices()) {
            IKey label = device.isConnected()
                ? L10n.lang("bbsmocap.setup.device.connected").format(device.getDeviceName())
                : L10n.lang("bbsmocap.setup.device").format(device.getDeviceName());
            this.deviceList.add(label, device);
        }

        MocapDevice active = this.manager.getActiveDevice();
        if (active != null) {
            this.deviceList.setCurrentValue(active);
        }
    }

    private void pickDevice(List<Label<MocapDevice>> list) {
        if (list == null || list.isEmpty()) {
            return;
        }

        this.manager.setActiveDevice(list.get(0).value);
        this.applyCameraSettings(list.get(0).value);
    }

    private void applyCameraSettings(MocapDevice device) {
        DeviceConfig config = device.getConfig();
        if (config == null) {
            return;
        }

        this.brightness.setValue(config.getFloat("brightness", 0.5f));
        this.contrast.setValue(config.getFloat("contrast", 0.5f));
        this.saturation.setValue(config.getFloat("saturation", 0.5f));
    }

    private void updateCameraSetting(String key, double value) {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || active.getConfig() == null) {
            return;
        }

        active.getConfig().set(key, (float) value);
    }

    private void toggleConnection() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null) {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.nodevice");
            return;
        }

        if (active.isConnected()) {
            this.manager.disconnectDevice(active.getDeviceId());
            this.updateStatus(false);
            return;
        }

        boolean connected = this.manager.connectDevice(active.getDeviceId());
        this.updateStatus(connected);
    }

    private void toggleStreaming() {
        this.streaming = !this.streaming;

        if (this.streaming) {
            this.streamButton.label = L10n.lang("bbsmocap.setup.stop");
        } else {
            this.streamButton.label = L10n.lang("bbsmocap.setup.start");
        }
    }

    private void toggleRecording() {
        if (this.recorder.isRecording()) {
            this.recorder.stop();
            this.recordButton.label = L10n.lang("bbsmocap.setup.record");
            this.statusLabel.label = L10n.lang("bbsmocap.setup.recorded").format(this.recorder.getFrameCount());
        } else {
            int delay = (int) this.recordDelay.getValue();
            if (delay > 0) {
                this.countdown = delay * 20;
                this.statusLabel.label = L10n.lang("bbsmocap.setup.countdown").format(delay);
            } else {
                this.startRecording();
            }
        }
    }

    private void startRecording() {
        if (!this.streaming) {
            this.toggleStreaming();
        }

        this.recorder.start();
        this.recordButton.label = L10n.lang("bbsmocap.setup.stoprecord");
        this.statusLabel.label = L10n.lang("bbsmocap.setup.recording");
    }

    private void updateStatus(boolean connected) {
        if (connected) {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.connected");
            this.connectButton.label = L10n.lang("bbsmocap.setup.disconnect");
        } else {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.disconnected");
            this.connectButton.label = L10n.lang("bbsmocap.setup.connect");
        }
    }

    private Path getRecordingsDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("bbsmocap").resolve("recordings");
    }

    private void saveRecording() {
        Path file = getRecordingsDir().resolve("recording_" + System.currentTimeMillis() + ".mocap.json");

        if (this.recorder.save(file)) {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.saved").format(file.getFileName());
        } else {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.savefail");
        }
    }

    private void loadRecording() {
        Path dir = getRecordingsDir();
        if (!Files.exists(dir)) {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.loadfail");
            return;
        }

        try (java.util.stream.Stream<Path> paths = Files.list(dir)) {
            Path latest = paths
                .filter(p -> p.getFileName().toString().endsWith(".mocap.json"))
                .max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified()))
                .orElse(null);

            if (latest != null && this.recorder.load(latest)) {
                this.statusLabel.label = L10n.lang("bbsmocap.setup.loaded").format(latest.getFileName());
            } else {
                this.statusLabel.label = L10n.lang("bbsmocap.setup.loadfail");
            }
        } catch (java.io.IOException e) {
            e.printStackTrace();
            this.statusLabel.label = L10n.lang("bbsmocap.setup.loadfail");
        }
    }
}
