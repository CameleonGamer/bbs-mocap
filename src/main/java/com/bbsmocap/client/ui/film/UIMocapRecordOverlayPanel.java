package com.bbsmocap.client.ui.film;

import com.bbsmocap.client.MocapPoseApplier;
import com.bbsmocap.client.retarget.SkeletonRetargeter;
import com.bbsmocap.client.ui.elements.MocapUiTheme;
import com.bbsmocap.client.ui.elements.UIMocapSkeletonView;
import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.devices.MocapDeviceManager;
import com.bbsmocap.common.recording.MocapClip;
import com.bbsmocap.common.recording.MocapRecorder;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.film.replays.Replay;
import mchorse.bbs_mod.forms.forms.Form;
import mchorse.bbs_mod.forms.forms.MobForm;
import mchorse.bbs_mod.forms.forms.ModelForm;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.ui.dashboard.UIDashboard;
import mchorse.bbs_mod.ui.film.UIFilmPanel;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.UIScrollView;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIToggle;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.text.UITextbox;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlay;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlayPanel;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.ui.utils.UI;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Standalone desktop-app styled Movie Editor "Mocap Record" studio dialog.
 */
public class UIMocapRecordOverlayPanel extends UIOverlayPanel {

    private final MocapDeviceManager manager = MocapDeviceManager.getInstance();
    private final MocapRecorder recorder = MocapRecorder.getInstance();

    private final UIScrollView leftColumn;
    private final UILabel deviceLabel;
    private final UILabel statusLabel;
    private final UIButton zeroBtn;

    private final UITextbox fileNameBox;
    private final UITrackpad delayTrackpad;
    private final UIToggle livePreviewToggle;
    private final UIToggle syncTimelineToggle;

    private final UIToggle insertAtCursorToggle;
    private final UIToggle mergeRangeToggle;
    private final UIToggle perBoneTracksToggle;
    private final UIToggle worldRootToggle;
    private final UITrackpad keyStepTrackpad;

    private final UIButton startStopButton;
    private final UIButton deleteLastButton;
    private final UIButton openEditorButton;
    private final UIButton applyToReplayButton;
    private final UIMocapSkeletonView previewView;

    private long countdownEndMs;
    private long countdownTotalMs = 1L;
    private boolean countdownActive;
    private boolean startedFilmPlayback;
    private Path lastSavedFile;

