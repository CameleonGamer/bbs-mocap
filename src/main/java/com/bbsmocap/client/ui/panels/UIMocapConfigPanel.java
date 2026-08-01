package com.bbsmocap.client.ui.panels;

import com.bbsmocap.client.devices.KinectMocapDevice;
import com.bbsmocap.client.devices.SmartphoneMocapDevice;
import com.bbsmocap.client.devices.VideoCaptureDeviceBase;
import com.bbsmocap.client.devices.VideoFileMocapDevice;
import com.bbsmocap.client.devices.WebcamMocapDevice;
import com.bbsmocap.client.ui.elements.MocapUiTheme;
import com.bbsmocap.client.vision.NvidiaMaxinePoseEstimator;
import com.bbsmocap.common.BBSMocapAddon;
import com.bbsmocap.common.devices.DeviceConfig;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.dashboard.panels.UIDashboardPanel;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.UIScrollView;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIToggle;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.text.UITextbox;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.ui.utils.UIUtils;

import java.util.Locale;

/**
 * Standalone desktop-preferences style Mocap Config workspace with rounded pill
 * switches, proportional sliders, and device-specific parameter panels.
 */
public class UIMocapConfigPanel extends UIDashboardPanel {

    private static final String[] RESOLUTIONS = {"640x480", "1280x720", "1920x1080"};
    private static final String[] MOTION_TYPES = {"idle", "walk", "run"};
    private static final String[] AI_ENGINES = {
        "auto", "nvidia_maxine", "blazepose_heavy", "blazepose_full", "blazepose_lite"
    };
    private static final String NVIDIA_SDK_URL = "https://www.nvidia.com/broadcast-sdk-resources";

    private final MocapDeviceManager manager;

    private final UILabel titleLabel;
    private final UILabel deviceLabel;
    private final UIScrollView scroll;

    // General Card
    private final MocapUiTheme.UICard generalCard;
    private final UITrackpad captureFps;
    private final UIToggle groundLockToggle;

    // Kinect Xbox 360 Card
    private final MocapUiTheme.UICard kinectCard;
    private final UIButton pitchUpBtn;
    private final UIButton pitchCenterBtn;
    private final UIButton pitchDownBtn;
    private final UILabel tiltLabel;
    private final UIToggle depth3dToggle;
    private final UIButton ledBtn;

    // Smartphone Card
    private final MocapUiTheme.UICard phoneCard;
    private final UITrackpad phoneZoom;
    private final UIButton phoneLensBtn;
    private final UIButton phoneFacingBtn;
    private final UIButton phoneResBtn;
    private final UIToggle phoneTorchToggle;
    private final UITrackpad phoneExposure;

    // Webcam / Other USB Card
    private final MocapUiTheme.UICard usbCard;
    private final UIButton usbResBtn;
    private final UITrackpad usbExposure;
    private final UITrackpad usbGain;
    private final UIToggle usbAutoFocus;
    private final UITrackpad usbWhiteBalance;
    private final UIToggle usbMirror;

    // Video File (.mp4/.mkv) Card
    private final MocapUiTheme.UICard videoFileCard;
    private final UITextbox videoPathBox;
    private final UIButton videoBrowseBtn;
    private final UIButton videoPlayPauseBtn;
    private final UIButton videoRestartBtn;
    private final UIToggle videoLoopToggle;
    private final UITrackpad videoSpeedTrackpad;
    private final UILabel videoTimeLabel;
    private String lastVideoPathSeen = "";

    // Virtual test device Card
    private final MocapUiTheme.UICard virtualCard;
    private final UIButton virtualMotionBtn;
    private final UITrackpad virtualSpeed;

    // Mandatory session-only Environment Capture Card
    private final MocapUiTheme.UICard envCard;
    private final UITrackpad envDelay;
    private final UIButton envCaptureBtn;
    private final UILabel envStatusLabel;

    // AI Engine, Floor Detection & NVIDIA Maxine Card
    private final MocapUiTheme.UICard aiCard;
    private final UIButton aiEngineBtn;
    private final UIToggle floorToggle;
    private final UILabel floorStatusLabel;
    private final UILabel aiStatusLabel;
    private final UIButton nvidiaSdkBtn;
    private final UIButton nvidiaRescanBtn;

