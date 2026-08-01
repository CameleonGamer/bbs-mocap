package com.bbsmocap.client.ui.elements;

import com.bbsmocap.common.data.MocapBone;
import com.bbsmocap.common.data.MocapJointId;
import com.bbsmocap.common.data.MocapPose;
import com.bbsmocap.common.devices.MocapDevice;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.utils.Batcher2D;
import mchorse.bbs_mod.ui.utils.Area;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * Adaptive live tracking preview widget.
 *
 * - Adapts proportionally to the BBS window (no fullscreen).
 * - Displays single video feed, or both Kinect RGB & Depth cameras simultaneously
 *   with swap support.
 * - Overlays the virtual skeleton aligned to the video frame: joints connected by
 *   segments, green tracking points, red lost joints, and a red frame around the
 *   subject when tracking degrades (auto-hides when tracking recovers).
 * - Can also render a standalone MocapPose (for Mocap Editor playback preview).
 */
public class UIMocapSkeletonView extends UIElement {

    private static final int COLOR_BG = MocapUiTheme.BG_BOTTOM;
    private static final int COLOR_PANEL = MocapUiTheme.CARD_BG;
    private static final int COLOR_BONE = 0xFFF5F2EC;
    private static final int COLOR_BONE_SHADOW = 0xBB14120F;
    private static final int COLOR_JOINT = MocapUiTheme.ACCENT_AMBER;
    private static final int COLOR_JOINT_MID = MocapUiTheme.ACCENT_CYAN;
    private static final int COLOR_JOINT_LOST = MocapUiTheme.ACCENT_CORAL;
    private static final int COLOR_FRAME_LOST = 0xFFDC2626;
    private static final int COLOR_WARN_BG = 0xE63B2507;

    private MocapDevice device;
    private MocapPose standalonePose;
    private mchorse.bbs_mod.l10n.keys.IKey emptyMessage;
    private boolean showHudOverlay = true;
    private boolean recordingActive;
    private long recordingDurationMs;

    private int primaryTexId;
    private int primaryVersion = -1;
    private final byte[] primaryBytes = new byte[MocapDevice.PREVIEW_WIDTH * MocapDevice.PREVIEW_HEIGHT * 4];
    private ByteBuffer primaryDirect;

    private int secondaryTexId;
    private int secondaryVersion = -1;
    private final byte[] secondaryBytes = new byte[MocapDevice.PREVIEW_WIDTH * MocapDevice.PREVIEW_HEIGHT * 4];
    private ByteBuffer secondaryDirect;

    public void setDevice(MocapDevice device) {
        if (this.device != device) {
            this.device = device;
            this.primaryVersion = -1;
            this.secondaryVersion = -1;
        }
    }

    public void setStandalonePose(MocapPose pose) {
        this.standalonePose = pose;
    }

    public void setEmptyMessage(mchorse.bbs_mod.l10n.keys.IKey emptyMessage) {
        this.emptyMessage = emptyMessage;
    }

    public void setShowHudOverlay(boolean showHudOverlay) {
        this.showHudOverlay = showHudOverlay;
    }

    public void setRecordingBadge(boolean active, long durationMs) {
        this.recordingActive = active;
        this.recordingDurationMs = Math.max(0L, durationMs);
    }

    /**
     * Releases OpenGL preview textures and direct native staging buffers.
     */
    public void dispose() {
        if (this.primaryTexId > 0) {
            TextureUtil.releaseTextureId(this.primaryTexId);
            this.primaryTexId = 0;
        }
        if (this.secondaryTexId > 0) {
            TextureUtil.releaseTextureId(this.secondaryTexId);
            this.secondaryTexId = 0;
        }
        if (this.primaryDirect != null) {
            MemoryUtil.memFree(this.primaryDirect);
            this.primaryDirect = null;
        }
        if (this.secondaryDirect != null) {
            MemoryUtil.memFree(this.secondaryDirect);
            this.secondaryDirect = null;
        }
        this.primaryVersion = -1;
        this.secondaryVersion = -1;
    }

