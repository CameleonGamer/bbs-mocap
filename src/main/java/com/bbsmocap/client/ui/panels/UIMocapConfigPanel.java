package com.bbsmocap.client.ui.panels;

import com.bbsmocap.common.devices.DeviceConfig;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.dashboard.panels.UIDashboardPanel;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;

/**
 * Mocap Config menu.
 *
 * Groups the advanced parameters of the selected device. Each category of
 * parameters only appears when the matching device is detected. Also
 * contains the environment capture tool.
 */
public class UIMocapConfigPanel extends UIDashboardPanel {

    private static final String[] MOTION_TYPES = {"idle", "walk", "run"};

    private final MocapDeviceManager manager;

    private final UILabel titleLabel;
    private final UILabel deviceLabel;
    private final UILabel frequencyLabel;
    private final UITrackpad frequency;
    private final UILabel motionLabel;
    private final UIButton motionButton;
    private final UILabel speedLabel;
    private final UITrackpad speed;
    private final UILabel envHeader;
    private final UITrackpad envDelay;
    private final UIButton envButton;
    private final UILabel envStatus;

    private int envResult = -1;

    public UIMocapConfigPanel(UIDashboard dashboard) {
        super(dashboard);

        this.manager = MocapDeviceManager.getInstance();

        this.titleLabel = new UILabel(L10n.lang("bbsmocap.config.title"));
        this.titleLabel.relative(this).xy(10, 8);
        this.titleLabel.color(0xFF55AAFF);

        this.deviceLabel = new UILabel(L10n.lang("bbsmocap.config.nodevice"));
        this.deviceLabel.relative(this).xy(10, 26);

        this.frequencyLabel = new UILabel(L10n.lang("bbsmocap.config.frequency"));
        this.frequencyLabel.relative(this).xy(10, 52);

        this.frequency = new UITrackpad((value) -> this.updateFrequency(value));
        this.frequency.relative(this).xy(140, 48).wh(120, 20);
        this.frequency.integer().limit(15, 120).values(30, 60, 120).setValue(60);

        this.motionLabel = new UILabel(L10n.lang("bbsmocap.config.motion"));
        this.motionLabel.relative(this).xy(10, 76);

        this.motionButton = new UIButton(L10n.lang("bbsmocap.config.motion"), (button) -> this.cycleMotion());
        this.motionButton.relative(this).xy(140, 72).wh(120, 20);

        this.speedLabel = new UILabel(L10n.lang("bbsmocap.config.speed"));
        this.speedLabel.relative(this).xy(10, 100);

        this.speed = new UITrackpad((value) -> this.updateSpeed(value));
        this.speed.relative(this).xy(140, 96).wh(120, 20);
        this.speed.limit(0.1, 3).values(0.5, 1, 2).setValue(1);

        this.envHeader = new UILabel(L10n.lang("bbsmocap.config.env"));
        this.envHeader.relative(this).xy(10, 132);

        this.envDelay = new UITrackpad((value) -> {});
        this.envDelay.relative(this).xy(140, 128).wh(120, 20);
        this.envDelay.integer().limit(0, 30).values(1, 5, 10).setValue(5);
        this.envDelay.forcedLabel(L10n.lang("bbsmocap.config.envdelay"));

        this.envButton = new UIButton(L10n.lang("bbsmocap.config.envcapture"), (button) -> this.captureEnvironment());
        this.envButton.relative(this).xy(10, 156).wh(250, 20);

        this.envStatus = new UILabel(L10n.lang("bbsmocap.config.envready"));
        this.envStatus.relative(this).xy(10, 180);

        this.add(this.titleLabel);
        this.add(this.deviceLabel);
        this.add(this.frequencyLabel);
        this.add(this.frequency);
        this.add(this.motionLabel);
        this.add(this.motionButton);
        this.add(this.speedLabel);
        this.add(this.speed);
        this.add(this.envHeader);
        this.add(this.envDelay);
        this.add(this.envButton);
        this.add(this.envStatus);
    }

    @Override
    public void update() {
        super.update();

        MocapDevice active = this.manager.getActiveDevice();
        if (active == null) {
            this.setAdvancedVisible(false);
            this.deviceLabel.label = L10n.lang("bbsmocap.config.nodevice");
            return;
        }

        this.deviceLabel.label = L10n.lang("bbsmocap.config.device").format(active.getDeviceName(), active.getType());
        this.setAdvancedVisible(true);

        DeviceConfig config = active.getConfig();
        if (config == null) {
            return;
        }

        this.frequency.setValue(config.getFloat("frequency", 60.0f));
        this.speed.setValue(config.getFloat("walk_speed", 1.0f));
        this.motionButton.label = L10n.lang("bbsmocap.config.motion." + config.getString("motion_type", "walk"));

        if (this.envResult == 1) {
            this.envStatus.label = L10n.lang("bbsmocap.config.envdone");
            this.envResult = -1;
        } else if (this.envResult == 0) {
            this.envStatus.label = L10n.lang("bbsmocap.config.envfail");
            this.envResult = -1;
        }
    }

    private void setAdvancedVisible(boolean visible) {
        this.frequencyLabel.setVisible(visible);
        this.frequency.setVisible(visible);
        this.motionLabel.setVisible(visible);
        this.motionButton.setVisible(visible);
        this.speedLabel.setVisible(visible);
        this.speed.setVisible(visible);
        this.envHeader.setVisible(visible);
        this.envDelay.setVisible(visible);
        this.envButton.setVisible(visible);
        this.envStatus.setVisible(visible);
    }

    private void updateFrequency(double value) {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || active.getConfig() == null) {
            return;
        }

        active.getConfig().set("frequency", (float) value);
    }

    private void cycleMotion() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || active.getConfig() == null) {
            return;
        }

        DeviceConfig config = active.getConfig();
        String current = config.getString("motion_type", "walk");
        int index = 0;

        for (int i = 0; i < MOTION_TYPES.length; i++) {
            if (MOTION_TYPES[i].equals(current)) {
                index = (i + 1) % MOTION_TYPES.length;
                break;
            }
        }

        config.set("motion_type", MOTION_TYPES[index]);
        this.motionButton.label = L10n.lang("bbsmocap.config.motion." + MOTION_TYPES[index]);
    }

    private void updateSpeed(double value) {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || active.getConfig() == null) {
            return;
        }

        active.getConfig().set("walk_speed", (float) value);
    }

    private void captureEnvironment() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null) {
            this.envStatus.label = L10n.lang("bbsmocap.config.nodevice");
            return;
        }

        this.envStatus.label = L10n.lang("bbsmocap.config.envcapturing");

        int delay = (int) this.envDelay.getValue();
        new Thread(() -> {
            try {
                Thread.sleep(delay * 1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            this.envResult = active.calibrate() ? 1 : 0;
        }).start();
    }
}
