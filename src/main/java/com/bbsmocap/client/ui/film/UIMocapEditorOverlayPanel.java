package com.bbsmocap.client.ui.film;

import com.bbsmocap.client.retarget.SkeletonRetargeter;
import com.bbsmocap.client.ui.elements.MocapUiTheme;
import com.bbsmocap.client.ui.elements.UIClipTimeline;
import com.bbsmocap.client.ui.elements.UIMocapSkeletonView;
import com.bbsmocap.common.actor.MocapActorConfig;
import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.recording.BvhExporter;
import com.bbsmocap.common.recording.MocapClip;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.film.replays.Replay;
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
import mchorse.bbs_mod.ui.framework.elements.input.list.UIStringList;
import mchorse.bbs_mod.ui.framework.elements.input.text.UITextbox;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlayPanel;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.utils.UI;
import mchorse.bbs_mod.utils.Direction;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Standalone desktop NLE styled Movie Editor "Mocap Editor" studio window.
 */
public class UIMocapEditorOverlayPanel extends UIOverlayPanel {

    private final UIScrollView leftColumn;
    private final UIStringList fileList;
    private final UITextbox saveNameBox;
    private final UILabel infoLabel;
    private final UILabel statusLabel;

    private final UITrackpad inTrackpad;
    private final UITrackpad outTrackpad;
    private final UITrackpad speedTrackpad;
    private final UITrackpad keyStepTrackpad;

    private final UIButton playPauseBtn;
    private final UIToggle loopToggle;
    private final UIToggle insertAtCursorToggle;
    private final UIToggle mergeRangeToggle;
    private final UIToggle perBoneToggle;
    private final UIToggle worldRootToggle;

    private final UIMocapSkeletonView previewView;
    private final UIClipTimeline timeline;

    private MocapClip clip = new MocapClip();
    private final Deque<MocapClip> undoStack = new ArrayDeque<>();
    private final Deque<MocapClip> redoStack = new ArrayDeque<>();
    private Path currentFile;

    private boolean playing;
    private long playheadMs;
    private long lastRenderMs;

