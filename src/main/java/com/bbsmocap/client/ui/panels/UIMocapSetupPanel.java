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
    private final UILabel statusLabel;
    private final UIScrollView leftColumn;

    // Source card
    private final UIButton deviceDropdown;
    private final UIIcon refreshButton;
    private final UIButton connectButton;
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
    private final UIButton quickEnvBtn;
    private final UILabel calibStatusLabel;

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

    private final UIMocapSkeletonView previewView;

    private MocapDevice lastObservedDevice;
    private volatile boolean refreshingDevices;

    public UIMocapSetupPanel(UIDashboard dashboard) {
        super(dashboard);
        this.manager = MocapDeviceManager.getInstance();
        VideoFileMocapDevice.ensureRegistered();

        this.titleLabel = UI.label(L10n.lang("bbsmocap.setup.title")).color(MocapUiTheme.TEXT_PRIMARY);
        this.titleLabel.relative(this).xy(42, 12).w(232).h(14);

        this.statusLabel = UI.label(L10n.lang("bbsmocap.setup.disconnected")).color(MocapUiTheme.TEXT_SECONDARY);
        this.statusLabel.relative(this).xy(284, 12).w(1.0F, -298).h(14);

        this.leftColumn = new UIScrollView();
        this.leftColumn.relative(this).xy(10, 48).w(276).h(1.0F, -58);
        this.leftColumn.column(8).vertical().stretch().scroll();

        // Card 1: Source
        MocapUiTheme.UICard sourceCard = MocapUiTheme.card(MocapUiTheme.ACCENT_BLUE, L10n.lang("bbsmocap.ui.card.source"));
        this.deviceDropdown = MocapUiTheme.button(L10n.lang("bbsmocap.setup.select_device"), (btn) -> this.openDeviceDropdown());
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
        this.videoCard = MocapUiTheme.card(MocapUiTheme.ACCENT_VIOLET, L10n.lang("bbsmocap.video.header"));
        this.videoPathBox = MocapUiTheme.textbox((txt) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.setVideoPath(txt);
            }
        });
        this.videoPathBox.h(20);
        this.browseVideoBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.video.browse"), 0xFFB45309, (btn) -> {
            if (this.manager.getActiveDevice() instanceof VideoFileMocapDevice vf) {
                vf.browseVideoAsync();
            }
        });
        this.browseVideoBtn.h(20);
        this.videoCard.add(this.videoPathBox, this.browseVideoBtn);
        this.videoCard.setVisible(false);

        // Card 2: Calibration (T-Pose Zero + Quick Environment Capture)
        MocapUiTheme.UICard calibCard = MocapUiTheme.card(MocapUiTheme.ACCENT_EMERALD, L10n.lang("bbsmocap.ui.card.calibration"));
        this.neutralCalibBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.calib.zero"), 0xFF0F766E, (b) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null) {
                active.requestNeutralCalibration();
            }
        });
        this.neutralCalibBtn.h(20);

        this.resetZeroBtn = MocapUiTheme.button(L10n.lang("bbsmocap.calib.reset"), (b) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null) {
                active.resetNeutralCalibration();
            }
        });
        this.resetZeroBtn.h(20);
        UIElement zeroRow = UI.row(4, this.neutralCalibBtn, this.resetZeroBtn);
        zeroRow.h(20);

        this.quickEnvBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.config.envcapture"), 0xFFB45309, (b) -> {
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

        this.calibStatusLabel = UI.label(L10n.lang("bbsmocap.calib.not_zeroed")).color(MocapUiTheme.TEXT_SECONDARY);
        this.calibStatusLabel.h(14);
        calibCard.add(zeroRow, this.quickEnvBtn, this.calibStatusLabel);

        // Card 3: Quick Image Tuning
        this.quickCard = MocapUiTheme.card(MocapUiTheme.ACCENT_BLUE, L10n.lang("bbsmocap.setup.quick"));
        this.brightness = this.createQuickTrackpad("brightness");
        this.contrast = this.createQuickTrackpad("contrast");
        this.saturation = this.createQuickTrackpad("saturation");
        this.quickCard.add(this.brightness, this.contrast, this.saturation);

        // Card 4: Live Telemetry
        this.statsCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.telemetry"));
        this.fpsLabel = UI.label(L10n.lang("bbsmocap.setup.fps").format("0")).color(MocapUiTheme.TEXT_PRIMARY);
        this.fpsLabel.h(14);
        this.timeLabel = UI.label(L10n.lang("bbsmocap.setup.time").format("0")).color(MocapUiTheme.TEXT_SECONDARY);
        this.timeLabel.h(14);
        this.qualityLabel = UI.label(L10n.lang("bbsmocap.setup.quality").format("0")).color(MocapUiTheme.ACCENT_EMERALD);
        this.qualityLabel.h(14);
        this.statsCard.add(this.fpsLabel, this.timeLabel, this.qualityLabel);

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

        if (this.refreshingDevices && (active == null || !active.isStreaming())) {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.scanning");
            this.statusLabel.color(MocapUiTheme.ACCENT_BLUE);
        } else if (active == null) {
            this.deviceDropdown.label = L10n.lang("bbsmocap.setup.select_device");
            this.statusLabel.label = L10n.lang("bbsmocap.setup.nodevice");
            this.statusLabel.color(MocapUiTheme.TEXT_SECONDARY);
            this.connectButton.label = L10n.lang("bbsmocap.setup.connect");
            this.swapCamerasButton.setVisible(false);
            this.quickEnvBtn.setVisible(false);
            this.calibStatusLabel.label = L10n.lang("bbsmocap.calib.not_zeroed");
        } else {
            String suffix = active.isConnected() ? " *" : "";
            this.deviceDropdown.label = IKey.raw(active.getDeviceName() + suffix + " v");
            if (this.swapCamerasButton.isVisible() != active.hasSecondaryPreview()) {
                this.swapCamerasButton.setVisible(active.hasSecondaryPreview());
                this.leftColumn.resize();
            }

            boolean conn = active.isConnected() || active.getStatus() == MocapDevice.DeviceStatus.CONNECTING;
            this.connectButton.label = L10n.lang(conn ? "bbsmocap.setup.disconnect" : "bbsmocap.setup.connect");
            this.connectButton.color(conn ? 0xFF991B1B : MocapUiTheme.ACCENT_BLUE_BOT);

            if (active.getStatus() == MocapDevice.DeviceStatus.ERROR) {
                this.statusLabel.label = L10n.lang("bbsmocap.setup.error").format(active.getErrorMessage());
                this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
            } else if (active.isDownloadingModel()) {
                this.statusLabel.label = L10n.lang("bbsmocap.setup.downloading")
                    .format(Math.round(active.getModelDownloadProgress() * 100));
                this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
            } else if (active.isStreaming()) {
                boolean ready = active.isEnvironmentCaptured() || !active.requiresEnvironmentCapture();
                this.statusLabel.label = L10n.lang(ready ? "bbsmocap.setup.streaming" : "bbsmocap.setup.connected_need_env");
                this.statusLabel.color(ready ? MocapUiTheme.ACCENT_EMERALD : MocapUiTheme.ACCENT_AMBER);
            } else if (active.getStatus() == MocapDevice.DeviceStatus.CONNECTING) {
                this.statusLabel.label = L10n.lang("bbsmocap.setup.connecting");
                this.statusLabel.color(MocapUiTheme.ACCENT_BLUE);
            } else {
                this.statusLabel.label = L10n.lang("bbsmocap.setup.disconnected");
                this.statusLabel.color(MocapUiTheme.TEXT_SECONDARY);
            }

            boolean needEnv = active.isConnected() && active.requiresEnvironmentCapture();
            if (this.quickEnvBtn.isVisible() != needEnv) {
                this.quickEnvBtn.setVisible(needEnv);
                this.leftColumn.resize();
            }
            if (needEnv) {
                if (active.isEnvironmentCountdownActive()) {
                    this.quickEnvBtn.label = L10n.lang("bbsmocap.config.envcancel").format(active.getEnvironmentCountdownSeconds());
                } else {
                    this.quickEnvBtn.label = L10n.lang("bbsmocap.config.envcapture");
                }
            }

            if (active.isNeutralCalibrated()) {
                this.calibStatusLabel.label = L10n.lang("bbsmocap.calib.zeroed");
                this.calibStatusLabel.color(MocapUiTheme.ACCENT_EMERALD);
            } else {
                this.calibStatusLabel.label = L10n.lang("bbsmocap.calib.not_zeroed");
                this.calibStatusLabel.color(MocapUiTheme.TEXT_SECONDARY);
            }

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

        boolean showStats = BBSMocapAddon.isShowStatsEnabled();
        if (this.statsCard.isVisible() != showStats) {
            this.statsCard.setVisible(showStats);
            this.leftColumn.resize();
        }
    }

    @Override
    public void render(UIContext context) {
        MocapUiTheme.drawPanelBackdrop(context.batcher, this.area);
        MocapUiTheme.drawWindowHeader(context.batcher, this.area, 38);
        super.render(context);

        MocapDevice active = this.manager.getActiveDevice();
        if (this.statsCard.isVisible() && active != null && this.qualityLabel.area.w > 20) {
            float q = Math.max(0.0f, Math.min(1.0f, active.getTrackingQuality() / 100.0f));
            MocapUiTheme.drawSegmentedQualityBar(
                context.batcher,
                this.qualityLabel.area.x,
                this.qualityLabel.area.ey() + 2,
                this.qualityLabel.area.w,
                6,
                q
            );
        }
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
                    IKey label = IKey.raw(dev.getDeviceName() + (dev.isConnected() ? " (Active)" : ""));
                    menu.action(
                        dev.getCategory() == MocapDevice.DeviceCategory.VIDEO_FILE ? Icons.FILM : Icons.CAMERA,
                        label,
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
        UIOverlay.addOverlay(this.getContext(), new UIPhonePairingOverlay(server), 348, 392);
    }

    private static class UIPhonePairingOverlay extends UIOverlayPanel {
        private final SmartphoneLanServer server;
        private final UILabel statusLabel;
        private final UIButton copyBtn;
        private long copiedUntilMs;

        UIPhonePairingOverlay(SmartphoneLanServer server) {
            super(L10n.lang("bbsmocap.setup.pair_phone"));
            this.server = server;

            String url = server.getLanUrl();
            UILabel urlLabel = UI.label(IKey.raw(url)).color(MocapUiTheme.ACCENT_BLUE);
            urlLabel.relative(this.content).xy(12, 8).w(1.0F, -104).h(20);

            this.copyBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.setup.pair_copy"), 0xFFB45309, (b) -> {
                try {
                    MinecraftClient.getInstance().keyboard.setClipboard(url);
                    this.copiedUntilMs = System.currentTimeMillis() + 2000L;
                    b.label = L10n.lang("bbsmocap.setup.pair_copied");
                } catch (Throwable ignored) {}
            });
            this.copyBtn.relative(this.content).x(1.0F, -88).y(8).wh(76, 20);

            UILabel hintLabel = UI.label(L10n.lang("bbsmocap.setup.pair_hint")).color(MocapUiTheme.TEXT_PRIMARY);
            hintLabel.relative(this.content).xy(12, 34).w(1.0F, -24).h(14);

            UIQrElement qrElement = new UIQrElement(server.getQrMatrix());
            qrElement.relative(this.content).x(0.5F).y(54).anchor(0.5F, 0.0F).wh(232, 232);

            this.statusLabel = UI.label(L10n.lang("bbsmocap.setup.pair_waiting")).color(MocapUiTheme.ACCENT_AMBER);
            this.statusLabel.relative(this.content).xy(12, 294).w(1.0F, -24).h(14);

            UILabel certLabel = UI.label(L10n.lang("bbsmocap.setup.pair_cert")).color(MocapUiTheme.TEXT_SECONDARY);
            certLabel.relative(this.content).xy(12, 314).w(1.0F, -24).h(14);

            this.content.add(urlLabel, this.copyBtn, hintLabel, qrElement, this.statusLabel, certLabel);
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
                this.statusLabel.label = IKey.raw("LAN error: " + (err.isEmpty() ? "server stopped" : err));
                this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
            } else if (connectedPhone != null) {
                this.statusLabel.label = L10n.lang("bbsmocap.setup.pair_connected").format(connectedPhone.getDeviceName());
                this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
            } else {
                this.statusLabel.label = L10n.lang("bbsmocap.setup.pair_waiting");
                this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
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