    @Override
    public void render(UIContext context) {
        super.render(context);

        Area area = this.area;
        Batcher2D batcher = context.batcher;
        MocapUiTheme.drawRoundedBox(batcher, area.x, area.y, area.w, area.h, 5.0f, MocapUiTheme.INPUT_BG);

        if (this.device == null && this.standalonePose != null) {
            this.renderStageGrid(batcher, area);
            this.renderCornerBrackets(batcher, area, 0xFF5A5248);
            this.renderSkeletonOverlay(batcher, area.x, area.y, area.w, area.h, this.standalonePose, false);
            MocapUiTheme.drawRoundedOutline(batcher, area.x, area.y, area.w, area.h, 5.0f, MocapUiTheme.CARD_BORDER);
            return;
        }

        if (this.device == null) {
            this.renderStageGrid(batcher, area);
            this.renderCornerBrackets(batcher, area, 0xFF4A443D);
            String msg = this.emptyMessage != null
                ? this.emptyMessage.get()
                : L10n.lang("bbsmocap.setup.nodevice").get();
            int tw = batcher.getFont().getWidth(msg);
            int tx = Math.round(area.x + (area.w - tw) / 2f);
            if (area.h >= 90) {
                MocapUiTheme.drawWatermarkLogo(batcher, area.mx(), area.my() - 18, 44, 0x36FFFFFF);
                batcher.text(msg, tx, area.my() + 14, MocapUiTheme.TEXT_MUTED, false);
            } else {
                batcher.text(msg, tx, Math.round(area.y + area.h / 2f - 4f), MocapUiTheme.TEXT_MUTED, false);
            }
            MocapUiTheme.drawRoundedOutline(batcher, area.x, area.y, area.w, area.h, 5.0f, MocapUiTheme.CARD_BORDER);
            return;
        }

        boolean dual = this.device.hasSecondaryPreview();
        boolean swapped = this.device.areCamerasSwapped();

        if (dual) {
            boolean horizontal = area.w >= area.h * 1.15f;
            int gap = 6;
            int paneW = horizontal ? (area.w - gap) / 2 : area.w;
            int paneH = horizontal ? area.h : (area.h - gap) / 2;

            float primaryAspect = this.device.getPreviewAspect();
            float depthAspect = 4.0f / 3.0f;
            Area fitA = fitAspect(area.x, area.y, paneW, paneH, swapped ? depthAspect : primaryAspect);
            Area fitB = fitAspect(
                horizontal ? area.x + paneW + gap : area.x,
                horizontal ? area.y : area.y + paneH + gap,
                paneW,
                paneH,
                swapped ? primaryAspect : depthAspect
            );

            Area rgbArea = swapped ? fitB : fitA;
            Area depthArea = swapped ? fitA : fitB;

            this.renderPrimaryFeed(batcher, rgbArea);
            this.renderSecondaryFeed(batcher, depthArea);

            MocapPose pose = this.device.getLastPose();
            if (pose != null) {
                this.renderSkeletonOverlay(batcher, rgbArea.x, rgbArea.y, rgbArea.w, rgbArea.h, pose, this.device.isTrackingLost());
            }

            batcher.outline(rgbArea.x, rgbArea.y, rgbArea.ex(), rgbArea.ey(), MocapUiTheme.CARD_BORDER);
            batcher.outline(depthArea.x, depthArea.y, depthArea.ex(), depthArea.ey(), MocapUiTheme.CARD_BORDER);
            this.renderCornerBrackets(batcher, rgbArea, 0xBBF59E0B);
            this.renderCornerBrackets(batcher, depthArea, 0x8814B8A6);
            MocapUiTheme.drawDotPill(batcher, rgbArea.x + 8, rgbArea.y + 8, "RGB STAGE", MocapUiTheme.ACCENT_AMBER);
            MocapUiTheme.drawDotPill(batcher, depthArea.x + 8, depthArea.y + 8, "DEPTH", MocapUiTheme.ACCENT_CYAN);
        } else {
            Area fit = fitAspect(area.x, area.y, area.w, area.h, this.device.getPreviewAspect());
            batcher.box(fit.x, fit.y, fit.ex(), fit.ey(), COLOR_PANEL);
            this.renderPrimaryFeed(batcher, fit);

            MocapPose pose = this.device.getLastPose();
            if (pose != null) {
                this.renderSkeletonOverlay(batcher, fit.x, fit.y, fit.w, fit.h, pose, this.device.isTrackingLost());
            }
            batcher.outline(fit.x, fit.y, fit.ex(), fit.ey(), MocapUiTheme.CARD_BORDER);
            this.renderCornerBrackets(batcher, fit, 0xBBF59E0B);
        }

        if (this.showHudOverlay) {
            this.renderViewportHud(batcher, area);
        }
        this.renderEnvironmentBanner(batcher, area);
        MocapUiTheme.drawRoundedOutline(batcher, area.x, area.y, area.w, area.h, 5.0f, MocapUiTheme.CARD_BORDER);
    }

