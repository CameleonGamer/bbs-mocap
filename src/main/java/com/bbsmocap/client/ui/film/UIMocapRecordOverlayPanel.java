package com.bbsmocap.client.ui.film;

import com.bbsmocap.client.MocapPoseApplier;
import com.bbsmocap.client.retarget.SkeletonRetargeter;
import com.bbsmocap.client.ui.elements.MocapUiTheme;
import com.bbsmocap.client.ui.elements.UIMocapConfirmPanel;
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
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.utils.Direction;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Standalone desktop-app styled Movie Editor "Mocap Record" studio dialog.
 */
public class UIMocapRecordOverlayPanel extends UIOverlayPanel {

    /** Height of the record button strip at the bottom of the window. */
    private static final int RECORD_BAR = 34;

    private final MocapDeviceManager manager = MocapDeviceManager.getInstance();
    private final MocapRecorder recorder = MocapRecorder.getInstance();

    private final UIScrollView leftColumn;
    private final MocapUiTheme.StatusLabel deviceLabel;
    private final MocapUiTheme.StatusLabel statusLabel;
    private final MocapUiTheme.DesktopButton envBtn;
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
    private boolean showingResult;

    public UIMocapRecordOverlayPanel() {
        super(L10n.lang("bbsmocap.record.title"));

        this.leftColumn = MocapUiTheme.cardColumn();
        this.leftColumn.relative(this.content).xy(10, 10).w(268).h(1.0F, -20 - RECORD_BAR);

        // Card 1: Source & Pose Zero
        MocapUiTheme.UICard srcCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.source"));
        this.deviceLabel = MocapUiTheme.status(L10n.lang("bbsmocap.record.nodevice"), MocapUiTheme.TEXT_SECONDARY);
        this.statusLabel = MocapUiTheme.status(L10n.lang("bbsmocap.record.ready"), MocapUiTheme.TEXT_SECONDARY);
        this.envBtn = MocapUiTheme.primaryButton(L10n.lang("bbsmocap.config.envcapture"), (b) -> this.toggleEnvironmentCapture());
        this.envBtn.h(20);
        this.zeroBtn = MocapUiTheme.button(L10n.lang("bbsmocap.calib.zero"), (b) -> {
            MocapDevice active = this.manager.getActiveDevice();
            if (active != null) {
                active.requestNeutralCalibration();
                this.showResult(L10n.lang("bbsmocap.calib.zeroed"), MocapUiTheme.ACCENT_TEAL);
            }
        });
        this.zeroBtn.h(20);
        this.zeroBtn.tooltip(L10n.lang("bbsmocap.calib.zero_tip"), Direction.RIGHT);
        srcCard.add(this.deviceLabel, this.envBtn, this.zeroBtn);

        // Card 2: Recording & Timeline Sync
        MocapUiTheme.UICard capCard = MocapUiTheme.card(MocapUiTheme.ACCENT_RED, L10n.lang("bbsmocap.ui.card.capture"));
        UILabel nameLabel = MocapUiTheme.label(L10n.lang("bbsmocap.record.filename"), MocapUiTheme.TEXT_SECONDARY);

        this.fileNameBox = MocapUiTheme.textbox((t) -> {});
        this.fileNameBox.setText(defaultTakeName());
        this.fileNameBox.h(20);

        this.delayTrackpad = MocapUiTheme.trackpad((v) -> {});
        this.delayTrackpad.integer().limit(0, 30).values(0, 3, 5).setValue(3);
        this.delayTrackpad.forcedLabel(L10n.lang("bbsmocap.setup.delay"));
        this.delayTrackpad.h(20);

        this.livePreviewToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.record.live_actor"), true, (t) -> {});
        this.livePreviewToggle.h(20);

        this.syncTimelineToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.record.sync_film"), false, (t) -> {});
        this.syncTimelineToggle.h(20);

        // Always visible, under the preview: this is what the window is for
        this.startStopButton = MocapUiTheme.dangerButton(L10n.lang("bbsmocap.setup.record"), (b) -> this.toggleRecord());
        this.startStopButton.relative(this.content).x(10).y(1.0F, -RECORD_BAR).wh(140, 24);

        this.deleteLastButton = MocapUiTheme.button(L10n.lang("bbsmocap.record.delete_last"), (b) -> this.confirmDeleteLastTake());
        this.deleteLastButton.relative(this.content).x(1.0F, -140).y(1.0F, -RECORD_BAR + 2).wh(130, 20);
        this.deleteLastButton.setVisible(false);

        this.statusLabel.relative(this.content).x(162).y(1.0F, -RECORD_BAR).w(1.0F, -172).h(24);

        capCard.add(
            nameLabel, this.fileNameBox, this.delayTrackpad,
            this.livePreviewToggle, this.syncTimelineToggle
        );

        // Card 3: Replay Injection Settings & Actions
        MocapUiTheme.UICard injCard = MocapUiTheme.card(MocapUiTheme.ACCENT_TEAL, L10n.lang("bbsmocap.ui.card.inject"));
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

        this.applyToReplayButton = MocapUiTheme.button(L10n.lang("bbsmocap.editor.apply_pose"), (b) -> this.applyCurrentClipToScene());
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
        this.previewView.relative(this.content).xy(288, 10).w(1.0F, -298).h(1.0F, -20 - RECORD_BAR);

        this.content.add(this.leftColumn, this.previewView, this.startStopButton, this.statusLabel, this.deleteLastButton);
        this.markContainer();
    }