    public UIMocapEditorOverlayPanel() {
        super(L10n.lang("bbsmocap.editor.title"));

        this.leftColumn = new UIScrollView();
        this.leftColumn.relative(this.content).xy(10, 10).w(252).h(1.0F, -20);
        this.leftColumn.column(8).vertical().stretch().scroll();

        // Card 1: Recordings Library
        MocapUiTheme.UICard libCard = MocapUiTheme.card(MocapUiTheme.ACCENT_BLUE, L10n.lang("bbsmocap.ui.card.library"));
        this.fileList = MocapUiTheme.stringList(this::onFilePicked);
        this.fileList.h(92);

        UIButton refreshBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.refresh"), (b) -> this.refreshFileList());
        refreshBtn.h(19);
        UIButton deleteFileBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.editor.delete_file"), 0xFF7F1D1D, (b) -> this.deleteCurrentFile());
        deleteFileBtn.h(19).tooltip(L10n.lang("bbsmocap.editor.delete_file_tip"), Direction.RIGHT);
        UIElement libBtnRow = UI.row(4, refreshBtn, deleteFileBtn);
        libBtnRow.h(19);

        this.infoLabel = UI.label(L10n.lang("bbsmocap.editor.empty")).color(MocapUiTheme.ACCENT_BLUE);
        this.infoLabel.h(14);
        libCard.add(this.fileList, libBtnRow, this.infoLabel);

        // Card 2: Playback & Trim
        MocapUiTheme.UICard trimCard = MocapUiTheme.card(MocapUiTheme.ACCENT_EMERALD, L10n.lang("bbsmocap.ui.card.trim"));
        this.playPauseBtn = MocapUiTheme.primaryButton(L10n.lang("bbsmocap.editor.play"), (b) -> this.togglePlay());
        this.playPauseBtn.h(20);

        this.loopToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.loop"), true, (t) -> {});
        this.loopToggle.h(20);
        UIElement playRow = UI.row(4, this.playPauseBtn, this.loopToggle);
        playRow.h(20);

        this.inTrackpad = MocapUiTheme.trackpad((v) -> {});
        this.inTrackpad.integer().limit(0, 600000).setValue(0);
        this.inTrackpad.forcedLabel(L10n.lang("bbsmocap.editor.in_ms"));
        this.inTrackpad.h(20);

        this.outTrackpad = MocapUiTheme.trackpad((v) -> {});
        this.outTrackpad.integer().limit(0, 600000).setValue(0);
        this.outTrackpad.forcedLabel(L10n.lang("bbsmocap.editor.out_ms"));
        this.outTrackpad.h(20);

        UIButton setInBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.set_in"), (b) -> this.inTrackpad.setValue(this.playheadMs));
        setInBtn.h(19);
        UIButton setOutBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.set_out"), (b) -> this.outTrackpad.setValue(this.playheadMs));
        setOutBtn.h(19);
        UIElement ioBtnRow = UI.row(4, setInBtn, setOutBtn);
        ioBtnRow.h(19);

        UIElement ioValRow = UI.row(4, this.inTrackpad, this.outTrackpad);
        ioValRow.h(20);

        UIButton cutBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.cut"), (b) -> this.opCutPortion());
        cutBtn.h(20).tooltip(L10n.lang("bbsmocap.editor.cut_tip"), Direction.RIGHT);
        UIButton deleteSecBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.delete_section"), (b) -> this.opDeleteSection());
        deleteSecBtn.h(20).tooltip(L10n.lang("bbsmocap.editor.delete_section_tip"), Direction.RIGHT);
        UIElement cutRow = UI.row(4, cutBtn, deleteSecBtn);
        cutRow.h(20);

        UIButton shortenBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.shorten"), (b) -> this.opShorten());
        shortenBtn.h(20).tooltip(L10n.lang("bbsmocap.editor.shorten_tip"), Direction.RIGHT);

        trimCard.add(playRow, ioBtnRow, ioValRow, cutRow, shortenBtn);

        // Card 3: Transform & Cleanup
        MocapUiTheme.UICard fxCard = MocapUiTheme.card(MocapUiTheme.ACCENT_VIOLET, L10n.lang("bbsmocap.ui.card.cleanup"));
        this.speedTrackpad = MocapUiTheme.trackpad((v) -> {});
        this.speedTrackpad.limit(0.2, 4.0).values(0.5, 1.0, 2.0).setValue(1.0);
        this.speedTrackpad.forcedLabel(L10n.lang("bbsmocap.editor.speed"));
        this.speedTrackpad.h(20);

        UIButton applySpeedBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.apply_speed"), (b) -> this.opSpeed());
        applySpeedBtn.h(20);
        UIElement speedRow = UI.row(4, this.speedTrackpad, applySpeedBtn);
        speedRow.h(20);

        UIButton mirrorBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.mirror"), (b) -> this.opMirror());
        mirrorBtn.h(20);
        UIButton smoothBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.smooth"), (b) -> this.opSmooth());
        smoothBtn.h(20);
        UIElement fxRow = UI.row(4, mirrorBtn, smoothBtn);
        fxRow.h(20);

        UIButton undoBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.undo"), (b) -> this.opUndo());
        undoBtn.h(20);
        UIButton redoBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.redo"), (b) -> this.opRedo());
        redoBtn.h(20);
        UIElement historyRow = UI.row(4, undoBtn, redoBtn);
        historyRow.h(20);

        fxCard.add(speedRow, fxRow, historyRow);

        // Card 4: Export & Scene Injection
        MocapUiTheme.UICard expCard = MocapUiTheme.card(MocapUiTheme.ACCENT_AMBER, L10n.lang("bbsmocap.ui.card.export"));
        this.saveNameBox = MocapUiTheme.textbox((t) -> {});
        this.saveNameBox.setText("edited.mocap.json");
        this.saveNameBox.h(20);

        UIButton saveBtn = MocapUiTheme.button(L10n.lang("bbsmocap.editor.save"), (b) -> this.saveClip());
        saveBtn.h(20);
        UIButton bvhBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.editor.export_bvh"), 0xFF78350F, (b) -> this.exportBvh());
        bvhBtn.h(20);
        UIElement saveRow = UI.row(4, saveBtn, bvhBtn);
        saveRow.h(20);

        this.insertAtCursorToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.at_cursor"), true, (t) -> {});
        this.insertAtCursorToggle.h(18);
        this.mergeRangeToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.merge_range"), false, (t) -> {});
        this.mergeRangeToggle.h(18);
        this.perBoneToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.per_bone"), false, (t) -> {});
        this.perBoneToggle.h(18);
        this.worldRootToggle = MocapUiTheme.toggle(L10n.lang("bbsmocap.editor.world_root"), false, (t) -> {});
        this.worldRootToggle.h(18);

        this.keyStepTrackpad = MocapUiTheme.trackpad((v) -> {});
        this.keyStepTrackpad.integer().limit(1, 6).values(1, 2, 4).setValue(1);
        this.keyStepTrackpad.forcedLabel(L10n.lang("bbsmocap.editor.key_step"));
        this.keyStepTrackpad.h(20);

        UIButton applyActorBtn = MocapUiTheme.accentButton(L10n.lang("bbsmocap.editor.apply_pose"), 0xFFB45309, (b) -> this.applyToSceneActor());
        applyActorBtn.h(22);

        this.statusLabel = UI.label(L10n.lang("bbsmocap.editor.ready")).color(MocapUiTheme.TEXT_SECONDARY);
        this.statusLabel.h(16);

        expCard.add(
            this.saveNameBox, saveRow,
            this.insertAtCursorToggle, this.mergeRangeToggle,
            this.perBoneToggle, this.worldRootToggle,
            this.keyStepTrackpad, applyActorBtn, this.statusLabel
        );

        this.leftColumn.add(libCard, trimCard, fxCard, expCard);

        this.previewView = new UIMocapSkeletonView();
        this.previewView.setEmptyMessage(L10n.lang("bbsmocap.editor.empty"));
        this.previewView.setShowHudOverlay(false);
        this.previewView.relative(this.content).xy(270, 10).w(1.0F, -280).h(1.0F, -70);

        this.timeline = new UIClipTimeline();
        this.timeline.relative(this.content).x(270).y(1.0F, -54).w(1.0F, -280).h(44);
        this.timeline.setCallbacks(
            (ms) -> {
                this.playheadMs = ms;
                this.updatePreviewPose();
            },
            (ms) -> {
                this.inTrackpad.setValue(ms);
                this.syncTimelineWidget();
            },
            (ms) -> {
                this.outTrackpad.setValue(ms);
                this.syncTimelineWidget();
            }
        );

        this.content.add(this.leftColumn, this.previewView, this.timeline);
        this.refreshFileList();
    }