    private void renderStageGrid(Batcher2D batcher, Area area) {
        int step = 28;
        int gridColor = 0x1AFFFFFF;
        for (int gx = area.x + step; gx < area.ex(); gx += step) {
            batcher.box(gx, area.y + 2, gx + 1, area.ey() - 2, gridColor);
        }
        for (int gy = area.y + step; gy < area.ey(); gy += step) {
            batcher.box(area.x + 2, gy, area.ex() - 2, gy + 1, gridColor);
        }
    }

    private void renderCornerBrackets(Batcher2D batcher, Area area, int color) {
        int len = Math.min(14, Math.min(area.w, area.h) / 5);
        int m = 8;
        int x0 = area.x + m;
        int y0 = area.y + m;
        int x1 = area.ex() - m;
        int y1 = area.ey() - m;
        batcher.box(x0, y0, x0 + len, y0 + 2, color);
        batcher.box(x0, y0, x0 + 2, y0 + len, color);
        batcher.box(x1 - len, y0, x1, y0 + 2, color);
        batcher.box(x1 - 2, y0, x1, y0 + len, color);
        batcher.box(x0, y1 - 2, x0 + len, y1, color);
        batcher.box(x0, y1 - len, x0 + 2, y1, color);
        batcher.box(x1 - len, y1 - 2, x1, y1, color);
        batcher.box(x1 - 2, y1 - len, x1, y1, color);
    }

    private void renderViewportHud(Batcher2D batcher, Area area) {
        if (this.device == null || area.w < 120 || area.h < 80) {
            return;
        }
        int bottomY = area.ey() - 20;
        int cursorX = area.x + 8;

        if (this.recordingActive) {
            boolean blink = (System.currentTimeMillis() / 500L) % 2L == 0L;
            String recTxt = (blink ? "* REC " : "  REC ") + MocapUiTheme.formatDuration(this.recordingDurationMs);
            cursorX += MocapUiTheme.drawStatusPill(
                batcher, cursorX, bottomY, recTxt, 0xFFFFE4E6, 0xDD7F1D1D, MocapUiTheme.ACCENT_CORAL
            ) + 6;
        } else if (this.device.isStreaming()) {
            cursorX += MocapUiTheme.drawDotPill(
                batcher, cursorX, bottomY, "LIVE " + this.device.getFPS() + " FPS", MocapUiTheme.ACCENT_EMERALD
            ) + 6;
        } else if (this.device.isConnected()) {
            cursorX += MocapUiTheme.drawDotPill(
                batcher, cursorX, bottomY, "READY", MocapUiTheme.ACCENT_BLUE
            ) + 6;
        }

        String engine = this.device.getActiveAiEngineName();
        if (engine != null && !engine.isEmpty() && area.w >= 210) {
            MocapUiTheme.drawStatusPill(
                batcher, cursorX, bottomY, engine,
                MocapUiTheme.TEXT_SECONDARY, 0xDE211F1C, MocapUiTheme.CARD_BORDER_LIGHT
            );
        }

        if (this.device.isStreaming()) {
            int qPct = Math.max(0, Math.min(100, Math.round(this.device.getTrackingQuality())));
            int qColor = qPct >= 70 ? MocapUiTheme.ACCENT_EMERALD : (qPct >= 45 ? MocapUiTheme.ACCENT_AMBER : MocapUiTheme.ACCENT_CORAL);
            String qTxt = qPct + "%";
            int qw = batcher.getFont().getWidth(qTxt) + 22;
            MocapUiTheme.drawDotPill(batcher, area.ex() - qw - 8, bottomY, qTxt, qColor);
        }
    }