    public UIMocapRecordOverlayPanel() {
        super(L10n.lang("bbsmocap.record.title"));

        this.leftColumn = new UIScrollView();
        this.leftColumn.relative(this.content).xy(10, 10).w(268).h(1.0F, -20);
        this.leftColumn.column(8).vertical().stretch().scroll();

        // Card 1: Source & Pose Zero
        MocapUiTheme.UICard srcCard = MocapUiTheme.card(MocapUiTheme.ACCENT_BLUE, L10n.lang("bbsmocap.ui.card.source"));
        this.deviceLabel = UI.label(L10n.lang("bbsmocap.record.nodevice")).color(MocapUiTheme.TEXT_PRIMARY);
        this.deviceLabel.h(14);
        this.statusLabel = UI.label(L10n.lang("bbsmocap.record.ready")).color(MocapUiTheme.TEXT_SECONDARY);
        this.statusLabel.h(18);
        this.zeroBtn = MocapUiTheme.primaryButton(L10n.lang("bbsmocap.calib.zero"), (b) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null) {
                active.requestNeutralCalibration();
                this.statusLabel.label = L10n.lang("bbsmocap.calib.zeroed");
                this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
            }
        });
        this.zeroBtn.h(20);
        srcCard.add(this.deviceLabel, this.statusLabel, this.zeroBtn);

        // Card 2: Recording & Timeline Sync
        MocapUiTheme.UICard capCard = MocapUiTheme.card(MocapUiTheme.ACCENT_CORAL, L10n.lang("bbsmocap.ui.card.capture"));
        UILabel nameLabel = UI.label(L10n.lang("bbsmocap.record.filename")).color(MocapUiTheme.TEXT_SECONDARY);
        nameLabel.h(14);

        this.fileNameBox = MocapUiTheme.textbox((t) -> {});
        this.fileNameBox.setText("take_" + System.currentTimeMillis() + ".mocap.json");
        this.fileNameBox.h(20);

        this.delayTrackpad = MocapUiTheme.trackpad((v) -> {});
        this.delayTrackpad.integer().limit(0, 30).values(0, 3, 5).setValue(3);
        this.delayTrackpad.forcedLabel(L10n.lang("bbsmocap.setup.delay"));
        this.delayTrackpad.h(20);

        this.livePreviewToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.record.live_actor"), true, (t) -> {});
        this.livePreviewToggle.h(20);

        this.syncTimelineToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.record.sync_film"), false, (t) -> {});
        this.syncTimelineToggle.h(20);

        this.startStopButton = MocapUiTheme.accentButton(L10n.lang("bbsmocap.setup.record"), 0xFF991B1B, (b) -> this.toggleRecord());
        this.startStopButton.h(22);

        this.deleteLastButton = MocapUiTheme.button(L10n.lang("bbsmocap.record.delete_last"), (b) -> this.deleteLastTake());
        this.deleteLastButton.h(19);
        this.deleteLastButton.setEnabled(false);

        capCard.add(
            nameLabel, this.fileNameBox, this.delayTrackpad,
            this.livePreviewToggle, this.syncTimelineToggle,
            this.startStopButton, this.deleteLastButton
        );

        // Card 3: Replay Injection Settings & Actions
        MocapUiTheme.UICard injCard = MocapUiTheme.card(MocapUiTheme.ACCENT_EMERALD, L10n.lang("bbsmocap.ui.card.inject"));
        this.insertAtCursorToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.at_cursor"), true, (t) -> {});
        this.insertAtCursorToggle.h(20);

        this.mergeRangeToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.merge_range"), false, (t) -> {});
        this.mergeRangeToggle.h(20);

        this.perBoneTracksToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.per_bone"), false, (t) -> {});
        this.perBoneTracksToggle.h(20);

        this.worldRootToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.world_root"), false, (t) -> {});
        this.worldRootToggle.h(20);

        this.keyStepTrackpad = MocapUiTheme.trackpad((v) -> {});
        this.keyStepTrackpad.integer().limit(1, 6).values(1, 2, 4).setValue(1);
        this.keyStepTrackpad.forcedLabel(L10n.lang("bbsmocap.editor.key_step"));
        this.keyStepTrackpad.h(20);

        this.applyToReplayButton = MocapUiTheme.accentButton(L10n.lang("bbsmocap.editor.apply_pose"), 0xFFB45309, (b) -> this.applyCurrentClipToScene());
        this.applyToReplayButton.h(20);

        this.openEditorButton = MocapUiTheme.button(L10n.lang("bbsmocap.record.open_editor"), (b) -> this.openInEditor());
        this.openEditorButton.h(20);

        UIElement actRow = UI.row(4, this.applyToReplayButton, this.openEditorButton);
        actRow.h(20);

        injCard.add(
            this.insertAtCursorToggle, this.mergeRangeToggle,
            this.perBoneTracksToggle, this.worldRootToggle,
            this.keyStepTrackpad, actRow
        );

        this.leftColumn.add(srcCard, capCard, injCard);

        this.previewView = new UIMocapSkeletonView();
        this.previewView.relative(this.content).xy(288, 10).w(1.0F, -298).h(1.0F, -20);

        this.content.add(this.leftColumn, this.previewView);
    }

    @Override
    public void render(UIContext context) {
        MocapUiTheme.drawPanelBackdrop(context.batcher, this.content.area);
        this.manager.pollActiveDevice();

        MocapDevice active = this.manager.getActiveDevice();
        this.previewView.setDevice(active);
        this.previewView.setRecordingBadge(this.recorder.isRecording(), this.recorder.getDurationMs());

        if (active == null) {
            this.deviceLabel.label = L10n.lang("bbsmocap.record.nodevice");
            this.deviceLabel.color(MocapUiTheme.TEXT_MUTED);
        } else {
            this.deviceLabel.label = IKey.raw(active.getDeviceName());
            this.deviceLabel.color(active.canTransmitMotion() ? MocapUiTheme.ACCENT_EMERALD : MocapUiTheme.ACCENT_BLUE);
        }

        if (this.livePreviewToggle.getValue() && active != null && active.canTransmitMotion()) {
            MocapPoseApplier.getInstance().setExplicitTarget(this.findTargetModel());
        } else {
            MocapPoseApplier.getInstance().setExplicitTarget(null);
        }

        if (this.countdownActive) {
            long remMs = this.countdownEndMs - System.currentTimeMillis();
            if (remMs <= 0L) {
                this.countdownActive = false;
                this.beginActualRecording();
            } else {
                int secs = (int) Math.ceil(remMs / 1000.0);
                this.statusLabel.label = L10n.lang("bbsmocap.setup.countdown").format(secs);
                this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
            }
        } else if (this.recorder.isRecording()) {
            this.statusLabel.label = L10n.lang("bbsmocap.record.recording_frames")
                .format(this.recorder.getFrameCount(), String.format(Locale.ROOT, "%.1fs", this.recorder.getDurationMs() / 1000.0));
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
        }

        super.render(context);

        if (this.countdownActive && this.statusLabel.area.w > 12) {
            Area a = this.statusLabel.area;
            long remMs = Math.max(0L, this.countdownEndMs - System.currentTimeMillis());
            float prog = 1.0f - (remMs / (float) Math.max(1L, this.countdownTotalMs));
            MocapUiTheme.drawProgressBar(context.batcher, a.x, a.ey() - 4, a.w, 4, prog, MocapUiTheme.ACCENT_AMBER);
        }
    }

    @Override
    public void onClose() {
        super.onClose();
        if (this.recorder.isRecording()) {
            this.stopAndSave();
        }
        this.stopFilmSyncIfStarted();
        this.countdownActive = false;
        this.previewView.dispose();
        MocapPoseApplier.getInstance().setExplicitTarget(null);
    }

    private void toggleRecord() {
        if (this.countdownActive) {
            this.countdownActive = false;
            this.startStopButton.color(0xFF991B1B);
            this.startStopButton.label = L10n.lang("bbsmocap.setup.record");
            this.statusLabel.label = L10n.lang("bbsmocap.record.ready");
            this.statusLabel.color(MocapUiTheme.TEXT_SECONDARY);
            return;
        }

        if (this.recorder.isRecording()) {
            this.stopAndSave();
            return;
        }

        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || !active.isConnected()) {
            this.statusLabel.label = L10n.lang("bbsmocap.record.need_device");
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
            return;
        }
        if (!active.canTransmitMotion()) {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.envrequired");
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
            return;
        }

        int delaySec = (int) Math.round(this.delayTrackpad.getValue());
        if (delaySec > 0) {
            this.countdownTotalMs = delaySec * 1000L;
            this.countdownEndMs = System.currentTimeMillis() + this.countdownTotalMs;
            this.countdownActive = true;
            this.startStopButton.color(0xFFB45309);
            this.startStopButton.label = L10n.lang("bbsmocap.record.cancel");
        } else {
            this.beginActualRecording();
        }
    }

    private void beginActualRecording() {
        if (this.recorder.start()) {
            this.startStopButton.color(0xFFDC2626);
            this.startStopButton.label = L10n.lang("bbsmocap.setup.stoprecord");
            this.statusLabel.label = L10n.lang("bbsmocap.setup.recording");
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);

            if (this.syncTimelineToggle.getValue()) {
                UIFilmPanel fp = getFilmPanel();
                if (fp != null && !fp.isRunning()) {
                    fp.togglePlayback();
                    this.startedFilmPlayback = true;
                }
            }
        } else {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.envrequired");
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
        }
    }

    private void stopAndSave() {
        this.recorder.stop();
        this.stopFilmSyncIfStarted();
        this.startStopButton.color(0xFF991B1B);
        this.startStopButton.label = L10n.lang("bbsmocap.setup.record");

        String rawName = this.fileNameBox.getText().trim();
        if (rawName.isEmpty()) {
            rawName = "take_" + System.currentTimeMillis() + ".mocap.json";
        }
        if (!rawName.endsWith(".mocap.json")) {
            rawName += ".mocap.json";
        }

        Path file = getRecordingsDir().resolve(rawName);
        if (this.recorder.save(file)) {
            this.lastSavedFile = file;
            this.deleteLastButton.setEnabled(true);
            this.statusLabel.label = L10n.lang("bbsmocap.setup.saved").format(file.getFileName().toString());
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.savefail");
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
        }
    }

    private void deleteLastTake() {
        if (this.lastSavedFile == null) {
            return;
        }
        try {
            String name = this.lastSavedFile.getFileName().toString();
            Files.deleteIfExists(this.lastSavedFile);
            this.lastSavedFile = null;
            this.deleteLastButton.setEnabled(false);
            this.recorder.getClip().clear();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.deleted_file").format(name);
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
        } catch (IOException e) {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.savefail");
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
        }
    }

    private void stopFilmSyncIfStarted() {
        if (this.startedFilmPlayback) {
            this.startedFilmPlayback = false;
            UIFilmPanel fp = getFilmPanel();
            if (fp != null && fp.isRunning()) {
                fp.togglePlayback();
            }
        }
    }

    private void openInEditor() {
        if (this.recorder.isRecording()) {
            this.stopAndSave();
        }
        UIContext ctx = this.getContext();
        this.close();
        UIMocapEditorOverlayPanel editor = new UIMocapEditorOverlayPanel();
        if (this.lastSavedFile != null) {
            editor.loadFile(this.lastSavedFile);
        } else if (!this.recorder.getClip().isEmpty()) {
            editor.loadClip(this.recorder.getClip().cloneClip(), this.fileNameBox.getText());
        }
        UIOverlay.addOverlay(ctx, editor, 0.88F, 0.88F);
    }

    private void applyCurrentClipToScene() {
        MocapClip clip = this.recorder.getClip();
        if (clip.isEmpty()) {
            this.statusLabel.label = L10n.lang("bbsmocap.editor.empty");
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
            return;
        }
        UIFilmPanel filmPanel = getFilmPanel();
        if (filmPanel == null || filmPanel.getData() == null) {
            this.statusLabel.label = L10n.lang("bbsmocap.editor.nofilm");
            return;
        }

        Replay replay = filmPanel.replayEditor != null ? filmPanel.replayEditor.getReplay() : null;
        if (replay == null) {
            replay = SkeletonRetargeter.createDefaultEmoticonsReplay(filmPanel, "Mocap Actor");
        }
        if (replay != null) {
            int startTick = this.insertAtCursorToggle.getValue() ? Math.max(0, filmPanel.getCursor()) : 0;
            boolean replaceAll = !this.mergeRangeToggle.getValue();
            int step = Math.max(1, (int) Math.round(this.keyStepTrackpad.getValue()));
            boolean worldRoot = this.worldRootToggle.getValue();

            int keys = SkeletonRetargeter.injectClipIntoReplay(
                clip,
                MocapActorConfig.getInstance(),
                replay,
                this.perBoneTracksToggle.getValue(),
                startTick,
                replaceAll,
                step,
                worldRoot
            );
            this.statusLabel.label = L10n.lang("bbsmocap.editor.applied_keys_at").format(keys, startTick);
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        }
    }

    private static UIFilmPanel getFilmPanel() {
        UIDashboard dashboard = BBSModClient.getDashboard();
        return dashboard != null ? dashboard.getPanel(UIFilmPanel.class) : null;
    }

    private Form findTargetModel() {
        UIFilmPanel filmPanel = getFilmPanel();
        if (filmPanel != null && filmPanel.replayEditor != null) {
            Replay r = filmPanel.replayEditor.getReplay();
            if (r != null && (r.form.get() instanceof ModelForm || r.form.get() instanceof MobForm)) {
                return r.form.get();
            }
        }
        return null;
    }

    public static Path getRecordingsDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("bbsmocap").resolve("recordings");
    }
}
