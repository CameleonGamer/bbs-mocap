package com.bbsmocap.client.ui.elements;

import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.recording.MocapClip;
import mchorse.bbs_mod.graphics.window.Window;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.utils.Batcher2D;
import mchorse.bbs_mod.ui.utils.Area;

import java.util.List;
import java.util.function.Consumer;

/**
 * Interactive dark-studio NLE timeline scrubber displaying clip duration,
 * keyframe density ticks, shaded [In, Out] trim region, and draggable playhead.
 */
public class UIClipTimeline extends UIElement {

    private MocapClip clip;
    private long playheadMs;
    private long inMs;
    private long outMs;
    private boolean dragging;
    private Consumer<Long> onScrub;
    private Consumer<Long> onSetIn;
    private Consumer<Long> onSetOut;

    public void setClip(MocapClip clip) {
        this.clip = clip;
    }

    public void setState(long playheadMs, long inMs, long outMs) {
        this.playheadMs = Math.max(0L, playheadMs);
        this.inMs = Math.max(0L, inMs);
        this.outMs = Math.max(0L, outMs);
    }

    public void setCallbacks(Consumer<Long> onScrub, Consumer<Long> onSetIn, Consumer<Long> onSetOut) {
        this.onScrub = onScrub;
        this.onSetIn = onSetIn;
        this.onSetOut = onSetOut;
    }

    @Override
    protected boolean subMouseClicked(UIContext context) {
        if (this.area.isInside(context) && this.clip != null && !this.clip.isEmpty()) {
            long targetMs = this.mouseToTimeMs(context);
            if (context.mouseButton == 1 || Window.isCtrlPressed()) {
                if (this.onSetOut != null) {
                    this.onSetOut.accept(targetMs);
                }
                return true;
            }
            if (Window.isShiftPressed()) {
                if (this.onSetIn != null) {
                    this.onSetIn.accept(targetMs);
                }
                return true;
            }
            if (context.mouseButton == 0) {
                this.dragging = true;
                this.emitScrub(targetMs);
                return true;
            }
        }
        return super.subMouseClicked(context);
    }

    @Override
    protected boolean subMouseReleased(UIContext context) {
        this.dragging = false;
        return super.subMouseReleased(context);
    }