    private void renderEnvironmentBanner(Batcher2D batcher, Area area) {
        if (this.device == null || !this.device.isConnected() || !this.device.requiresEnvironmentCapture()) {
            return;
        }

        if (this.device.isEnvironmentCountdownActive()) {
            int secs = this.device.getEnvironmentCountdownSeconds();
            float prog = this.device.getEnvironmentCountdownProgress();
            String banner = L10n.lang("bbsmocap.config.envcountdown").format(secs).get();
            drawBannerWithBar(batcher, area, banner, prog, 0xEB231D15, MocapUiTheme.ACCENT_AMBER, MocapUiTheme.ACCENT_AMBER);
            return;
        }

        if (this.device.isEnvironmentCapturing()) {
            float prog = this.device.getEnvironmentCaptureProgress();
            int pct = Math.max(0, Math.min(100, Math.round(prog * 100.0f)));
            String banner = L10n.lang("bbsmocap.config.envcapturing_pct").format(pct).get();
            drawBannerWithBar(batcher, area, banner, prog, 0xEB181D26, MocapUiTheme.ACCENT_BLUE, MocapUiTheme.ACCENT_BLUE);
            return;
        }

        if (!this.device.isEnvironmentCaptured()) {
            String warn = L10n.lang("bbsmocap.setup.envrequired").get();
            drawBannerWithBar(batcher, area, warn, -1.0f, 0xEB231D15, MocapUiTheme.ACCENT_AMBER, 0);
            return;
        }

        long completedAgo = System.currentTimeMillis() - this.device.getEnvironmentCompletedAtMs();
        if (this.device.getEnvironmentCompletedAtMs() > 0L && completedAgo >= 0L && completedAgo < 4000L) {
            String done = L10n.lang("bbsmocap.config.envdone").get();
            drawBannerWithBar(batcher, area, done, 1.0f, 0xEB16231B, MocapUiTheme.ACCENT_EMERALD, MocapUiTheme.ACCENT_EMERALD);
        }
    }

    private static void drawBannerWithBar(
        Batcher2D batcher, Area area, String text, float progress, int bgColor, int textColor, int barColor
    ) {
        int tw = batcher.getFont().getWidth(text);
        int boxW = Math.max(tw + 26, Math.min(area.w - 20, 276));
        int bx = Math.round(area.x + (area.w - boxW) / 2f);
        int by = area.y + 10;
        int tx = Math.round(bx + (boxW - tw) / 2f);
        int boxH = progress >= 0.0f ? 28 : 20;

        MocapUiTheme.drawRoundedBox(batcher, bx, by, boxW, boxH, 5.0f, bgColor);
        MocapUiTheme.drawRoundedOutline(batcher, bx, by, boxW, boxH, 5.0f, MocapUiTheme.CARD_BORDER_LIGHT);
        batcher.text(text, tx, by + 5, textColor, false);
        if (progress >= 0.0f) {
            MocapUiTheme.drawProgressBar(batcher, bx + 8, by + 17, boxW - 16, 5, progress, barColor);
        }
    }