    public void loadFile(Path path) {
        MocapClip loaded = new MocapClip();
        if (loaded.load(path)) {
            this.currentFile = path;
            this.loadClip(loaded, path.getFileName().toString());
        } else {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.loadfail");
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
        }
    }

    public void loadClip(MocapClip clip, String displayName) {
        this.clip = clip;
        this.undoStack.clear();
        this.redoStack.clear();
        this.playheadMs = 0L;
        this.playing = false;
        this.playPauseBtn.label = L10n.lang("bbsmocap.editor.play");
        if (displayName != null && !displayName.isEmpty()) {
            this.saveNameBox.setText(displayName);
        }
        this.timeline.setClip(clip);
        this.syncTimelineBounds();
        this.updatePreviewPose();
    }

    private void refreshFileList() {
        this.fileList.clear();
        Path dir = UIMocapRecordOverlayPanel.getRecordingsDir();
        if (!Files.exists(dir)) {
            return;
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".mocap.json"))
                .sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
                .forEach(files::add);
        } catch (IOException ignored) {}

        for (Path p : files) {
            this.fileList.add(p.getFileName().toString());
        }
        if (!files.isEmpty() && this.clip.isEmpty()) {
            this.fileList.setIndex(0);
            this.loadFile(files.get(0));
        }
    }

    private void onFilePicked(List<String> selected) {
        if (selected == null || selected.isEmpty()) {
            return;
        }
        this.loadFile(UIMocapRecordOverlayPanel.getRecordingsDir().resolve(selected.get(0)));
    }

    private void pushUndo() {
        if (!this.clip.isEmpty()) {
            this.undoStack.push(this.clip.cloneClip());
            this.redoStack.clear();
            if (this.undoStack.size() > 20) {
                this.undoStack.removeLast();
            }
        }
    }

    private void deleteCurrentFile() {
        if (this.currentFile == null || !Files.exists(this.currentFile)) {
            this.statusLabel.label = L10n.lang("bbsmocap.editor.empty");
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
            return;
        }
        try {
            String deletedName = this.currentFile.getFileName().toString();
            Files.deleteIfExists(this.currentFile);
            this.currentFile = null;
            this.clip = new MocapClip();
            this.undoStack.clear();
            this.redoStack.clear();
            this.playing = false;
            this.playheadMs = 0L;
            this.timeline.setClip(this.clip);
            this.syncTimelineBounds();
            this.updatePreviewPose();
            this.refreshFileList();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.deleted_file").format(deletedName);
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } catch (IOException e) {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.savefail");
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
        }
    }

    private void opCutPortion() {
        long in = Math.round(this.inTrackpad.getValue());
        long out = Math.round(this.outTrackpad.getValue());
        this.pushUndo();
        if (this.clip.cutPortion(in, out)) {
            this.playheadMs = 0L;
            this.syncTimelineBounds();
            this.updatePreviewPose();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.cut_done");
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.undoStack.poll();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.invalid_range");
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
        }
    }

    private void opDeleteSection() {
        long in = Math.round(this.inTrackpad.getValue());
        long out = Math.round(this.outTrackpad.getValue());
        this.pushUndo();
        if (this.clip.deleteSection(in, out)) {
            this.playheadMs = Math.min(this.playheadMs, this.clip.getDurationMs());
            this.syncTimelineBounds();
            this.updatePreviewPose();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.delete_done");
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.undoStack.poll();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.invalid_range");
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
        }
    }

    private void opShorten() {
        long target = Math.round(this.outTrackpad.getValue());
        this.pushUndo();
        if (this.clip.shorten(target)) {
            this.playheadMs = Math.min(this.playheadMs, this.clip.getDurationMs());
            this.syncTimelineBounds();
            this.updatePreviewPose();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.shorten_done");
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.undoStack.poll();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.invalid_range");
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
        }
    }

    private void opSpeed() {
        float mult = (float) this.speedTrackpad.getValue();
        this.pushUndo();
        if (this.clip.scaleSpeed(mult)) {
            this.playheadMs = Math.min(this.playheadMs, this.clip.getDurationMs());
            this.syncTimelineBounds();
            this.updatePreviewPose();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.speed_done").format(String.format(Locale.ROOT, "%.2fx", mult));
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.undoStack.poll();
        }
    }

    private void opMirror() {
        if (this.clip.isEmpty()) {
            return;
        }
        this.pushUndo();
        if (this.clip.mirrorLeftRight()) {
            this.updatePreviewPose();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.mirror_done");
            this.statusLabel.color(MocapUiTheme.ACCENT_BLUE);
        } else {
            this.undoStack.poll();
        }
    }

    private void opSmooth() {
        if (this.clip.getFrameCount() < 3) {
            return;
        }
        this.pushUndo();
        if (this.clip.smoothClip(2)) {
            this.updatePreviewPose();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.smooth_done");
            this.statusLabel.color(MocapUiTheme.ACCENT_BLUE);
        } else {
            this.undoStack.poll();
        }
    }

    private void opUndo() {
        if (!this.undoStack.isEmpty()) {
            if (!this.clip.isEmpty()) {
                this.redoStack.push(this.clip.cloneClip());
            }
            this.clip = this.undoStack.pop();
            this.timeline.setClip(this.clip);
            this.playheadMs = Math.min(this.playheadMs, this.clip.getDurationMs());
            this.syncTimelineBounds();
            this.updatePreviewPose();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.undone");
            this.statusLabel.color(MocapUiTheme.ACCENT_BLUE);
        }
    }

    private void opRedo() {
        if (!this.redoStack.isEmpty()) {
            if (!this.clip.isEmpty()) {
                this.undoStack.push(this.clip.cloneClip());
            }
            this.clip = this.redoStack.pop();
            this.timeline.setClip(this.clip);
            this.playheadMs = Math.min(this.playheadMs, this.clip.getDurationMs());
            this.syncTimelineBounds();
            this.updatePreviewPose();
            this.statusLabel.label = L10n.lang("bbsmocap.editor.redone");
            this.statusLabel.color(MocapUiTheme.ACCENT_BLUE);
        }
    }

    private void saveClip() {
        if (this.clip.isEmpty()) {
            this.statusLabel.label = L10n.lang("bbsmocap.editor.empty");
            return;
        }
        String name = this.saveNameBox.getText().trim();
        if (name.isEmpty()) {
            name = "edited_" + System.currentTimeMillis() + ".mocap.json";
        }
        if (!name.endsWith(".mocap.json")) {
            name += ".mocap.json";
        }
        Path out = UIMocapRecordOverlayPanel.getRecordingsDir().resolve(name);
        if (this.clip.save(out)) {
            this.currentFile = out;
            this.refreshFileList();
            this.statusLabel.label = L10n.lang("bbsmocap.setup.saved").format(out.getFileName().toString());
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.savefail");
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
        }
    }

    private void exportBvh() {
        if (this.clip.isEmpty()) {
            this.statusLabel.label = L10n.lang("bbsmocap.editor.empty");
            return;
        }
        String name = this.saveNameBox.getText().trim();
        if (name.isEmpty()) {
            name = "export_" + System.currentTimeMillis();
        }
        name = name.replace(".mocap.json", "").replace(".json", "");
        if (!name.endsWith(".bvh")) {
            name += ".bvh";
        }
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("bbsmocap").resolve("exports");
        Path out = dir.resolve(name);
        if (BvhExporter.export(this.clip, out)) {
            this.statusLabel.label = L10n.lang("bbsmocap.editor.bvh_done").format(out.getFileName().toString());
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        } else {
            this.statusLabel.label = L10n.lang("bbsmocap.setup.savefail");
            this.statusLabel.color(MocapUiTheme.ACCENT_CORAL);
        }
    }

    private void applyToSceneActor() {
        if (this.clip.isEmpty()) {
            this.statusLabel.label = L10n.lang("bbsmocap.editor.empty");
            return;
        }
        UIDashboard dashboard = BBSModClient.getDashboard();
        if (dashboard == null) {
            return;
        }
        UIFilmPanel filmPanel = dashboard.getPanel(UIFilmPanel.class);
        if (filmPanel == null || filmPanel.getData() == null) {
            this.statusLabel.label = L10n.lang("bbsmocap.editor.nofilm");
            this.statusLabel.color(MocapUiTheme.ACCENT_AMBER);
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
                this.clip,
                MocapActorConfig.getInstance(),
                replay,
                this.perBoneToggle.getValue(),
                startTick,
                replaceAll,
                step,
                worldRoot
            );
            this.statusLabel.label = L10n.lang("bbsmocap.editor.applied_keys_at").format(keys, startTick);
            this.statusLabel.color(MocapUiTheme.ACCENT_EMERALD);
        }
    }

    private void togglePlay() {
        if (this.clip.isEmpty()) {
            return;
        }
        this.playing = !this.playing;
        this.lastRenderMs = System.currentTimeMillis();
        this.playPauseBtn.label = L10n.lang(this.playing ? "bbsmocap.editor.pause" : "bbsmocap.editor.play");
    }

    private void syncTimelineBounds() {
        long dur = this.clip.getDurationMs();
        this.inTrackpad.limit(0, Math.max(1, dur));
        this.outTrackpad.limit(0, Math.max(1, dur));
        this.inTrackpad.setValue(0);
        this.outTrackpad.setValue(dur);
        this.infoLabel.label = IKey.raw(this.clip.getFrameCount() + " f | " + String.format(Locale.ROOT, "%.2fs", dur / 1000.0));
        this.syncTimelineWidget();
    }

    private void syncTimelineWidget() {
        this.timeline.setState(
            this.playheadMs,
            Math.round(this.inTrackpad.getValue()),
            Math.round(this.outTrackpad.getValue())
        );
    }

    private void updatePreviewPose() {
        MocapPose pose = this.clip.sampleAt(this.playheadMs);
        this.previewView.setStandalonePose(pose);
        this.syncTimelineWidget();
    }

    @Override
    public void render(UIContext context) {
        MocapUiTheme.drawPanelBackdrop(context.batcher, this.content.area);
        long now = System.currentTimeMillis();
        if (this.playing && !this.clip.isEmpty()) {
            long dt = this.lastRenderMs == 0L ? 0L : Math.min(100L, now - this.lastRenderMs);
            long dur = Math.max(1L, this.clip.getDurationMs());
            long next = this.playheadMs + dt;
            if (next > dur) {
                if (this.loopToggle.getValue()) {
                    next = next % (dur + 1L);
                } else {
                    next = dur;
                    this.playing = false;
                    this.playPauseBtn.label = L10n.lang("bbsmocap.editor.play");
                }
            }
            this.playheadMs = next;
            this.updatePreviewPose();
        }
        this.lastRenderMs = now;
        this.syncTimelineWidget();
        super.render(context);
    }

    @Override
    public void onClose() {
        super.onClose();
        this.playing = false;
        this.previewView.dispose();
    }
}
