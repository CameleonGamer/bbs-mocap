package com.bbsmocap.client.ui.panels;

import com.bbsmocap.client.devices.KinectScanner;
import com.bbsmocap.client.devices.VideoFileMocapDevice;
import com.bbsmocap.client.devices.WebcamScanner;
import com.bbsmocap.client.network.SmartphoneLanServer;
import com.bbsmocap.client.ui.elements.MocapUiTheme;
import com.bbsmocap.client.ui.elements.UIMocapSkeletonView;
import com.bbsmocap.common.BBSMocapAddon;
import com.bbsmocap.common.devices.DeviceConfig;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import com.bbsmocap.common.devices.VirtualMocapDevice;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.dashboard.panels.UIDashboardPanel;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.UIScrollView;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIIcon;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.text.UITextbox;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlay;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlayPanel;
import mchorse.bbs_mod.ui.framework.elements.utils.Batcher2D;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.ui.utils.icons.Icons;
import mchorse.bbs_mod.utils.Direction;
import net.minecraft.client.MinecraftClient;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Standalone desktop-style Mocap Studio Setup workspace.
 */
public class UIMocapSetupPanel extends UIDashboardPanel {

    private final MocapDeviceManager manager;

    private final UILabel titleLabel;
    private final MocapUiTheme.StatusLabel statusLabel;
    private final UIScrollView leftColumn;

    // Source card
    private final MocapUiTheme.SelectButton deviceDropdown;
    private final UIIcon refreshButton;
    private final MocapUiTheme.DesktopButton connectButton;
    private final UIButton pairPhoneButton;
    private final UIButton swapCamerasButton;

    // Offline video selector card
    private final MocapUiTheme.UICard videoCard;
    private final UITextbox videoPathBox;
    private final UIButton browseVideoBtn;
    private String lastVideoPathSeen = "";

    // Calibration card
    private final UIButton neutralCalibBtn;
    private final UIButton resetZeroBtn;
    private final MocapUiTheme.DesktopButton quickEnvBtn;
    private final MocapUiTheme.StatusLabel calibStatusLabel;

    // Quick image card
    private final MocapUiTheme.UICard quickCard;
    private final UITrackpad brightness;
    private final UITrackpad contrast;
    private final UITrackpad saturation;

    // Telemetry card
    private final MocapUiTheme.UICard statsCard;
    private final UILabel fpsLabel;
    private final UILabel timeLabel;
    private final UILabel qualityLabel;
    private final UIElement qualityBar;

    private final UIMocapSkeletonView previewView;

    private MocapDevice lastObservedDevice;
    private volatile boolean refreshingDevices;