    private void renderSkeletonOverlay(Batcher2D batcher, int x, int y, int w, int h, MocapPose pose, boolean trackingLost) {
        // Draw detected physical floor plane line + compact pill
        if (pose.hasFloor()) {
            float fy = y + Math.max(0.4f, Math.min(0.98f, pose.getFloorNormY())) * h;
            int pad = Math.max(10, Math.round(w * 0.06f));
            for (int segX = x + pad; segX < x + w - pad; segX += 14) {
                int endX = Math.min(x + w - pad, segX + 8);
                MocapUiTheme.drawLine(batcher, segX, fy, endX, fy, 1.5f, 0xCC14B8A6);
            }
            String floorTag = String.format(Locale.ROOT, "FLOOR OK %.1f deg", pose.getCameraTiltDeg());
            MocapUiTheme.drawStatusPill(
                batcher, x + pad, Math.round(fy - 16f), floorTag,
                MocapUiTheme.ACCENT_EMERALD, 0xCC0D2421, MocapUiTheme.ACCENT_EMERALD_DIM
            );
        }

        // Draw dark bone shadow + bright skeletal segment
        for (String[] seg : MocapJointId.SEGMENTS) {
            MocapBone a = pose.getBone(seg[0]);
            MocapBone b = pose.getBone(seg[1]);
            if (a == null || b == null) {
                continue;
            }
            float ax = projectX(a, x, w);
            float ay = projectY(a, y, h);
            float bx = projectX(b, x, w);
            float by = projectY(b, y, h);
            boolean segLost = a.isLost() || b.isLost();
            int segColor = segLost ? 0xCCFB7185 : COLOR_BONE;
            MocapUiTheme.drawLine(batcher, ax, ay, bx, by, 4.0f, COLOR_BONE_SHADOW);
            MocapUiTheme.drawLine(batcher, ax, ay, bx, by, 2.1f, segColor);
        }

        // Draw confidence-colored joint tracking markers
        for (MocapBone bone : pose.getBones().values()) {
            float px = projectX(bone, x, w);
            float py = projectY(bone, y, h);
            boolean lost = bone.isLost();
            int color = lost
                ? COLOR_JOINT_LOST
                : (bone.getConfidence() >= 0.55f ? COLOR_JOINT : COLOR_JOINT_MID);
            float radius = lost ? 4.5f : 3.2f;
            batcher.outlineCenter(px, py, radius + 1.1f, 0xBB14120F);
            batcher.outlineCenter(px, py, radius, color);
        }

        // Draw subtle red bounding frame around subject when poorly positioned or body part lost
        if (trackingLost) {
            int fx = x + 4;
            int fy = y + 4;
            int fw = Math.max(16, w - 8);
            int fh = Math.max(16, h - 8);
            if (pose.hasSubjectBounds()) {
                fx = x + Math.round(pose.getBoundMinX() * w);
                fy = y + Math.round(pose.getBoundMinY() * h);
                fw = Math.max(20, Math.round((pose.getBoundMaxX() - pose.getBoundMinX()) * w));
                fh = Math.max(20, Math.round((pose.getBoundMaxY() - pose.getBoundMinY()) * h));
            }
            batcher.outline(fx, fy, fx + fw, fy + fh, COLOR_FRAME_LOST, 2);
        }
    }

    private static float projectX(MocapBone bone, int x, int w) {
        if (bone.hasPreviewPos()) {
            return x + bone.getPreviewNormalizedPos().x * w;
        }
        float scale = Math.min(w, w * 0.75f) * 0.42f;
        return x + w * 0.5f + bone.getWorldPosition().x * scale;
    }

    private static float projectY(MocapBone bone, int y, int h) {
        if (bone.hasPreviewPos()) {
            return y + bone.getPreviewNormalizedPos().y * h;
        }
        float scale = h * 0.45f;
        return y + h * 0.88f - bone.getWorldPosition().y * scale;
    }