    private MocapDevice lastSyncedDevice;

    public UIMocapConfigPanel(UIDashboard dashboard) {
        super(dashboard);
        this.manager = MocapDeviceManager.getInstance();

        this.titleLabel = new UILabel(L10n.lang("bbsmocap.config.title")).color(MocapUiTheme.TEXT_PRIMARY);
        this.titleLabel.relative(this).xy(42, 12).w(212).h(14);

        this.deviceLabel = new UILabel(L10n.lang("bbsmocap.config.nodevice")).color(MocapUiTheme.ACCENT_BLUE);
        this.deviceLabel.relative(this).xy(260, 12).w(1.0F, -274).h(14);

        this.scroll = new UIScrollView();
        this.scroll.relative(this).x(0.5F).y(48).w(0.84F).h(1.0F, -58).anchor(0.5F, 0.0F);
        this.scroll.column(8).vertical().stretch().scroll();

        // --- General Card ---
        this.generalCard = MocapUiTheme.card(MocapUiTheme.ACCENT_BLUE, L10n.lang("bbsmocap.ui.card.general"));
        this.captureFps = MocapUiTheme.trackpad((v) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null && active.getConfig() != null) {
                int fps = (int) Math.round(v);
                active.getConfig().set("capture_fps", fps);
                if (active instanceof SmartphoneMocapDevice phone) {
                    phone.setRemoteFps(fps);
                }
            }
        });
        this.captureFps.integer().limit(5, 60).values(15, 30, 60).setValue(30);
        this.captureFps.forcedLabel(L10n.lang("bbsmocap.config.frequency"));
        this.captureFps.h(20);

        this.groundLockToggle = MocapUiTheme.toggle(
            L10n.lang("bbsmocap.config.ground_lock"),
            BBSMocapAddon.isGroundLockEnabled(),
            (t) -> BBSMocapAddon.setGroundLockEnabled(t.getValue())
        );
        this.groundLockToggle.h(20);
        this.generalCard.add(this.captureFps, this.groundLockToggle);

        // --- Kinect Card ---
        this.kinectCard = MocapUiTheme.card(MocapUiTheme.ACCENT_BLUE, L10n.lang("bbsmocap.config.kinect.header"));
        this.tiltLabel = new UILabel(L10n.lang("bbsmocap.config.kinect.tilt").format("0")).color(MocapUiTheme.TEXT_SECONDARY);
        this.tiltLabel.h(14);
        this.pitchUpBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.kinect.pitch_up"), (b) -> {
            if (this.manager.getActiveDevice() instanceof KinectMocapDevice k) {
                k.pitchUp();
            }
        });
        this.pitchUpBtn.h(20);
        this.pitchCenterBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.kinect.pitch_center"), (b) -> {
            if (this.manager.getActiveDevice() instanceof KinectMocapDevice k) {
                k.setMotorAngle(0.0);
            }
        });
        this.pitchCenterBtn.h(20);
        this.pitchDownBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.kinect.pitch_down"), (b) -> {
            if (this.manager.getActiveDevice() instanceof KinectMocapDevice k) {
                k.pitchDown();
            }
        });
        this.pitchDownBtn.h(20);
        UIElement tiltRow = UI.row(4, this.pitchUpBtn, this.pitchCenterBtn, this.pitchDownBtn);
        tiltRow.h(20);
        this.depth3dToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.config.kinect.depth3d"), true, (t) -> {
            if (this.manager.getActiveDevice() instanceof KinectMocapDevice k) {
                k.getConfig().set("use_depth_3d", t.getValue());
            }
        });
        this.depth3dToggle.h(20);
        this.ledBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.kinect.led"), (b) -> {
            if (this.manager.getActiveDevice() instanceof KinectMocapDevice k) {
                int next = (k.getConfig().getInt("led_mode", 1) + 1) % 7;
                k.setLedMode(next);
            }
        });
        this.ledBtn.h(20);
        this.kinectCard.add(this.tiltLabel, tiltRow, this.depth3dToggle, this.ledBtn);

        // --- Smartphone Card ---
        this.phoneCard = MocapUiTheme.card(MocapUiTheme.ACCENT_BLUE, L10n.lang("bbsmocap.config.phone.header"));
        this.phoneZoom = MocapUiTheme.trackpad((v) -> {
            if (this.manager.getActiveDevice() instanceof SmartphoneMocapDevice phone) {
                phone.setZoom((float) v.doubleValue());
            }
        });
        this.phoneZoom.limit(1.0, 8.0).values(1.0, 2.0, 4.0).setValue(1.0);
        this.phoneZoom.forcedLabel(L10n.lang("bbsmocap.config.phone.zoom"));
        this.phoneZoom.h(20);

        this.phoneLensBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.phone.lens"), (b) -> {
            if (this.manager.getActiveDevice() instanceof SmartphoneMocapDevice phone) {
                phone.cycleLens();
            }
        });
        this.phoneLensBtn.h(20);

        this.phoneFacingBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.phone.facing"), (b) -> {
            if (this.manager.getActiveDevice() instanceof SmartphoneMocapDevice phone) {
                phone.toggleFrontRear();
            }
        });
        this.phoneFacingBtn.h(20);

        UIElement phoneBtnRow = UI.row(4, this.phoneLensBtn, this.phoneFacingBtn);
        phoneBtnRow.h(20);

        this.phoneResBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.resolution"), (b) -> {
            if (this.manager.getActiveDevice() instanceof SmartphoneMocapDevice phone) {
                String cur = phone.getConfig().getString("resolution", "640x480");
                int idx = 0;
                for (int i = 0; i < RESOLUTIONS.length; i++) {
                    if (RESOLUTIONS[i].equals(cur)) {
                        idx = (i + 1) % RESOLUTIONS.length;
                        break;
                    }
                }
                phone.setResolution(RESOLUTIONS[idx]);
            }
        });
        this.phoneResBtn.h(20);

        this.phoneTorchToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.config.phone.torch"), false, (t) -> {
            if (this.manager.getActiveDevice() instanceof SmartphoneMocapDevice phone) {
                phone.toggleTorch();
            }
        });
        this.phoneTorchToggle.h(20);

        this.phoneExposure = MocapUiTheme.trackpad((v) -> {
            if (this.manager.getActiveDevice() instanceof SmartphoneMocapDevice phone) {
                phone.setExposure((float) v.doubleValue());
            }
        });
        this.phoneExposure.limit(-2.0, 2.0).values(-1.0, 0.0, 1.0).setValue(0.0);
        this.phoneExposure.forcedLabel(L10n.lang("bbsmocap.config.exposure"));
        this.phoneExposure.h(20);

        this.phoneCard.add(this.phoneZoom, phoneBtnRow, this.phoneResBtn, this.phoneTorchToggle, this.phoneExposure);

        // --- Webcam / Other USB Card ---
        this.usbCard = MocapUiTheme.card(MocapUiTheme.ACCENT_BLUE, L10n.lang("bbsmocap.config.webcam.header"));
        this.usbResBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.resolution"), (b) -> {
            if (this.manager.getActiveDevice() instanceof WebcamMocapDevice cam) {
                String cur = cam.getConfig().getString("resolution", "640x480");
                int idx = 0;
                for (int i = 0; i < RESOLUTIONS.length; i++) {
                    if (RESOLUTIONS[i].equals(cur)) {
                        idx = (i + 1) % RESOLUTIONS.length;
                        break;
                    }
                }
                cam.setResolution(RESOLUTIONS[idx]);
            }
        });
        this.usbResBtn.h(20);

        this.usbExposure = MocapUiTheme.trackpad((v) -> this.setUsbHardware("exposure", (float) v.doubleValue()));
        this.usbExposure.limit(-13, 0).values(-8, -5, -2).setValue(-5);
        this.usbExposure.forcedLabel(L10n.lang("bbsmocap.config.exposure"));
        this.usbExposure.h(20);

        this.usbGain = MocapUiTheme.trackpad((v) -> this.setUsbHardware("gain", (float) v.doubleValue()));
        this.usbGain.limit(0, 1).values(0.2, 0.5, 0.8).setValue(0.5);
        this.usbGain.forcedLabel(L10n.lang("bbsmocap.config.gain"));
        this.usbGain.h(20);

        this.usbAutoFocus = MocapUiTheme.toggle(L10n.lang("bbsmocap.config.autofocus"), true, (t) -> {
            if (this.manager.getActiveDevice() instanceof WebcamMocapDevice cam) {
                cam.getConfig().set("auto_focus", t.getValue());
                cam.markHardwareDirty();
            }
        });
        this.usbAutoFocus.h(20);

        this.usbWhiteBalance = MocapUiTheme.trackpad((v) -> this.setUsbHardware("white_balance", (float) v.doubleValue()));
        this.usbWhiteBalance.integer().limit(2500, 7500).values(3200, 4500, 6500).setValue(4500);
        this.usbWhiteBalance.forcedLabel(L10n.lang("bbsmocap.config.white_balance"));
        this.usbWhiteBalance.h(20);

        this.usbMirror = MocapUiTheme.toggle(L10n.lang("bbsmocap.config.mirror"), false, (t) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null && active.getConfig() != null) {
                active.getConfig().set("mirror_horizontal", t.getValue());
            }
        });
        this.usbMirror.h(20);

        this.usbCard.add(
            this.usbResBtn, this.usbExposure, this.usbGain,
            this.usbAutoFocus, this.usbWhiteBalance, this.usbMirror
        );

        // --- Video File (.mp4/.mkv) Card ---
        this.videoFileCard = MocapUiTheme.card(MocapUiTheme.ACCENT_VIOLET, L10n.lang("bbsmocap.video.header"));
        this.videoPathBox = MocapUiTheme.textbox((txt) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.setVideoPath(txt);
            }
        });
        this.videoPathBox.h(20);

        this.videoBrowseBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.video.browse"), 0xFFB45309, (b) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.browseVideoAsync();
            }
        });
        this.videoBrowseBtn.h(20);

        this.videoPlayPauseBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.pause"), (b) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.togglePaused();
            }
        });
        this.videoPlayPauseBtn.h(20);

        this.videoRestartBtn = MocapUiTheme.button(L10n.lang("bbsmocap.video.restart"), (b) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.restart();
            }
        });
        this.videoRestartBtn.h(20);
        UIElement vidCtrlRow = UI.row(4, this.videoPlayPauseBtn, this.videoRestartBtn);
        vidCtrlRow.h(20);

        this.videoLoopToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.loop"), true, (t) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.setLooping(t.getValue());
            }
        });
        this.videoLoopToggle.h(20);

        this.videoSpeedTrackpad = MocapUiTheme.trackpad((v) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.setPlaybackSpeed((float) v.doubleValue());
            }
        });
        this.videoSpeedTrackpad.limit(0.25, 2.0).values(0.5, 1.0, 1.5).setValue(1.0);
        this.videoSpeedTrackpad.forcedLabel(L10n.lang("bbsmocap.editor.speed"));
        this.videoSpeedTrackpad.h(20);

        this.videoTimeLabel = new UILabel(IKey.raw("0:00.0 / 0:00.0")).color(MocapUiTheme.TEXT_SECONDARY);
        this.videoTimeLabel.h(16);

        this.videoFileCard.add(
            this.videoPathBox, this.videoBrowseBtn, vidCtrlRow,
            this.videoLoopToggle, this.videoSpeedTrackpad, this.videoTimeLabel
        );

        // --- Optional Virtual Device Card ---
        this.virtualCard = MocapUiTheme.card(MocapUiTheme.ACCENT_VIOLET, L10n.lang("bbsmocap.config.virtual.header"));
        this.virtualMotionBtn = MocapUiTheme.button(L10n.lang("bbsmocap.config.motion"), (b) -> this.cycleVirtualMotion());
        this.virtualMotionBtn.h(20);
        this.virtualSpeed = MocapUiTheme.trackpad((v) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null && active.getConfig() != null) {
                active.getConfig().set("walk_speed", (float) v.doubleValue());
            }
        });
        this.virtualSpeed.limit(0.2, 3.0).values(0.5, 1.0, 2.0).setValue(1.0);
        this.virtualSpeed.forcedLabel(L10n.lang("bbsmocap.config.speed"));
        this.virtualSpeed.h(20);
        this.virtualCard.add(this.virtualMotionBtn, this.virtualSpeed);

        // --- Mandatory Environment Capture Card ---
        this.envCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.config.env"));
        this.envDelay = MocapUiTheme.trackpad((v) -> {});
        this.envDelay.integer().limit(0, 30).values(3, 5, 10).setValue(5);
        this.envDelay.forcedLabel(L10n.lang("bbsmocap.config.envdelay"));
        this.envDelay.h(20);

        this.envCaptureBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.config.envcapture"), 0xFFB45309, (b) -> this.startEnvironmentCapture());
        this.envCaptureBtn.h(20);

        this.envStatusLabel = new UILabel(L10n.lang("bbsmocap.config.envready")).color(MocapUiTheme.TEXT_SECONDARY);
        this.envStatusLabel.h(18);
        this.envCard.add(this.envDelay, this.envCaptureBtn, this.envStatusLabel);

        // --- AI Engine, Floor Detection & NVIDIA Maxine Card ---
        this.aiCard = MocapUiTheme.card(MocapUiTheme.ACCENT_EMERALD, L10n.lang("bbsmocap.config.ai.header"));
        this.aiEngineBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.config.ai.engine").format("Auto"), 0xFF0F766E, (b) -> this.cycleAiEngine());
        this.aiEngineBtn.h(20);

        this.floorToggle = MocapUiTheme.toggle(
            L10n.lang("bbsmocap.config.ai.floor"),
            BBSMocapAddon.isFloorDetectionEnabled(),
            (t) -> BBSMocapAddon.setFloorDetectionEnabled(t.getValue())
        );
        this.floorToggle.h(20);

        this.floorStatusLabel = new UILabel(L10n.lang("bbsmocap.config.ai.floor_wait")).color(MocapUiTheme.TEXT_SECONDARY);
        this.floorStatusLabel.h(14);

        this.aiStatusLabel = new UILabel(L10n.lang("bbsmocap.config.ai.nv_nogpu")).color(MocapUiTheme.TEXT_SECONDARY);
        this.aiStatusLabel.h(14);

        this.nvidiaSdkBtn = MocapUiTheme.button(
            L10n.lang("bbsmocap.config.ai.get_sdk"),
            (b) -> UIUtils.openWebLink(NVIDIA_SDK_URL)
        );
        this.nvidiaSdkBtn.h(20);

        this.nvidiaRescanBtn = MocapUiTheme.button(
            L10n.lang("bbsmocap.config.ai.rescan"),
            (b) -> this.rescanNvidiaSdk()
        );
        this.nvidiaRescanBtn.h(20);

        UIElement nvRow = UI.row(4, this.nvidiaSdkBtn, this.nvidiaRescanBtn);
        nvRow.h(20);

        this.aiCard.add(this.aiEngineBtn, this.floorToggle, this.floorStatusLabel, this.aiStatusLabel, nvRow);

        this.scroll.add(
            this.generalCard,
            this.envCard,
            this.aiCard,
            this.videoFileCard,
            this.kinectCard,
            this.phoneCard,
            this.usbCard,
            this.virtualCard
        );

        this.add(this.titleLabel, this.deviceLabel, this.scroll);
    }

    private void setUsbHardware(String key, float value) {
        if (this.manager.getActiveDevice() instanceof WebcamMocapDevice cam) {
            cam.getConfig().set(key, value);
            cam.markHardwareDirty();
        }
    }

    @Override
    public void update() {
        super.update();

        MocapDevice active = this.manager.getActiveDevice();
        if (active == null) {
            this.deviceLabel.label = L10n.lang("bbsmocap.config.nodevice");
            this.scroll.setVisible(false);
            return;
        }

        this.scroll.setVisible(true);
        this.deviceLabel.label = L10n.lang("bbsmocap.config.device")
            .format(active.getDeviceName(), active.getCategory().name());

        MocapDevice.DeviceCategory cat = active.getCategory();
        boolean visChanged = false;
        visChanged |= setVis(this.aiCard, active instanceof VideoCaptureDeviceBase);
        visChanged |= setVis(this.envCard, active.requiresEnvironmentCapture());
        visChanged |= setVis(this.videoFileCard, cat == MocapDevice.DeviceCategory.VIDEO_FILE);
        visChanged |= setVis(this.kinectCard, cat == MocapDevice.DeviceCategory.KINECT_XBOX_360);
        visChanged |= setVis(this.phoneCard, cat == MocapDevice.DeviceCategory.SMARTPHONE_LAN);
        visChanged |= setVis(this.usbCard, cat == MocapDevice.DeviceCategory.WEBCAM || cat == MocapDevice.DeviceCategory.OTHER_USB);
        visChanged |= setVis(this.virtualCard, cat == MocapDevice.DeviceCategory.VIRTUAL);

        String currentEngine = BBSMocapAddon.getAiEngine();
        this.aiEngineBtn.label = L10n.lang("bbsmocap.config.ai.engine")
            .format(L10n.lang("bbsmocap.config.ai." + currentEngine).get());

        this.groundLockToggle.setValue(BBSMocapAddon.isGroundLockEnabled());

        if (active.isFloorDetected()) {
            this.floorStatusLabel.label = L10n.lang("bbsmocap.config.ai.floor_active")
                .format(String.format(Locale.ROOT, "%.1f", active.getCameraTiltDeg()));
            this.floorStatusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.floorStatusLabel.label = L10n.lang("bbsmocap.config.ai.floor_wait");
            this.floorStatusLabel.color(MocapUiTheme.TEXT_SECONDARY);
        }

        String gpu = NvidiaMaxinePoseEstimator.getDetectedGpuName();
        if (NvidiaMaxinePoseEstimator.isSdkAvailable()) {
            this.aiStatusLabel.label = L10n.lang("bbsmocap.config.ai.nv_ready")
                .format(gpu.isEmpty() ? "NVIDIA RTX" : gpu);
            this.aiStatusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else if (!gpu.isEmpty()) {
            this.aiStatusLabel.label = L10n.lang("bbsmocap.config.ai.nv_missing").format(gpu);
            this.aiStatusLabel.color(MocapUiTheme.ACCENT_AMBER);
        } else {
            this.aiStatusLabel.label = L10n.lang("bbsmocap.config.ai.nv_nogpu");
            this.aiStatusLabel.color(MocapUiTheme.TEXT_SECONDARY);
        }

        if (active != this.lastSyncedDevice || visChanged) {
            this.lastSyncedDevice = active;
            this.syncWidgetsFromDevice(active);
            this.scroll.resize();
        }

        DeviceConfig cfg = active.getConfig();
        if (cfg != null) {
            if (active instanceof KinectMocapDevice k) {
                this.tiltLabel.label = L10n.lang("bbsmocap.config.kinect.tilt").format(Math.round(k.getMotorAngle()));
                int ledIdx = Math.max(0, Math.min(6, cfg.getInt("led_mode", 1)));
                String ledName = L10n.lang("bbsmocap.config.kinect.led_" + ledIdx).get();
                this.ledBtn.label = L10n.lang("bbsmocap.config.kinect.led").format(ledName);
            } else if (active instanceof SmartphoneMocapDevice phone) {
                this.phoneLensBtn.label = IKey.raw("Lens: " + phone.getCurrentLensLabel());
                String facing = cfg.getString("camera_facing", "environment");
                this.phoneFacingBtn.label = L10n.lang("user".equals(facing) ? "bbsmocap.config.phone.front" : "bbsmocap.config.phone.rear");
                this.phoneResBtn.label = IKey.raw("Resolution: " + cfg.getString("resolution", "640x480"));
            } else if (active instanceof WebcamMocapDevice) {
                this.usbCard.setTitle(L10n.lang(
                    cat == MocapDevice.DeviceCategory.OTHER_USB ? "bbsmocap.config.otherusb.header" : "bbsmocap.config.webcam.header"
                ));
                this.usbResBtn.label = IKey.raw("Resolution: " + cfg.getString("resolution", "640x480"));
            } else if (active instanceof VideoFileMocapDevice vf) {
                String p = vf.getVideoPath();
                if (!p.equals(this.lastVideoPathSeen)) {
                    this.lastVideoPathSeen = p;
                    this.videoPathBox.setText(p);
                }
                this.videoPlayPauseBtn.label = L10n.lang(vf.isPaused() ? "bbsmocap.editor.play" : "bbsmocap.editor.pause");
                this.videoTimeLabel.label = IKey.raw(
                    MocapUiTheme.formatDuration(vf.getCurrentTimeMs()) + " / " + MocapUiTheme.formatDuration(vf.getDurationMs())
                );
            } else if (cat == MocapDevice.DeviceCategory.VIRTUAL) {
                this.virtualMotionBtn.label = L10n.lang("bbsmocap.config.motion." + cfg.getString("motion_type", "walk"));
            }
        }

        if (active.isEnvironmentCountdownActive()) {
            int secs = active.getEnvironmentCountdownSeconds();
            this.envCaptureBtn.label = L10n.lang("bbsmocap.config.envcancel").format(secs);
            this.envStatusLabel.label = L10n.lang("bbsmocap.config.envcountdown").format(secs);
            this.envStatusLabel.color(MocapUiTheme.ACCENT_AMBER);
        } else if (active.isEnvironmentCapturing()) {
            int pct = Math.max(0, Math.min(100, Math.round(active.getEnvironmentCaptureProgress() * 100.0f)));
            IKey capturingText = L10n.lang("bbsmocap.config.envcapturing_pct").format(pct);
            this.envCaptureBtn.label = capturingText;
            this.envStatusLabel.label = capturingText;
            this.envStatusLabel.color(MocapUiTheme.ACCENT_BLUE);
        } else if (active.isEnvironmentCaptured()) {
            this.envCaptureBtn.label = L10n.lang("bbsmocap.config.envcapture");
            this.envStatusLabel.label = L10n.lang("bbsmocap.config.envdone");
            this.envStatusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.envCaptureBtn.label = L10n.lang("bbsmocap.config.envcapture");
            this.envStatusLabel.label = L10n.lang("bbsmocap.config.envready");
            this.envStatusLabel.color(MocapUiTheme.ACCENT_AMBER);
        }
    }

    private static boolean setVis(UIElement el, boolean vis) {
        if (el.isVisible() != vis) {
            el.setVisible(vis);
            return true;
        }
        return false;
    }

    @Override
    public void render(UIContext context) {
        MocapUiTheme.drawPanelBackdrop(context.batcher, this.area);
        MocapUiTheme.drawWindowHeader(context.batcher, this.area, 38);
        super.render(context);

        MocapDevice active = this.manager.getActiveDevice();
        if (active == null) {
            return;
        }

        if (this.envCard.isVisible() && (active.isEnvironmentCountdownActive() || active.isEnvironmentCapturing())) {
            Area bar = this.envStatusLabel.area;
            if (bar.w > 8 && bar.h > 0) {
                float prog = active.isEnvironmentCountdownActive()
                    ? active.getEnvironmentCountdownProgress()
                    : active.getEnvironmentCaptureProgress();
                int fillColor = active.isEnvironmentCountdownActive() ? MocapUiTheme.ACCENT_AMBER : MocapUiTheme.ACCENT_BLUE;
                MocapUiTheme.drawProgressBar(context.batcher, bar.x, bar.ey() - 4, bar.w, 5, prog, fillColor);
            }
        }

        if (this.kinectCard.isVisible() && active instanceof KinectMocapDevice k) {
            Area tArea = this.tiltLabel.area;
            if (tArea.w >= 48) {
                MocapUiTheme.drawTiltDial(
                    context.batcher,
                    tArea.ex() - 14.0f,
                    tArea.y + 8.0f,
                    11.0f,
                    (float) k.getMotorAngle()
                );
            }
        }

        if (this.videoFileCard.isVisible() && active instanceof VideoFileMocapDevice vf) {
            Area bar = this.videoTimeLabel.area;
            if (bar.w > 8 && bar.h > 0) {
                MocapUiTheme.drawProgressBar(context.batcher, bar.x, bar.ey() - 4, bar.w, 5, vf.getProgressRatio(), MocapUiTheme.ACCENT_VIOLET);
            }
        }
    }

    private void syncWidgetsFromDevice(MocapDevice active) {
        DeviceConfig cfg = active.getConfig();
        if (cfg == null) {
            return;
        }
        this.captureFps.setValue(cfg.getInt("capture_fps", 30));
        this.floorToggle.setValue(BBSMocapAddon.isFloorDetectionEnabled());
        this.groundLockToggle.setValue(BBSMocapAddon.isGroundLockEnabled());

        if (active instanceof KinectMocapDevice k) {
            this.depth3dToggle.setValue(cfg.getBoolean("use_depth_3d", true));
            this.tiltLabel.label = L10n.lang("bbsmocap.config.kinect.tilt").format(Math.round(k.getMotorAngle()));
        } else if (active instanceof SmartphoneMocapDevice) {
            this.phoneZoom.limit(cfg.getFloat("zoom_min", 1.0f), Math.max(1.0f, cfg.getFloat("zoom_max", 4.0f)));
            this.phoneZoom.setValue(cfg.getFloat("zoom", 1.0f));
            this.phoneTorchToggle.setValue(cfg.getBoolean("torch", false));
            this.phoneExposure.setValue(cfg.getFloat("exposure", 0.0f));
        } else if (active instanceof WebcamMocapDevice) {
            this.usbExposure.setValue(cfg.getFloat("exposure", -5.0f));
            this.usbGain.setValue(cfg.getFloat("gain", 0.5f));
            this.usbAutoFocus.setValue(cfg.getBoolean("auto_focus", true));
            this.usbWhiteBalance.setValue(cfg.getFloat("white_balance", 4500.0f));
            this.usbMirror.setValue(cfg.getBoolean("mirror_horizontal", false));
        } else if (active instanceof VideoFileMocapDevice vf) {
            this.lastVideoPathSeen = vf.getVideoPath();
            this.videoPathBox.setText(this.lastVideoPathSeen);
            this.videoLoopToggle.setValue(vf.isLooping());
            this.videoSpeedTrackpad.setValue(vf.getPlaybackSpeed());
        } else if (active.getCategory() == MocapDevice.DeviceCategory.VIRTUAL) {
            this.virtualSpeed.setValue(cfg.getFloat("walk_speed", 1.0f));
        }
    }

    private void cycleVirtualMotion() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || active.getConfig() == null) {
            return;
        }
        String current = active.getConfig().getString("motion_type", "walk");
        int idx = 0;
        for (int i = 0; i < MOTION_TYPES.length; i++) {
            if (MOTION_TYPES[i].equals(current)) {
                idx = (i + 1) % MOTION_TYPES.length;
                break;
            }
        }
        active.getConfig().set("motion_type", MOTION_TYPES[idx]);
    }

    private void startEnvironmentCapture() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || !active.isConnected()) {
            this.envStatusLabel.label = L10n.lang("bbsmocap.config.envneedconnect");
            return;
        }
        if (active.isEnvironmentCountdownActive()) {
            active.cancelEnvironmentCapture();
            return;
        }
        int delay = (int) Math.round(this.envDelay.getValue());
        active.startEnvironmentCaptureWithDelay(delay);
    }

    private void cycleAiEngine() {
        String cur = BBSMocapAddon.getAiEngine();
        int idx = 0;
        for (int i = 0; i < AI_ENGINES.length; i++) {
            if (AI_ENGINES[i].equals(cur)) {
                idx = (i + 1) % AI_ENGINES.length;
                break;
            }
        }
        String next = AI_ENGINES[idx];
        BBSMocapAddon.setAiEngine(next);
        if (this.manager.getActiveDevice() instanceof VideoCaptureDeviceBase vdb) {
            vdb.reloadAiEngine();
        }
    }

    private void rescanNvidiaSdk() {
        NvidiaMaxinePoseEstimator.rescanSdk();
        if (NvidiaMaxinePoseEstimator.isSdkAvailable()
            && this.manager.getActiveDevice() instanceof VideoCaptureDeviceBase vdb)
        {
            String cur = BBSMocapAddon.getAiEngine();
            if ("auto".equals(cur) || "nvidia_maxine".equals(cur)) {
                vdb.reloadAiEngine();
            }
        }
    }
}
