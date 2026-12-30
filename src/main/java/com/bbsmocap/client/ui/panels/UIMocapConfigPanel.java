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
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.ui.utils.UIUtils;
import mchorse.bbs_mod.ui.utils.icons.Icons;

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
    private final MocapUiTheme.StatusLabel deviceLabel;
    private final UIElement emptyState;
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
    private final MocapUiTheme.SelectButton ledBtn;

    // Smartphone Card
    private final MocapUiTheme.UICard phoneCard;
    private final UITrackpad phoneZoom;
    private final UIButton phoneLensBtn;
    private final UIButton phoneFacingBtn;
    private final MocapUiTheme.SelectButton phoneResBtn;
    private final UIToggle phoneTorchToggle;
    private final UITrackpad phoneExposure;

    // Webcam / Other USB Card
    private final MocapUiTheme.UICard usbCard;
    private final MocapUiTheme.SelectButton usbResBtn;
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
    private final MocapUiTheme.StatusLabel videoTimeLabel;
    private String lastVideoPathSeen = "";

    // Virtual test device Card
    private final MocapUiTheme.UICard virtualCard;
    private final MocapUiTheme.SelectButton virtualMotionBtn;
    private final UITrackpad virtualSpeed;

    // Mandatory session-only Environment Capture Card
    private final MocapUiTheme.UICard envCard;
    private final UITrackpad envDelay;
    private final MocapUiTheme.DesktopButton envCaptureBtn;
    private final MocapUiTheme.StatusLabel envStatusLabel;

    // AI Engine, Floor Detection & NVIDIA Maxine Card
    private final MocapUiTheme.UICard aiCard;
    private final MocapUiTheme.SelectButton aiEngineBtn;
    private final UIToggle floorToggle;
    private final MocapUiTheme.StatusLabel floorStatusLabel;
    private final MocapUiTheme.StatusLabel aiStatusLabel;
    private final UIButton nvidiaSdkBtn;
    private final UIButton nvidiaRescanBtn;

    private MocapDevice lastSyncedDevice;

    public UIMocapConfigPanel(UIDashboard dashboard) {
        super(dashboard);
        this.manager = MocapDeviceManager.getInstance();

        this.titleLabel = MocapUiTheme.label(L10n.lang("bbsmocap.config.title"), MocapUiTheme.TEXT_PRIMARY);
        this.titleLabel.relative(this).xy(42, 7).w(1.0F, -54).h(12);

        this.deviceLabel = MocapUiTheme.status(L10n.lang("bbsmocap.setup.nodevice"), MocapUiTheme.TEXT_SECONDARY);
        this.deviceLabel.relative(this).xy(42, 20).w(1.0F, -54).h(12);

        this.scroll = MocapUiTheme.cardColumn();
        this.scroll.relative(this).x(0.5F).y(48).w(1.0F, -20).h(1.0F, -58).anchor(0.5F, 0.0F);
        this.scroll.getFlex().w.max = 480;

        // --- Empty state: says where to go instead of leaving a blank page ---
        UILabel emptyTitle = MocapUiTheme.label(L10n.lang("bbsmocap.setup.nodevice"), MocapUiTheme.TEXT_PRIMARY);
        emptyTitle.labelAnchor(0.5F, 0.5F);
        UIButton openSetupBtn = MocapUiTheme.primaryButton(L10n.lang("bbsmocap.config.open_setup"), (b) ->
            this.dashboard.setPanel(this.dashboard.getPanel(UIMocapSetupPanel.class))
        );
        openSetupBtn.h(20);
        this.emptyState = new UIElement();
        this.emptyState.relative(this).x(0.5F).y(0.5F, 10).w(260).anchor(0.5F, 0.5F);
        this.emptyState.column(8).vertical().stretch();
        this.emptyState.add(
            emptyTitle,
            MocapUiTheme.hint(L10n.lang("bbsmocap.config.empty_hint")).textAnchorX(0.5F),
            openSetupBtn
        );

        // --- General Card ---
        this.generalCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.general"));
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
        this.kinectCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.config.kinect.header"));
        this.tiltLabel = MocapUiTheme.label(L10n.lang("bbsmocap.config.kinect.tilt").format("0"), MocapUiTheme.TEXT_SECONDARY);
        UIElement tiltDial = new UITiltDial();
        tiltDial.w(26);
        UIElement tiltHeader = UI.row(4, this.tiltLabel, tiltDial);
        tiltHeader.h(26);
        this.tiltLabel.h(26);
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
        this.ledBtn = MocapUiTheme.select(L10n.lang("bbsmocap.config.kinect.led"), (b) -> this.openLedMenu());
        this.ledBtn.h(20);
        this.kinectCard.add(tiltHeader, tiltRow, this.depth3dToggle, this.ledBtn);

        // --- Smartphone Card ---
        this.phoneCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.config.phone.header"));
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

        this.phoneResBtn = MocapUiTheme.select(L10n.lang("bbsmocap.config.resolution"), (b) -> this.openResolutionMenu());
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
        this.usbCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.config.webcam.header"));
        this.usbResBtn = MocapUiTheme.select(L10n.lang("bbsmocap.config.resolution"), (b) -> this.openResolutionMenu());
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
        this.videoFileCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.video.header"));
        this.videoPathBox = MocapUiTheme.textbox((txt) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.setVideoPath(txt);
            }
        });
        this.videoPathBox.h(20);

        this.videoBrowseBtn = MocapUiTheme.button(L10n.lang("bbsmocap.video.browse"), (b) -> {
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

        this.videoTimeLabel = MocapUiTheme.status(IKey.raw("0:00.0 / 0:00.0"), MocapUiTheme.TEXT_SECONDARY);
        this.videoTimeLabel.h(16);

        this.videoFileCard.add(
            this.videoPathBox, this.videoBrowseBtn, vidCtrlRow,
            this.videoLoopToggle, this.videoSpeedTrackpad, this.videoTimeLabel
        );

        // --- Optional Virtual Device Card ---
        this.virtualCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.config.virtual.header"));
        this.virtualMotionBtn = MocapUiTheme.select(L10n.lang("bbsmocap.config.motion"), (b) -> this.openMotionMenu());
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

        this.envCaptureBtn = MocapUiTheme.primaryButton(L10n.lang("bbsmocap.config.envcapture"), (b) -> this.startEnvironmentCapture());
        this.envCaptureBtn.h(20);

        this.envStatusLabel = MocapUiTheme.status(L10n.lang("bbsmocap.config.envready"), MocapUiTheme.ACCENT_AMBER);
        this.envStatusLabel.h(16);
        this.envCard.add(
            MocapUiTheme.hint(L10n.lang("bbsmocap.config.env_hint")),
            this.envDelay, this.envCaptureBtn, this.envStatusLabel
        );

        // --- AI Engine, Floor Detection & NVIDIA Maxine Card ---
        this.aiCard = MocapUiTheme.card(MocapUiTheme.ACCENT_TEAL, L10n.lang("bbsmocap.config.ai.header"));
        this.aiEngineBtn = MocapUiTheme.select(L10n.lang("bbsmocap.config.ai.engine"), (b) -> this.openAiEngineMenu());
        this.aiEngineBtn.h(20);

        this.floorToggle = MocapUiTheme.toggle(
            L10n.lang("bbsmocap.config.ai.floor"),
            BBSMocapAddon.isFloorDetectionEnabled(),
            (t) -> BBSMocapAddon.setFloorDetectionEnabled(t.getValue())
        );
        this.floorToggle.h(20);

        this.floorStatusLabel = MocapUiTheme.status(L10n.lang("bbsmocap.config.ai.floor_wait"), MocapUiTheme.TEXT_SECONDARY);

        this.aiStatusLabel = MocapUiTheme.status(L10n.lang("bbsmocap.config.ai.nv_nogpu"), MocapUiTheme.TEXT_SECONDARY);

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

        this.aiCard.add(this.aiEngineBtn, this.aiStatusLabel, nvRow, this.floorToggle, this.floorStatusLabel);

        // Mandatory step, then the device itself, then shared settings
        this.scroll.add(
            this.envCard,
            this.videoFileCard,
            this.kinectCard,
            this.phoneCard,
            this.usbCard,
            this.virtualCard,
            this.generalCard,
            this.aiCard
        );

        this.add(this.titleLabel, this.deviceLabel, this.scroll, this.emptyState);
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
        this.scroll.setVisible(active != null);
        this.emptyState.setVisible(active == null);
        if (active == null) {
            this.deviceLabel.set(L10n.lang("bbsmocap.setup.nodevice"), MocapUiTheme.TEXT_SECONDARY);
            return;
        }

        boolean connected = active.isConnected();
        String category = L10n.lang("bbsmocap.category." + active.getCategory().name().toLowerCase(Locale.ROOT)).get();
        String state = L10n.lang(connected ? "bbsmocap.setup.connected" : "bbsmocap.setup.disconnected").get();
        this.deviceLabel.set(
            MocapUiTheme.hasGenericName(active)
                ? L10n.lang("bbsmocap.config.device_short").format(MocapUiTheme.deviceName(active), state)
                : L10n.lang("bbsmocap.config.device").format(active.getDeviceName(), category, state),
            connected ? MocapUiTheme.ACCENT_TEAL : MocapUiTheme.TEXT_SECONDARY
        );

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
        this.aiEngineBtn.setValue(L10n.lang("bbsmocap.config.ai." + currentEngine));

        this.groundLockToggle.setValue(BBSMocapAddon.isGroundLockEnabled());

        if (active.isFloorDetected()) {
            this.floorStatusLabel.set(L10n.lang("bbsmocap.config.ai.floor_active")
                .format(String.format(Locale.ROOT, "%.1f", active.getCameraTiltDeg())), MocapUiTheme.ACCENT_TEAL);
        } else {
            this.floorStatusLabel.set(L10n.lang("bbsmocap.config.ai.floor_wait"), MocapUiTheme.TEXT_SECONDARY);
        }

        String gpu = NvidiaMaxinePoseEstimator.getDetectedGpuName();
        if (NvidiaMaxinePoseEstimator.isSdkAvailable()) {
            this.aiStatusLabel.set(L10n.lang("bbsmocap.config.ai.nv_ready")
                .format(gpu.isEmpty() ? "NVIDIA RTX" : gpu), MocapUiTheme.ACCENT_TEAL);
        } else if (!gpu.isEmpty()) {
            this.aiStatusLabel.set(L10n.lang("bbsmocap.config.ai.nv_missing").format(gpu), MocapUiTheme.ACCENT_AMBER);
        } else {
            this.aiStatusLabel.set(L10n.lang("bbsmocap.config.ai.nv_nogpu"), MocapUiTheme.TEXT_SECONDARY);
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
                this.ledBtn.setValue(L10n.lang("bbsmocap.config.kinect.led_" + ledIdx));
            } else if (active instanceof SmartphoneMocapDevice phone) {
                this.phoneLensBtn.label = L10n.lang("bbsmocap.config.phone.lens_value").format(phone.getCurrentLensLabel());
                String facing = cfg.getString("camera_facing", "environment");
                this.phoneFacingBtn.label = L10n.lang("user".equals(facing) ? "bbsmocap.config.phone.front" : "bbsmocap.config.phone.rear");
                this.phoneResBtn.setValue(IKey.raw(cfg.getString("resolution", "640x480")));
            } else if (active instanceof WebcamMocapDevice) {
                this.usbCard.setTitle(L10n.lang(
                    cat == MocapDevice.DeviceCategory.OTHER_USB ? "bbsmocap.config.otherusb.header" : "bbsmocap.config.webcam.header"
                ));
                this.usbResBtn.setValue(IKey.raw(cfg.getString("resolution", "640x480")));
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
                this.videoTimeLabel.setProgress(vf.getProgressRatio());
                this.videoTimeLabel.color(vf.isPaused() ? MocapUiTheme.TEXT_SECONDARY : MocapUiTheme.ACCENT_AMBER);
            } else if (cat == MocapDevice.DeviceCategory.VIRTUAL) {
                this.virtualMotionBtn.setValue(L10n.lang("bbsmocap.config.motion." + cfg.getString("motion_type", "walk")));
            }
        }

        this.envCaptureBtn.setPrimary(!active.isEnvironmentCaptured());
        this.envCaptureBtn.setEnabled(connected && !active.isEnvironmentCapturing());
        this.envStatusLabel.setProgress(-1.0f);
        if (!connected) {
            this.envCaptureBtn.label = L10n.lang("bbsmocap.config.envcapture");
            this.envStatusLabel.set(L10n.lang("bbsmocap.config.envneedconnect"), MocapUiTheme.TEXT_SECONDARY);
        } else if (active.isEnvironmentCountdownActive()) {
            int secs = active.getEnvironmentCountdownSeconds();
            this.envCaptureBtn.label = L10n.lang("bbsmocap.config.envcancel").format(secs);
            this.envStatusLabel.set(L10n.lang("bbsmocap.config.envcountdown").format(secs), MocapUiTheme.ACCENT_AMBER);
            this.envStatusLabel.setProgress(active.getEnvironmentCountdownProgress());
        } else if (active.isEnvironmentCapturing()) {
            int pct = Math.max(0, Math.min(100, Math.round(active.getEnvironmentCaptureProgress() * 100.0f)));
            this.envCaptureBtn.label = L10n.lang("bbsmocap.config.envcapturing");
            this.envStatusLabel.set(L10n.lang("bbsmocap.config.envcapturing_pct").format(pct), MocapUiTheme.ACCENT_AMBER);
            this.envStatusLabel.setProgress(active.getEnvironmentCaptureProgress());
        } else if (active.isEnvironmentCaptured()) {
            this.envCaptureBtn.label = L10n.lang("bbsmocap.config.envrecapture");
            this.envStatusLabel.set(L10n.lang("bbsmocap.config.envdone"), MocapUiTheme.ACCENT_TEAL);
        } else {
            this.envCaptureBtn.label = L10n.lang("bbsmocap.config.envcapture");
            this.envStatusLabel.set(L10n.lang("bbsmocap.config.envready"), MocapUiTheme.ACCENT_AMBER);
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
        MocapUiTheme.drawWindowHeader(context.batcher, this.area, MocapUiTheme.HEADER_HEIGHT);
        super.render(context);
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

    private void openMotionMenu() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || active.getConfig() == null) {
            return;
        }
        String current = active.getConfig().getString("motion_type", "walk");
        this.getContext().replaceContextMenu((menu) -> {
            for (String motion : MOTION_TYPES) {
                menu.action(Icons.PLAYER, L10n.lang("bbsmocap.config.motion." + motion), motion.equals(current),
                    () -> active.getConfig().set("motion_type", motion));
            }
        });
    }

    private void openResolutionMenu() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || active.getConfig() == null) {
            return;
        }
        String current = active.getConfig().getString("resolution", "640x480");
        this.getContext().replaceContextMenu((menu) -> {
            for (String resolution : RESOLUTIONS) {
                menu.action(Icons.CAMERA, IKey.raw(resolution), resolution.equals(current), () -> {
                    if (active instanceof SmartphoneMocapDevice phone) {
                        phone.setResolution(resolution);
                    } else if (active instanceof WebcamMocapDevice cam) {
                        cam.setResolution(resolution);
                    }
                });
            }
        });
    }

    private void openLedMenu() {
        if (!(this.manager.getActiveDevice() instanceof KinectMocapDevice kinect)) {
            return;
        }
        int current = kinect.getConfig().getInt("led_mode", 1);
        this.getContext().replaceContextMenu((menu) -> {
            for (int i = 0; i < 7; i++) {
                int mode = i;
                menu.action(Icons.LIGHT, L10n.lang("bbsmocap.config.kinect.led_" + mode), mode == current,
                    () -> kinect.setLedMode(mode));
            }
        });
    }

    private void startEnvironmentCapture() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || !active.isConnected()) {
            return;
        }
        if (active.isEnvironmentCountdownActive()) {
            active.cancelEnvironmentCapture();
            return;
        }
        int delay = (int) Math.round(this.envDelay.getValue());
        active.startEnvironmentCaptureWithDelay(delay);
    }

    private void openAiEngineMenu() {
        String current = BBSMocapAddon.getAiEngine();
        this.getContext().replaceContextMenu((menu) -> {
            for (String engine : AI_ENGINES) {
                menu.action(Icons.PROCESSOR, L10n.lang("bbsmocap.config.ai." + engine), engine.equals(current), () -> {
                    BBSMocapAddon.setAiEngine(engine);
                    if (this.manager.getActiveDevice() instanceof VideoCaptureDeviceBase vdb) {
                        vdb.reloadAiEngine();
                    }
                });
            }
        });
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

    private static class UITiltDial extends UIElement {
        @Override
        public void render(UIContext context) {
            if (MocapDeviceManager.getInstance().getActiveDevice() instanceof KinectMocapDevice kinect) {
                MocapUiTheme.drawTiltDial(
                    context.batcher, this.area.mx(), this.area.my(), 12.0f, (float) kinect.getMotorAngle()
                );
            }
            super.render(context);
        }
    }
}