    private void renderPrimaryFeed(Batcher2D batcher, Area target) {
        int ver = this.device.getPrimaryPreviewVersion();
        if (ver != this.primaryVersion && this.device.getPrimaryPreviewBytes(this.primaryBytes)) {
            this.primaryTexId = this.uploadRgba(this.primaryTexId, this.primaryBytes, true);
            this.primaryVersion = ver;
        }
        if (this.primaryTexId > 0) {
            batcher.texturedBox(
                this.primaryTexId,
                0xFFFFFFFF,
                target.x,
                target.y,
                target.w,
                target.h,
                0,
                0,
                MocapDevice.PREVIEW_WIDTH,
                MocapDevice.PREVIEW_HEIGHT,
                MocapDevice.PREVIEW_WIDTH,
                MocapDevice.PREVIEW_HEIGHT
            );
        }
    }

    private void renderSecondaryFeed(Batcher2D batcher, Area target) {
        int ver = this.device.getSecondaryPreviewVersion();
        if (ver != this.secondaryVersion && this.device.getSecondaryPreviewBytes(this.secondaryBytes)) {
            this.secondaryTexId = this.uploadRgba(this.secondaryTexId, this.secondaryBytes, false);
            this.secondaryVersion = ver;
        }
        if (this.secondaryTexId > 0) {
            batcher.texturedBox(
                this.secondaryTexId,
                0xFFFFFFFF,
                target.x,
                target.y,
                target.w,
                target.h,
                0,
                0,
                MocapDevice.PREVIEW_WIDTH,
                MocapDevice.PREVIEW_HEIGHT,
                MocapDevice.PREVIEW_WIDTH,
                MocapDevice.PREVIEW_HEIGHT
            );
        }
    }

    private int uploadRgba(int existingTexId, byte[] rgba, boolean isPrimary) {
        ByteBuffer direct = isPrimary ? this.primaryDirect : this.secondaryDirect;
        if (direct == null || direct.capacity() < rgba.length) {
            if (direct != null) {
                MemoryUtil.memFree(direct);
            }
            direct = MemoryUtil.memAlloc(rgba.length);
            if (isPrimary) {
                this.primaryDirect = direct;
            } else {
                this.secondaryDirect = direct;
            }
        }
        direct.clear();
        direct.put(rgba).flip();

        int prevActive = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        int prevBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int prevRowLen = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        int prevSkipPix = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
        int prevSkipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
        int prevAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);

        try {
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);

            int texId = existingTexId;
            if (texId <= 0) {
                texId = TextureUtil.generateTextureId();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texId);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexImage2D(
                    GL11.GL_TEXTURE_2D,
                    0,
                    GL11.GL_RGBA8,
                    MocapDevice.PREVIEW_WIDTH,
                    MocapDevice.PREVIEW_HEIGHT,
                    0,
                    GL11.GL_RGBA,
                    GL11.GL_UNSIGNED_BYTE,
                    direct
                );
            } else {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texId);
                GL11.glTexSubImage2D(
                    GL11.GL_TEXTURE_2D,
                    0,
                    0,
                    0,
                    MocapDevice.PREVIEW_WIDTH,
                    MocapDevice.PREVIEW_HEIGHT,
                    GL11.GL_RGBA,
                    GL11.GL_UNSIGNED_BYTE,
                    direct
                );
            }
            return texId;
        } finally {
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, prevRowLen);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, prevSkipPix);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, prevSkipRows);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, prevAlign);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevBinding);
            GlStateManager._activeTexture(prevActive);
        }
    }

    private static Area fitAspect(int x, int y, int w, int h, float targetAspect) {
        if (w <= 0 || h <= 0) {
            return new Area(x, y, Math.max(1, w), Math.max(1, h));
        }
        float safeAspect = targetAspect > 0.1f ? targetAspect : (4.0f / 3.0f);
        float boxAspect = (float) w / (float) h;
        int fitW = w;
        int fitH = h;
        if (boxAspect > safeAspect) {
            fitW = Math.round(h * safeAspect);
        } else {
            fitH = Math.round(w / safeAspect);
        }
        return new Area(x + (w - fitW) / 2, y + (h - fitH) / 2, fitW, fitH);
    }
}