    public UIMocapSetupPanel(UIDashboard dashboard) {
        super(dashboard);
        this.manager = MocapDeviceManager.getInstance();
        VideoFileMocapDevice.ensureRegistered();

        this.titleLabel = MocapUiTheme.label(L10n.lang("bbsmocap.setup.title"), MocapUiTheme.TEXT_PRIMARY);
        this.titleLabel.relative(this).xy(42, 7).w(1.0F, -54).h(12);

        this.statusLabel = MocapUiTheme.status(L10n.lang("bbsmocap.setup.disconnected"), MocapUiTheme.TEXT_SECONDARY);
        this.statusLabel.relative(this).xy(42, 20).w(1.0F, -54).h(12);

        this.leftColumn = MocapUiTheme.cardColumn();
        this.leftColumn.relative(this).xy(10, 48).w(276).h(1.0F, -58);

        // Card 1: Source
        MocapUiTheme.UICard sourceCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.source"));
        this.deviceDropdown = MocapUiTheme.select(L10n.lang("bbsmocap.setup.select_device"), (btn) -> this.openDeviceDropdown());
        this.deviceDropdown.h(21);
        this.refreshButton = MocapUiTheme.iconButton(Icons.REFRESH, (btn) -> this.refreshDevices());
        this.refreshButton.wh(21, 21).tooltip(L10n.lang("bbsmocap.setup.refresh"), Direction.RIGHT);
        UIElement devRow = UI.row(4, this.deviceDropdown, this.refreshButton);
        devRow.h(21);

        this.connectButton = MocapUiTheme.primaryButton(L10n.lang("bbsmocap.setup.connect"), (btn) -> this.toggleConnection());
        this.connectButton.h(21);

        this.pairPhoneButton = MocapUiTheme.button(L10n.lang("bbsmocap.setup.pair_phone"), (btn) -> this.openPhonePairingModal());
        this.pairPhoneButton.h(21);
        UIElement connRow = UI.row(4, this.connectButton, this.pairPhoneButton);
        connRow.h(21);

        this.swapCamerasButton = MocapUiTheme.button(L10n.lang("bbsmocap.setup.swap_cameras"), (btn) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null && active.hasSecondaryPreview()) {
                active.swapCameras();
            }
        });
        this.swapCamerasButton.h(20);
        this.swapCamerasButton.setVisible(false);

        sourceCard.add(devRow, connRow, this.swapCamerasButton);

        // Card 1b: Offline Video File selector
        this.videoCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.video.header"));
        this.videoPathBox = MocapUiTheme.textbox((txt) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.setVideoPath(txt);
            }
        });
        this.videoPathBox.h(20);
        this.browseVideoBtn = MocapUiTheme.button(L10n.lang("bbsmocap.video.browse"), (btn) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.browseVideoAsync();
            }
        });
        this.browseVideoBtn.h(20);
        this.videoCard.add(this.videoPathBox, this.browseVideoBtn);
        this.videoCard.setVisible(false);

        // Card 2: Calibration (T-Pose Zero + Quick Environment Capture)
        MocapUiTheme.UICard calibCard = MocapUiTheme.card(MocapUiTheme.ACCENT_TEAL, L10n.lang("bbsmocap.ui.card.calibration"));
        this.neutralCalibBtn = MocapUiTheme.button(L10n.lang("bbsmocap.calib.zero"), (b) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null) {
                active.requestNeutralCalibration();
            }
        });
        this.neutralCalibBtn.h(20);
        this.neutralCalibBtn.tooltip(L10n.lang("bbsmocap.calib.zero_tip"), Direction.RIGHT);

        this.resetZeroBtn = MocapUiTheme.button(L10n.lang("bbsmocap.calib.reset"), (b) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null) {
                active.resetNeutralCalibration();
            }
        });
        this.resetZeroBtn.h(20);
        UIElement zeroRow = UI.row(4, this.neutralCalibBtn, this.resetZeroBtn);
        zeroRow.h(20);

        this.quickEnvBtn = MocapUiTheme.primaryButton(L10n.lang("bbsmocap.config.envcapture"), (b) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null && active.isConnected() && active.requiresEnvironmentCapture()) {
                if (active.isEnvironmentCountdownActive()) {
                    active.cancelEnvironmentCapture();
                } else {
                    active.startEnvironmentCaptureWithDelay(3);
                }
            }
        });
        this.quickEnvBtn.h(20);

        this.calibStatusLabel = MocapUiTheme.status(L10n.lang("bbsmocap.calib.not_zeroed"), MocapUiTheme.TEXT_SECONDARY);
        // Mandatory step first, optional T-pose after
        calibCard.add(this.quickEnvBtn, zeroRow, this.calibStatusLabel);

        // Card 3: Quick Image Tuning
        this.quickCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.setup.quick"));
        this.brightness = this.createQuickTrackpad("brightness");
        this.contrast = this.createQuickTrackpad("contrast");
        this.saturation = this.createQuickTrackpad("saturation");
        this.quickCard.add(this.brightness, this.contrast, this.saturation);

        // Card 4: Live Telemetry
        this.statsCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.telemetry"));
        this.fpsLabel = MocapUiTheme.label(L10n.lang("bbsmocap.setup.fps").format("0"), MocapUiTheme.TEXT_SECONDARY);
        this.timeLabel = MocapUiTheme.label(L10n.lang("bbsmocap.setup.time").format("0"), MocapUiTheme.TEXT_SECONDARY);
        this.qualityLabel = MocapUiTheme.label(L10n.lang("bbsmocap.setup.quality").format("0"), MocapUiTheme.TEXT_SECONDARY);
        this.qualityBar = new UIQualityBar();
        this.qualityBar.h(6);
        this.statsCard.add(this.fpsLabel, this.timeLabel, this.qualityLabel, this.qualityBar);

        this.leftColumn.add(sourceCard, this.videoCard, calibCard, this.quickCard, this.statsCard);

        this.previewView = new UIMocapSkeletonView();
        this.previewView.relative(this).xy(296, 48).w(1.0F, -306).h(1.0F, -58);

        this.add(this.titleLabel, this.statusLabel, this.leftColumn, this.previewView);
    }

    private UITrackpad createQuickTrackpad(String key) {
        UITrackpad trackpad = MocapUiTheme.trackpad((value) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null && active.getConfig() != null) {
                active.getConfig().set(key, (float) value.doubleValue());
            }
        });
        trackpad.h(20);
        trackpad.limit(0, 1).values(0.1, 0.5, 1).setValue(0.5);
        trackpad.forcedLabel(L10n.lang("bbsmocap.setup." + key));
        return trackpad;
    }

    private void syncBuiltInDevices() {
        VideoFileMocapDevice.ensureRegistered();
        boolean wantVirtual = BBSMocapAddon.isVirtualDeviceEnabled();
        MocapDevice existing = this.manager.getDevice(VirtualMocapDevice.DEVICE_ID);
        if (wantVirtual && existing == null) {
            this.manager.registerDevice(new VirtualMocapDevice());
        } else if (!wantVirtual && existing != null) {
            this.manager.unregisterDevice(VirtualMocapDevice.DEVICE_ID);
        }
    }

    @Override
    public void update() {
        super.update();
        this.syncBuiltInDevices();
        this.manager.pollActiveDevice();
        this.refreshButton.setEnabled(!this.refreshingDevices);

        MocapDevice active = this.manager.getActiveDevice();
        if (active != this.lastObservedDevice) {
            this.lastObservedDevice = active;
            this.previewView.setDevice(active);
            this.syncQuickSliders(active);
            if (active instanceof VideoFileMocapDevice vf) {
                String p = vf.getVideoPath();
                this.lastVideoPathSeen = p;
                this.videoPathBox.setText(p);
            }
            this.leftColumn.resize();
        }

        boolean isVideo = active instanceof VideoFileMocapDevice;
        if (this.videoCard.isVisible() != isVideo) {
            this.videoCard.setVisible(isVideo);
            this.leftColumn.resize();
        }
        if (isVideo) {
            VideoFileMocapDevice vf = (VideoFileMocapDevice) active;
            String curPath = vf.getVideoPath();
            if (!curPath.equals(this.lastVideoPathSeen)) {
                this.lastVideoPathSeen = curPath;
                this.videoPathBox.setText(curPath);
            }
        }

        boolean conn = active != null
            && (active.isConnected() || active.getStatus() == MocapDevice.DeviceStatus.CONNECTING);
        boolean live = active != null && active.isStreaming();
        boolean needEnv = active != null && active.isConnected() && active.requiresEnvironmentCapture();

        this.deviceDropdown.label = active == null
            ? L10n.lang("bbsmocap.setup.select_device")
            : IKey.raw(active.getDeviceName());
        this.deviceDropdown.setDot(active == null ? 0 : statusColor(active));
        this.connectButton.label = L10n.lang(conn ? "bbsmocap.setup.disconnect" : "bbsmocap.setup.connect");
        this.connectButton.setPrimary(active != null && !conn);
        this.connectButton.setEnabled(active != null);
        this.neutralCalibBtn.setEnabled(live);
        this.resetZeroBtn.setEnabled(active != null && active.isNeutralCalibrated());

        boolean dual = active != null && active.hasSecondaryPreview();
        if (this.swapCamerasButton.isVisible() != dual) {
            this.swapCamerasButton.setVisible(dual);
            this.leftColumn.resize();
        }
        if (this.quickEnvBtn.isVisible() != needEnv) {
            this.quickEnvBtn.setVisible(needEnv);
            this.leftColumn.resize();
        }

        if (this.refreshingDevices && !live) {
            this.statusLabel.set(L10n.lang("bbsmocap.setup.scanning"), MocapUiTheme.ACCENT_AMBER);
        } else if (active == null) {
            this.statusLabel.set(L10n.lang("bbsmocap.setup.nodevice"), MocapUiTheme.TEXT_SECONDARY);
        } else if (active.getStatus() == MocapDevice.DeviceStatus.ERROR) {
            this.statusLabel.set(errorText(active), MocapUiTheme.TEXT_ERROR);
        } else if (active.isDownloadingModel()) {
            this.statusLabel.set(
                L10n.lang("bbsmocap.setup.downloading").format(Math.round(active.getModelDownloadProgress() * 100)),
                MocapUiTheme.ACCENT_AMBER
            );
        } else if (live) {
            boolean ready = active.isEnvironmentCaptured() || !active.requiresEnvironmentCapture();
            this.statusLabel.set(
                L10n.lang(ready ? "bbsmocap.setup.streaming" : "bbsmocap.setup.connected_need_env"),
                ready ? MocapUiTheme.ACCENT_TEAL : MocapUiTheme.ACCENT_AMBER
            );
        } else if (active.getStatus() == MocapDevice.DeviceStatus.CONNECTING) {
            this.statusLabel.set(L10n.lang("bbsmocap.setup.connecting"), MocapUiTheme.ACCENT_AMBER);
        } else if (active.isConnected()) {
            this.statusLabel.set(L10n.lang("bbsmocap.setup.connected"), MocapUiTheme.ACCENT_TEAL);
        } else {
            this.statusLabel.set(L10n.lang("bbsmocap.setup.disconnected"), MocapUiTheme.TEXT_SECONDARY);
        }

        if (needEnv) {
            if (active.isEnvironmentCountdownActive()) {
                this.quickEnvBtn.label = L10n.lang("bbsmocap.config.envcancel").format(active.getEnvironmentCountdownSeconds());
            } else {
                this.quickEnvBtn.label = L10n.lang(
                    active.isEnvironmentCaptured() ? "bbsmocap.config.envrecapture" : "bbsmocap.config.envcapture"
                );
            }
            this.quickEnvBtn.setPrimary(!active.isEnvironmentCaptured());
            this.quickEnvBtn.setEnabled(!active.isEnvironmentCapturing());
        }

        boolean zeroed = active != null && active.isNeutralCalibrated();
        this.calibStatusLabel.set(
            L10n.lang(zeroed ? "bbsmocap.calib.zeroed" : "bbsmocap.calib.not_zeroed"),
            zeroed ? MocapUiTheme.ACCENT_TEAL : MocapUiTheme.TEXT_SECONDARY
        );

        if (live) {
            this.fpsLabel.label = L10n.lang("bbsmocap.setup.fps").format(active.getFPS());
            this.timeLabel.label = L10n.lang("bbsmocap.setup.time").format(Math.round(active.getProcessingTime()));
            this.qualityLabel.label = L10n.lang("bbsmocap.setup.quality").format(Math.round(active.getTrackingQuality()));
        }

        boolean showQuick = active != null
            && active.isConnected()
            && active.getCategory() != MocapDevice.DeviceCategory.VIRTUAL
            && active.getCategory() != MocapDevice.DeviceCategory.VIDEO_FILE;
        if (this.quickCard.isVisible() != showQuick) {
            this.quickCard.setVisible(showQuick);
            this.leftColumn.resize();
        }

        boolean showStats = BBSMocapAddon.isShowStatsEnabled() && live;
        if (this.statsCard.isVisible() != showStats) {
            this.statsCard.setVisible(showStats);
            this.leftColumn.resize();
        }
    }

    private static int statusColor(MocapDevice device) {
        if (device.getStatus() == MocapDevice.DeviceStatus.ERROR) {
            return MocapUiTheme.TEXT_ERROR;
        }
        if (device.getStatus() == MocapDevice.DeviceStatus.CONNECTING) {
            return MocapUiTheme.ACCENT_AMBER;
        }
        return device.isConnected() ? MocapUiTheme.ACCENT_TEAL : MocapUiTheme.TEXT_DISABLED;
    }

    private static IKey errorText(MocapDevice device) {
        String message = device.getErrorMessage();
        return message == null || message.isBlank()
            ? L10n.lang("bbsmocap.setup.error_unknown")
            : L10n.lang("bbsmocap.setup.error").format(message);
    }

    @Override
    public void render(UIContext context) {
        MocapUiTheme.drawPanelBackdrop(context.batcher, this.area);
        MocapUiTheme.drawWindowHeader(context.batcher, this.area, MocapUiTheme.HEADER_HEIGHT);
        super.render(context);
    }

    private void syncQuickSliders(MocapDevice device) {
        if (device == null || device.getConfig() == null) {
            return;
        }
        DeviceConfig cfg = device.getConfig();
        this.brightness.setValue(cfg.getFloat("brightness", 0.5f));
        this.contrast.setValue(cfg.getFloat("contrast", 0.5f));
        this.saturation.setValue(cfg.getFloat("saturation", 0.5f));
    }

    private void openDeviceDropdown() {
        List<MocapDevice> devices = this.manager.getAllDevicesSorted();
        this.getContext().replaceContextMenu((menu) -> {
            if (devices.isEmpty()) {
                menu.action(Icons.WARNING, L10n.lang("bbsmocap.setup.nodevice"), () -> {});
            } else {
                for (MocapDevice dev : devices) {
                    IKey label = IKey.raw(dev.getDeviceName());
                    menu.action(
                        dev.getCategory() == MocapDevice.DeviceCategory.VIDEO_FILE ? Icons.FILM : Icons.CAMERA,
                        label,
                        dev == this.manager.getActiveDevice(),
                        () -> {
                            this.manager.setActiveDevice(dev);
                            this.syncQuickSliders(dev);
                        }
                    );
                }
            }
            menu.action(Icons.REFRESH, L10n.lang("bbsmocap.setup.refresh"), this::refreshDevices);
        });
    }

    private void refreshDevices() {
        if (this.refreshingDevices) {
            return;
        }
        this.refreshingDevices = true;
        VideoFileMocapDevice.ensureRegistered();
        CompletableFuture.runAsync(() -> {
            try {
                WebcamScanner.getInstance().scanNow();
                KinectScanner.getInstance().scanNow();
            } finally {
                this.refreshingDevices = false;
            }
        });
    }

    private void toggleConnection() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null) {
            return;
        }
        if (active.isConnected() || active.getStatus() == MocapDevice.DeviceStatus.CONNECTING) {
            this.manager.disconnectDevice(active.getDeviceId());
        } else {
            this.manager.connectDevice(active.getDeviceId());
        }
    }

    private void openPhonePairingModal() {
        SmartphoneLanServer server = SmartphoneLanServer.getInstance();
        if (!server.isRunning()) {
            server.start();
        }
        UIOverlay.addOverlay(this.getContext(), new UIPhonePairingOverlay(server), 468, 262);
    }

    private static class UIQualityBar extends UIElement {
        @Override
        public void render(UIContext context) {
            MocapDevice active = MocapDeviceManager.getInstance().getActiveDevice();
            float quality = active != null ? active.getTrackingQuality() / 100.0f : 0.0f;
            MocapUiTheme.drawSegmentedQualityBar(
                context.batcher, this.area.x, this.area.y, this.area.w, this.area.h, quality
            );
            super.render(context);
        }
    }

    /** QR code on the left, the three steps and the address on the right: fits a 360 px high window. */
    private static class UIPhonePairingOverlay extends UIOverlayPanel {
        private static final int QR = 216;

        private final SmartphoneLanServer server;
        private final MocapUiTheme.StatusLabel statusLabel;
        private final UIButton copyBtn;
        private long copiedUntilMs;

        UIPhonePairingOverlay(SmartphoneLanServer server) {
            super(L10n.lang("bbsmocap.setup.pair_title"));
            this.server = server;
            this.resizable(468, 262);

            String url = server.getLanUrl();

            UIQrElement qrElement = new UIQrElement(server.getQrMatrix());
            qrElement.relative(this.content).xy(12, 12).wh(QR, QR);

            // Wrapped: with its pairing token the address is longer than the column
            UIElement urlLabel = MocapUiTheme.hint(IKey.raw(url)).color(MocapUiTheme.ACCENT_AMBER, false);
            this.copyBtn = MocapUiTheme.button(L10n.lang("bbsmocap.setup.pair_copy"), (b) -> {
                try {
                    MinecraftClient.getInstance().keyboard.setClipboard(url);
                    this.copiedUntilMs = System.currentTimeMillis() + 2000L;
                    b.label = L10n.lang("bbsmocap.setup.pair_copied");
                } catch (Throwable ignored) {}
            });
            this.copyBtn.h(20);

            this.statusLabel = MocapUiTheme.status(L10n.lang("bbsmocap.setup.pair_waiting"), MocapUiTheme.ACCENT_AMBER);

            UIElement steps = new UIElement();
            steps.relative(this.content).xy(QR + 26, 14).w(1.0F, -QR - 38);
            steps.column(10).vertical().stretch();
            steps.add(
                MocapUiTheme.hint(L10n.lang("bbsmocap.setup.pair_step1")).color(MocapUiTheme.TEXT_PRIMARY, false),
                MocapUiTheme.hint(L10n.lang("bbsmocap.setup.pair_step2")).color(MocapUiTheme.TEXT_PRIMARY, false),
                urlLabel,
                this.copyBtn,
                MocapUiTheme.hint(L10n.lang("bbsmocap.setup.pair_step3")).color(MocapUiTheme.TEXT_PRIMARY, false),
                this.statusLabel
            );

            this.content.add(qrElement, steps);
            this.markContainer();
        }

        @Override
        protected void renderBackground(UIContext context) {
            super.renderBackground(context);
            MocapUiTheme.drawPanelBackdrop(context.batcher, this.content.area);
        }

        @Override
        public void render(UIContext context) {
            if (this.copiedUntilMs > 0L && System.currentTimeMillis() > this.copiedUntilMs) {
                this.copiedUntilMs = 0L;
                this.copyBtn.label = L10n.lang("bbsmocap.setup.pair_copy");
            }
            MocapDevice connectedPhone = null;
            for (MocapDevice dev : MocapDeviceManager.getInstance().getAllDevicesSorted()) {
                if (dev.getCategory() == MocapDevice.DeviceCategory.SMARTPHONE_LAN) {
                    connectedPhone = dev;
                    break;
                }
            }
            if (!this.server.isRunning()) {
                String err = this.server.getLastError();
                this.statusLabel.set(
                    err.isEmpty()
                        ? L10n.lang("bbsmocap.setup.pair_stopped")
                        : L10n.lang("bbsmocap.setup.pair_error").format(err),
                    MocapUiTheme.TEXT_ERROR
                );
            } else if (connectedPhone != null) {
                this.statusLabel.set(
                    L10n.lang("bbsmocap.setup.pair_connected").format(connectedPhone.getDeviceName()),
                    MocapUiTheme.ACCENT_TEAL
                );
            } else {
                this.statusLabel.set(L10n.lang("bbsmocap.setup.pair_waiting"), MocapUiTheme.ACCENT_AMBER);
            }
            super.render(context);
        }
    }

    private static class UIQrElement extends UIElement {
        private final boolean[][] matrix;

        UIQrElement(boolean[][] matrix) {
            this.matrix = matrix;
        }

        @Override
        public void render(UIContext context) {
            super.render(context);
            if (this.area.w <= 0 || this.area.h <= 0) {
                return;
            }
            Batcher2D b = context.batcher;
            // Solid crisp white background with full border so quiet zone stays clean
            b.box(this.area.x, this.area.y, this.area.ex(), this.area.ey(), 0xFFFFFFFF);
            b.outline(this.area.x - 1, this.area.y - 1, this.area.ex() + 1, this.area.ey() + 1, MocapUiTheme.CARD_BORDER_LIGHT);
            if (this.matrix == null || this.matrix.length == 0) {
                return;
            }
            int size = this.matrix.length;
            // ISO/IEC 18004 standard 4-module quiet zone for reliable phone scanning
            int quiet = 4;
            int total = size + quiet * 2;
            int cell = Math.max(1, Math.min(this.area.w, this.area.h) / total);
            int drawSize = cell * total;
            int ox = this.area.x + (this.area.w - drawSize) / 2;
            int oy = this.area.y + (this.area.h - drawSize) / 2;

            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (this.matrix[y][x]) {
                        int rx = ox + (x + quiet) * cell;
                        int ry = oy + (y + quiet) * cell;
                        b.box(rx, ry, rx + cell, ry + cell, 0xFF000000);
                    }
                }
            }
        }
    }
}