    private static String defaultTakeName() {
        return "take_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".mocap.json";
    }

    private static String takeName(Path file) {
        return file.getFileName().toString().replace(".mocap.json", "");
    }

    private void toggleEnvironmentCapture() {
        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || !active.isConnected()) {
            return;
        }
        if (active.isEnvironmentCountdownActive()) {
            active.cancelEnvironmentCapture();
        } else {
            active.startEnvironmentCaptureWithDelay(5);
        }
    }

    @Override
    protected void renderBackground(UIContext context) {
        super.renderBackground(context);
        MocapUiTheme.drawPanelBackdrop(context.batcher, this.content.area);
    }

    /** Buttons follow the real state, whatever changed it (countdown, failure, device lost). */
    private void syncControls(MocapDevice active) {
        boolean recording = this.recorder.isRecording();
        this.startStopButton.label = L10n.lang(
            recording ? "bbsmocap.setup.stoprecord" : (this.countdownActive ? "bbsmocap.record.cancel" : "bbsmocap.setup.record")
        );
        this.startStopButton.color(this.countdownActive ? MocapUiTheme.PRIMARY_FILL : MocapUiTheme.RECORD_FILL);
        this.startStopButton.setEnabled(recording || this.countdownActive || (active != null && active.canTransmitMotion()));

        boolean hasClip = !recording && !this.recorder.getClip().isEmpty();
        this.applyToReplayButton.setEnabled(hasClip);
        boolean canDelete = this.lastSavedFile != null && !recording && !this.countdownActive;
        if (this.deleteLastButton.isVisible() != canDelete) {
            this.deleteLastButton.setVisible(canDelete);
            this.statusLabel.w(1.0F, canDelete ? -312 : -172);
            this.statusLabel.resize();
        }
        this.fileNameBox.setEnabled(!recording);
        this.zeroBtn.setEnabled(active != null && active.isStreaming());

        boolean needEnv = active != null && active.isConnected() && active.requiresEnvironmentCapture() && !active.isEnvironmentCaptured();
        if (this.envBtn.isVisible() != needEnv) {
            this.envBtn.setVisible(needEnv);
            this.leftColumn.resize();
        }
        if (needEnv) {
            this.envBtn.setEnabled(!active.isEnvironmentCapturing());
            this.envBtn.label = active.isEnvironmentCountdownActive()
                ? L10n.lang("bbsmocap.config.envcancel").format(active.getEnvironmentCountdownSeconds())
                : L10n.lang("bbsmocap.config.envcapture");
        }

        // Until the first take, the status line tells what is missing
        if (!recording && !this.countdownActive && !this.showingResult) {
            if (active == null || !active.isConnected()) {
                this.statusLabel.set(L10n.lang("bbsmocap.record.need_device"), MocapUiTheme.ACCENT_AMBER);
            } else if (!active.isStreaming()) {
                this.statusLabel.set(L10n.lang("bbsmocap.setup.connecting"), MocapUiTheme.ACCENT_AMBER);
            } else if (!active.canTransmitMotion()) {
                this.statusLabel.set(L10n.lang("bbsmocap.setup.envrequired"), MocapUiTheme.ACCENT_AMBER);
            } else if (MocapUiTheme.isPersonMissing(active)) {
                this.statusLabel.set(L10n.lang("bbsmocap.setup.no_person"), MocapUiTheme.ACCENT_AMBER);
            } else {
                this.statusLabel.set(L10n.lang("bbsmocap.record.ready"), MocapUiTheme.ACCENT_TEAL);
            }
        }
    }

    private void showResult(IKey text, int color) {
        this.showingResult = true;
        this.statusLabel.set(text, color);
    }

    @Override
    public void render(UIContext context) {
        this.manager.pollActiveDevice();

        MocapDevice active = this.manager.getActiveDevice();
        this.previewView.setDevice(active);
        this.previewView.setRecordingBadge(this.recorder.isRecording(), this.recorder.getDurationMs());

        if (active == null) {
            this.deviceLabel.set(L10n.lang("bbsmocap.record.nodevice"), MocapUiTheme.TEXT_SECONDARY);
        } else {
            this.deviceLabel.set(
                MocapUiTheme.deviceName(active),
                active.canTransmitMotion() ? MocapUiTheme.ACCENT_TEAL : MocapUiTheme.ACCENT_AMBER
            );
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
                this.statusLabel.set(L10n.lang("bbsmocap.setup.countdown").format(secs), MocapUiTheme.ACCENT_AMBER);
            }
        } else if (this.recorder.isRecording()) {
            this.statusLabel.set(L10n.lang("bbsmocap.record.recording_frames")
                .format(this.recorder.getFrameCount(), String.format(Locale.ROOT, "%.1fs", this.recorder.getDurationMs() / 1000.0)), MocapUiTheme.TEXT_ERROR);
        }

        this.statusLabel.setProgress(-1.0f);
        if (this.countdownActive) {
            long remaining = Math.max(0L, this.countdownEndMs - System.currentTimeMillis());
            this.statusLabel.setProgress(1.0f - (remaining / (float) Math.max(1L, this.countdownTotalMs)));
        }
        this.syncControls(active);

        super.render(context);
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
            this.showingResult = false;
            return;
        }

        if (this.recorder.isRecording()) {
            this.stopAndSave();
            return;
        }

        MocapDevice active = this.manager.getActiveDevice();
        if (active == null || !active.isConnected()) {
            this.statusLabel.set(L10n.lang("bbsmocap.record.need_device"), MocapUiTheme.TEXT_ERROR);
            return;
        }
        if (!active.canTransmitMotion()) {
            this.statusLabel.set(L10n.lang("bbsmocap.setup.envrequired"), MocapUiTheme.ACCENT_AMBER);
            return;
        }

        int delaySec = (int) Math.round(this.delayTrackpad.getValue());
        if (delaySec > 0) {
            this.countdownTotalMs = delaySec * 1000L;
            this.countdownEndMs = System.currentTimeMillis() + this.countdownTotalMs;
            this.countdownActive = true;
        } else {
            this.beginActualRecording();
        }
    }

    private void beginActualRecording() {
        if (this.recorder.start()) {
            this.statusLabel.set(L10n.lang("bbsmocap.setup.recording"), MocapUiTheme.TEXT_ERROR);

            if (this.syncTimelineToggle.getValue()) {
                UIFilmPanel fp = getFilmPanel();
                if (fp != null && !fp.isRunning()) {
                    fp.togglePlayback();
                    this.startedFilmPlayback = true;
                }
            }
        } else {
            this.statusLabel.set(L10n.lang("bbsmocap.setup.envrequired"), MocapUiTheme.ACCENT_AMBER);
        }
    }

    private void stopAndSave() {
        this.recorder.stop();
        this.stopFilmSyncIfStarted();

        if (this.recorder.getClip().isEmpty()) {
            this.showResult(L10n.lang("bbsmocap.record.no_frames"), MocapUiTheme.ACCENT_AMBER);
            return;
        }

        String rawName = safeFileName(this.fileNameBox.getText());
        if (rawName.isEmpty()) {
            rawName = defaultTakeName();
        }
        if (!rawName.endsWith(".mocap.json")) {
            rawName += ".mocap.json";
        }

        // Never overwrite an earlier take that kept the same name
        Path file = getRecordingsDir().resolve(rawName);
        String base = rawName.substring(0, rawName.length() - ".mocap.json".length());
        for (int n = 2; Files.exists(file); n++) {
            file = getRecordingsDir().resolve(base + "_" + n + ".mocap.json");
        }
        if (this.recorder.save(file)) {
            this.lastSavedFile = file;
            this.fileNameBox.setText(rawName);
            this.showResult(L10n.lang("bbsmocap.setup.saved").format(takeName(file)), MocapUiTheme.ACCENT_TEAL);
        } else {
            this.showResult(L10n.lang("bbsmocap.setup.savefail"), MocapUiTheme.TEXT_ERROR);
        }
    }

    private void confirmDeleteLastTake() {
        if (this.lastSavedFile == null) {
            return;
        }
        String name = takeName(this.lastSavedFile);
        UIMocapConfirmPanel.open(
            this.getContext(),
            L10n.lang("bbsmocap.editor.delete_title"),
            L10n.lang("bbsmocap.editor.delete_confirm").format(name),
            L10n.lang("bbsmocap.editor.delete_file"),
            this::deleteLastTake
        );
    }

    private void deleteLastTake() {
        if (this.lastSavedFile == null) {
            return;
        }
        try {
            String name = takeName(this.lastSavedFile);
            Files.deleteIfExists(this.lastSavedFile);
            this.lastSavedFile = null;
            this.recorder.getClip().clear();
            this.showResult(L10n.lang("bbsmocap.editor.deleted_file").format(name), MocapUiTheme.ACCENT_AMBER);
        } catch (IOException e) {
            this.showResult(L10n.lang("bbsmocap.editor.delete_fail"), MocapUiTheme.TEXT_ERROR);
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
        UIOverlay.addOverlay(ctx, editor, 0.92F, 0.92F);
    }

    private void applyCurrentClipToScene() {
        MocapClip clip = this.recorder.getClip();
        if (this.recorder.isRecording()) {
            return;
        }
        if (clip.isEmpty()) {
            this.showResult(L10n.lang("bbsmocap.editor.empty"), MocapUiTheme.ACCENT_AMBER);
            return;
        }
        UIFilmPanel filmPanel = getFilmPanel();
        if (filmPanel == null || filmPanel.getData() == null) {
            this.showResult(L10n.lang("bbsmocap.editor.nofilm"), MocapUiTheme.ACCENT_AMBER);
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
            this.showResult(L10n.lang("bbsmocap.editor.applied_keys_at").format(keys, startTick), MocapUiTheme.ACCENT_TEAL);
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

    /** A typed name as a plain file name: never a path, and valid on Windows, macOS and Linux. */
    public static String safeFileName(String typed) {
        return typed.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim().replaceFirst("^\\.+", "");
    }

    public static Path getRecordingsDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("bbsmocap").resolve("recordings");
    }
}