    @Override
    public void render(UIContext context) {
        if (this.dragging) {
            if (!Window.isMouseButtonPressed(0)) {
                this.dragging = false;
            } else {
                this.emitScrub(this.mouseToTimeMs(context));
            }
        }

        super.render(context);

        Area a = this.area;
        if (a.w < 40 || a.h < 28) {
            return;
        }
        Batcher2D b = context.batcher;
        MocapUiTheme.drawRoundedBox(b, a.x, a.y, a.w, a.h, 5.0f, MocapUiTheme.PANEL_BG);
        MocapUiTheme.drawRoundedOutline(b, a.x, a.y, a.w, a.h, 5.0f, MocapUiTheme.CARD_BORDER);

        long dur = (this.clip != null && !this.clip.isEmpty()) ? Math.max(1L, this.clip.getDurationMs()) : 0L;
        int padX = 10;
        int tx0 = a.x + padX;
        int tx1 = a.ex() - padX;
        int tw = Math.max(10, tx1 - tx0);
        int ty0 = a.y + 19;
        int ty1 = a.ey() - 7;

        // Top metadata row: current playhead / total + shortcut hint + range info
        String curStr = MocapUiTheme.formatDuration(this.playheadMs) + " / " + MocapUiTheme.formatDuration(dur);
        b.text(curStr, tx0, a.y + 6, MocapUiTheme.TEXT_PRIMARY, false);
        if (dur > 0L) {
            String rangeStr = L10n.lang("bbsmocap.editor.range").format(
                MocapUiTheme.formatDuration(this.inMs), MocapUiTheme.formatDuration(this.outMs)
            ).get();
            int rw = b.getFont().getWidth(rangeStr);
            int rightX = tx1 - rw;
            // Too narrow: the amber markers and the Start/End fields already show the range
            if (rightX >= tx0 + b.getFont().getWidth(curStr) + 10) {
                b.text(rangeStr, rightX, a.y + 6, MocapUiTheme.TEXT_SECONDARY, false);
            }

            String hint = L10n.lang("bbsmocap.editor.timeline_hint").get();
            int cw = b.getFont().getWidth(curStr);
            int hw = b.getFont().getWidth(hint);
            int avail = rightX - (tx0 + cw + 20);
            if (avail >= hw) {
                int hx = tx0 + cw + 10 + (avail - hw) / 2;
                b.text(hint, hx, a.y + 6, MocapUiTheme.TEXT_MUTED, false);
            }
        }

        // Groove track background
        MocapUiTheme.drawRoundedBox(b, tx0, ty0, tw, ty1 - ty0, 3.0f, MocapUiTheme.INPUT_BG);
        MocapUiTheme.drawRoundedOutline(b, tx0, ty0, tw, ty1 - ty0, 3.0f, MocapUiTheme.CARD_BORDER);

        if (dur <= 0L) {
            return;
        }

        // Time ruler markers every ~1.0s
        double stepMs = dur > 15000L ? 2000.0 : (dur > 5000L ? 1000.0 : 500.0);
        for (double t = 0.0; t <= dur; t += stepMs) {
            int gx = tx0 + (int) Math.round((t / dur) * tw);
            b.box(gx, ty0 + 2, gx + 1, ty1 - 2, 0x22F5F2EC);
        }

        // Sample density ticks from recorded frames
        List<MocapPose> frames = this.clip.getFrames();
        int stride = Math.max(1, frames.size() / Math.max(20, tw / 3));
        for (int i = 0; i < frames.size(); i += stride) {
            float ratio = Math.max(0.0f, Math.min(1.0f, frames.get(i).getTimeMs() / (float) dur));
            int fx = tx0 + Math.round(ratio * tw);
            b.box(fx, ty1 - 5, fx + 1, ty1 - 2, 0x77F59E0B);
        }

        // Shaded [In, Out] range
        long safeIn = Math.max(0L, Math.min(dur, this.inMs));
        long safeOut = Math.max(safeIn, Math.min(dur, this.outMs > 0L ? this.outMs : dur));
        int inX = tx0 + Math.round((safeIn / (float) dur) * tw);
        int outX = tx0 + Math.round((safeOut / (float) dur) * tw);
        if (outX > inX) {
            b.box(inX, ty0 + 1, outX, ty1 - 1, 0x2CF59E0B);
            b.box(inX, ty0 + 1, outX, ty0 + 2, 0xCCF59E0B);
        }

        // In / Out markers, both amber like the selected range; the playhead is the only white one
        MocapUiTheme.drawRoundedBox(b, inX - 1.5f, ty0 - 1, 3, ty1 - ty0 + 2, 1.5f, MocapUiTheme.ACCENT_AMBER);
        MocapUiTheme.drawRoundedBox(b, outX - 1.5f, ty0 - 1, 3, ty1 - ty0 + 2, 1.5f, MocapUiTheme.ACCENT_AMBER);

        // Playhead cursor needle + cap
        float playRatio = Math.max(0.0f, Math.min(1.0f, this.playheadMs / (float) dur));
        int px = tx0 + Math.round(playRatio * tw);
        b.box(px, ty0 - 2, px + 2, ty1 + 2, MocapUiTheme.TEXT_PRIMARY);
        MocapUiTheme.drawCircle(b, px + 1.0f, ty0 - 2.0f, 3.2f, MocapUiTheme.TEXT_PRIMARY);
    }

    private long mouseToTimeMs(UIContext context) {
        if (this.clip == null || this.clip.isEmpty()) {
            return 0L;
        }
        int tx0 = this.area.x + 10;
        int tw = Math.max(10, this.area.w - 20);
        float ratio = (context.mouseX - tx0) / (float) tw;
        ratio = Math.max(0.0f, Math.min(1.0f, ratio));
        return Math.round(ratio * this.clip.getDurationMs());
    }

    private void emitScrub(long ms) {
        this.playheadMs = ms;
        if (this.onScrub != null) {
            this.onScrub.accept(ms);
        }
    }
}
