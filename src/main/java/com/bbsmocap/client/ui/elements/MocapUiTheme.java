package com.bbsmocap.client.ui.elements;

import mchorse.bbs_mod.l10n.L10n;
import com.bbsmocap.common.devices.MocapDevice;
import com.bbsmocap.common.MocapIcons;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.graphics.texture.Texture;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.resources.Link;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.UIElement;
import mchorse.bbs_mod.ui.framework.elements.UIScrollView;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIButton;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIIcon;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIToggle;
import mchorse.bbs_mod.ui.framework.elements.input.UITrackpad;
import mchorse.bbs_mod.ui.framework.elements.input.list.UILabelList;
import mchorse.bbs_mod.ui.framework.elements.input.list.UIStringList;
import mchorse.bbs_mod.ui.framework.elements.input.text.UITextbox;
import mchorse.bbs_mod.ui.framework.elements.utils.Batcher2D;
import mchorse.bbs_mod.ui.framework.elements.utils.FontRenderer;
import mchorse.bbs_mod.ui.framework.elements.utils.UILabel;
import mchorse.bbs_mod.ui.framework.elements.utils.UIText;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.ui.utils.Label;
import mchorse.bbs_mod.ui.utils.icons.Icon;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Concept C — Warm Amber Cinema design system (Rokoko / Premiere / camera-rig studio aesthetic):
 * - Warm dark studio neutrals (#171614 window, #211F1C panels, #2C2925 controls, #38342F borders)
 * - Cinema amber primary accent (#F59E0B), studio teal health/floor (#14B8A6), broadcast red REC (#DC2626)
 * - Signature widgets: segmented VU quality bar, rotary Kinect tilt dial, warm viewfinder brackets
 */
public final class MocapUiTheme {

    // Warm Amber Cinema studio palette
    public static final int BG_WINDOW = 0xFF171614;
    public static final int BG_TOP = 0xFF1A1815;
    public static final int BG_BOTTOM = 0xFF11100F;

    public static final int HEADER_BAR = 0xFF1C1A17;
    public static final int PANEL_BG = 0xFF211F1C;
    public static final int PANEL_HEADER = 0xFF272420;
    public static final int PANEL_ELEVATED = 0xFF2C2925;

    public static final int CARD_BG = PANEL_BG;
    public static final int CARD_BG_ELEVATED = PANEL_ELEVATED;
    public static final int CARD_HEADER_BG = PANEL_HEADER;
    public static final int CARD_BORDER = 0xFF38342F;
    public static final int CARD_BORDER_LIGHT = 0xFF4A443D;
    public static final int BORDER_CONTROL = 0xFF443F38;

    public static final int INPUT_BG = 0xFF141311;
    public static final int CTRL_BG = 0xFF2C2925;
    public static final int CTRL_HOVER = 0xFF3A352F;
    public static final int CTRL_PRESSED = 0xFF211F1C;

    // Accents: amber = active/primary, teal = healthy/ready, red = recording/error
    public static final int ACCENT_AMBER = 0xFFF59E0B;
    public static final int ACCENT_TEAL = 0xFF14B8A6;
    public static final int ACCENT_TEAL_DIM = 0x3314B8A6;
    public static final int ACCENT_RED = 0xFFDC2626;

    // Button fills, dark enough for TEXT_PRIMARY to stay above 4.5:1
    public static final int PRIMARY_FILL = 0xFFA34A08;
    public static final int DANGER_FILL = 0xFF991B1B;
    public static final int RECORD_FILL = 0xFFB91C1C;

    public static final int TEXT_PRIMARY = 0xFFF5F2EC;
    public static final int TEXT_SECONDARY = 0xFFB8B2A6;
    /** Hints and captions: 5.5:1 on PANEL_BG. */
    public static final int TEXT_MUTED = 0xFF9C9588;
    public static final int TEXT_DISABLED = 0xFF6F695F;
    /** ACCENT_RED is only 3.4:1 on panels, so error text uses this lighter red. */
    public static final int TEXT_ERROR = 0xFFF87171;

    /** Height of the title bar shared by the dashboard panels: title on line 1, status on line 2. */
    public static final int HEADER_HEIGHT = 38;

    private static final int ARC_STEPS = 7;

    private MocapUiTheme() {}

    public static void drawPanelBackdrop(Batcher2D b, Area area) {
        if (b == null || area == null || area.w <= 0 || area.h <= 0) {
            return;
        }
        b.box(area.x, area.y, area.ex(), area.ey(), BG_WINDOW);
    }

    public static void drawWindowHeader(Batcher2D b, Area area, int height) {
        if (b == null || area == null || area.w <= 0 || height <= 0) {
            return;
        }
        b.box(area.x, area.y, area.ex(), area.y + height, HEADER_BAR);
        b.box(area.x, area.y + height - 1, area.ex(), area.y + height, CARD_BORDER);
        if (area.w >= 140) {
            b.box(area.x, area.y + height - 2, Math.min(area.ex(), area.x + 120), area.y + height, ACCENT_AMBER);
        }
        if (height >= 30 && area.w >= 48) {
            drawAppLogoBadge(b, area.x + 12, area.y + 8, 22);
        }
    }

    public static Texture getSmoothTexture(Link link) {
        if (link == null) {
            return null;
        }
        int prevActive = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        int prevBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            Texture tex = BBSModClient.getTextures().getTexture(link, GL11.GL_LINEAR);
            if (tex != null && !tex.isLinear()) {
                tex.bind();
                tex.setFilter(GL11.GL_LINEAR);
            }
            return tex;
        } catch (Throwable ignored) {
            return null;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevBinding);
            GlStateManager._activeTexture(prevActive);
        }
    }

    public static void drawAppLogoBadge(Batcher2D b, int x, int y, int size) {
        if (b == null || size < 10) {
            return;
        }
        drawRoundedGradientVBox(b, x, y, size, size, 5.0f, 0xFF2C2925, 0xFF1C1A17);
        drawRoundedOutline(b, x, y, size, size, 5.0f, 0xFFB45309);
        Texture tex = getSmoothTexture(MocapIcons.MOCAP_LIGHT_LINK);
        if (tex != null) {
            int inner = size - 4;
            b.fullTexturedBox(tex, ACCENT_AMBER, x + 2, y + 2, inner, inner);
        }
    }

    public static void drawWatermarkLogo(Batcher2D b, int cx, int cy, int size, int tint) {
        if (b == null || size <= 4) {
            return;
        }
        Texture tex = getSmoothTexture(MocapIcons.MOCAP_LIGHT_LINK);
        if (tex != null) {
            b.fullTexturedBox(tex, tint, cx - size / 2, cy - size / 2, size, size);
        }
    }

    public static void drawCard(Batcher2D b, int x, int y, int w, int h, int accentColor) {
        drawCard(b, x, y, w, h, accentColor, null);
    }

    public static void drawCard(Batcher2D b, int x, int y, int w, int h, int accentColor, String headerTitle) {
        if (b == null || w <= 4 || h <= 4) {
            return;
        }
        float r = 5.0f;
        drawRoundedBox(b, x, y, w, h, r, PANEL_BG);

        if (headerTitle != null && !headerTitle.isEmpty()) {
            int headerH = Math.min(h, 21);
            drawRoundedTopBox(b, x + 1, y + 1, w - 2, headerH - 1, r - 1.0f, PANEL_HEADER);
            b.box(x + 1, y + headerH - 1, x + w - 1, y + headerH, CARD_BORDER);
            drawCircle(b, x + 10, y + headerH * 0.5f, 2.3f, accentColor);
            b.text(b.getFont().limitToWidth(headerTitle, Math.max(8, w - 24)), x + 17, y + 7, TEXT_PRIMARY, false);
        }

        drawRoundedOutline(b, x, y, w, h, r, CARD_BORDER);
    }

    public static void drawSectionHeader(Batcher2D b, int x, int y, int w, String title, int accentColor) {
        if (b == null || title == null) {
            return;
        }
        drawCircle(b, x + 4, y + 6, 2.2f, accentColor);
        b.text(title, x + 10, y + 2, TEXT_SECONDARY, false);
        FontRenderer font = b.getFont();
        int tw = font != null ? font.getWidth(title) : title.length() * 6;
        int lineStart = x + 15 + tw;
        if (lineStart < x + w - 4) {
            b.box(lineStart, y + 6, x + w, y + 7, CARD_BORDER);
        }
    }

    public static int drawStatusPill(Batcher2D b, int x, int y, String text, int textColor, int bgColor, int borderColor) {
        if (b == null || text == null || text.isEmpty()) {
            return 0;
        }
        FontRenderer font = b.getFont();
        int tw = font != null ? font.getWidth(text) : text.length() * 6;
        int w = tw + 14;
        int h = 15;
        drawRoundedBox(b, x, y, w, h, 7.5f, bgColor);
        drawRoundedOutline(b, x, y, w, h, 7.5f, borderColor);
        b.text(text, x + 7, y + 4, textColor, false);
        return w;
    }

    public static int drawDotPill(Batcher2D b, int x, int y, String text, int dotColor) {
        return drawDotPill(b, x, y, text, dotColor, PANEL_ELEVATED, CARD_BORDER_LIGHT);
    }

    public static int drawDotPill(Batcher2D b, int x, int y, String text, int dotColor, int bgColor, int borderColor) {
        if (b == null || text == null || text.isEmpty()) {
            return 0;
        }
        FontRenderer font = b.getFont();
        int tw = font != null ? font.getWidth(text) : text.length() * 6;
        int w = tw + 22;
        int h = 15;
        drawRoundedBox(b, x, y, w, h, 7.5f, bgColor);
        drawRoundedOutline(b, x, y, w, h, 7.5f, borderColor);
        drawCircle(b, x + 8, y + h * 0.5f, 2.5f, dotColor);
        b.text(text, x + 14, y + 4, TEXT_PRIMARY, false);
        return w;
    }

    public static void drawProgressBar(Batcher2D b, int x, int y, int w, int h, float progress, int color) {
        if (b == null || w <= 4 || h <= 2) {
            return;
        }
        float clamped = Math.max(0.0f, Math.min(1.0f, progress));
        float r = Math.min(4.0f, h * 0.5f);
        drawRoundedBox(b, x, y, w, h, r, INPUT_BG);
        drawRoundedOutline(b, x, y, w, h, r, CARD_BORDER);
        int fillW = Math.round((w - 2) * clamped);
        if (fillW >= 3) {
            drawRoundedBox(b, x + 1, y + 1, fillW, h - 2, Math.max(1.0f, r - 1.0f), color);
        }
    }

    public static void drawDivider(Batcher2D b, int x, int y, int w) {
        if (b != null && w > 2) {
            b.box(x, y, x + w, y + 1, CARD_BORDER);
        }
    }

    // -------------------------------------------------------------------------
    // Smooth GPU Vector Primitives (Rounded Rectangles, Outlines, Circles)
    // -------------------------------------------------------------------------

    public static void drawRoundedBox(Batcher2D b, float x, float y, float w, float h, float radius, int color) {
        if (b == null || b.getContext() == null || w <= 0.5f || h <= 0.5f) {
            return;
        }
        float r = Math.max(0.0f, Math.min(radius, Math.min(w, h) * 0.5f));
        if (r < 0.75f) {
            b.box(x, y, x + w, y + h, color);
            return;
        }

        b.flush();
        Matrix4f mat = b.getContext().getMatrices().peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        try {
            BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);

            float cx = x + w * 0.5f;
            float cy = y + h * 0.5f;
            buf.vertex(mat, cx, cy, 0.0f).color(color);

            emitRoundedPerimeter(buf, mat, x, y, w, h, r, color, true);
            BufferRenderer.drawWithGlobalProgram(buf.end());
        } finally {
            RenderSystem.enableCull();
        }
    }

    public static void drawRoundedTopBox(Batcher2D b, float x, float y, float w, float h, float radius, int color) {
        if (b == null || b.getContext() == null || w <= 0.5f || h <= 0.5f) {
            return;
        }
        float r = Math.max(0.0f, Math.min(radius, Math.min(w * 0.5f, h)));
        if (r < 0.75f) {
            b.box(x, y, x + w, y + h, color);
            return;
        }

        b.flush();
        Matrix4f mat = b.getContext().getMatrices().peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        try {
            BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);

            buf.vertex(mat, x + w * 0.5f, y + h * 0.5f, 0.0f).color(color);
            emitArc(buf, mat, x + r, y + r, r, Math.PI, Math.PI * 1.5, color);
            emitArc(buf, mat, x + w - r, y + r, r, Math.PI * 1.5, Math.PI * 2.0, color);
            buf.vertex(mat, x + w, y + h, 0.0f).color(color);
            buf.vertex(mat, x, y + h, 0.0f).color(color);
            buf.vertex(mat, x, y + r, 0.0f).color(color);

            BufferRenderer.drawWithGlobalProgram(buf.end());
        } finally {
            RenderSystem.enableCull();
        }
    }

    public static void drawRoundedGradientVBox(
        Batcher2D b, float x, float y, float w, float h, float radius, int topColor, int bottomColor
    ) {
        if (b == null || b.getContext() == null || w <= 0.5f || h <= 0.5f) {
            return;
        }
        float r = Math.max(0.0f, Math.min(radius, Math.min(w, h) * 0.5f));
        if (r < 0.75f) {
            b.gradientVBox(x, y, x + w, y + h, topColor, bottomColor);
            return;
        }

        b.flush();
        Matrix4f mat = b.getContext().getMatrices().peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        try {
            BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);

            float cx = x + w * 0.5f;
            float cy = y + h * 0.5f;
            buf.vertex(mat, cx, cy, 0.0f).color(lerpArgb(topColor, bottomColor, 0.5f));

            emitArcGrad(buf, mat, x + r, y + r, r, Math.PI, Math.PI * 1.5, y, h, topColor, bottomColor);
            emitArcGrad(buf, mat, x + w - r, y + r, r, Math.PI * 1.5, Math.PI * 2.0, y, h, topColor, bottomColor);
            emitArcGrad(buf, mat, x + w - r, y + h - r, r, 0.0, Math.PI * 0.5, y, h, topColor, bottomColor);
            emitArcGrad(buf, mat, x + r, y + h - r, r, Math.PI * 0.5, Math.PI, y, h, topColor, bottomColor);

            float firstY = y + r;
            buf.vertex(mat, x, firstY, 0.0f).color(lerpArgb(topColor, bottomColor, (firstY - y) / h));
            BufferRenderer.drawWithGlobalProgram(buf.end());
        } finally {
            RenderSystem.enableCull();
        }
    }

    public static void drawRoundedOutline(Batcher2D b, float x, float y, float w, float h, float radius, int color) {
        if (b == null || b.getContext() == null || w <= 2.0f || h <= 2.0f) {
            return;
        }
        float r = Math.max(0.0f, Math.min(radius, Math.min(w, h) * 0.5f));
        if (r < 0.75f) {
            b.outline(x, y, x + w, y + h, color);
            return;
        }

        b.flush();
        Matrix4f mat = b.getContext().getMatrices().peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        try {
            BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_STRIP, VertexFormats.POSITION_COLOR);

            float t = 1.0f;
            float ir = Math.max(0.0f, r - t);
            emitRingCorner(buf, mat, x + r, y + r, r, ir, Math.PI, Math.PI * 1.5, color);
            emitRingCorner(buf, mat, x + w - r, y + r, r, ir, Math.PI * 1.5, Math.PI * 2.0, color);
            emitRingCorner(buf, mat, x + w - r, y + h - r, r, ir, 0.0, Math.PI * 0.5, color);
            emitRingCorner(buf, mat, x + r, y + h - r, r, ir, Math.PI * 0.5, Math.PI, color);
            buf.vertex(mat, x, y + r, 0.0f).color(color);
            buf.vertex(mat, x + t, y + r, 0.0f).color(color);

            BufferRenderer.drawWithGlobalProgram(buf.end());
        } finally {
            RenderSystem.enableCull();
        }
    }

    public static void drawCircle(Batcher2D b, float cx, float cy, float radius, int color) {
        if (b == null || b.getContext() == null || radius <= 0.3f) {
            return;
        }
        b.flush();
        Matrix4f mat = b.getContext().getMatrices().peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        try {
            BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);

            buf.vertex(mat, cx, cy, 0.0f).color(color);
            int segs = 16;
            for (int i = 0; i <= segs; i++) {
                double ang = (i / (double) segs) * Math.PI * 2.0;
                buf.vertex(mat, (float) (cx + Math.cos(ang) * radius), (float) (cy + Math.sin(ang) * radius), 0.0f).color(color);
            }
            BufferRenderer.drawWithGlobalProgram(buf.end());
        } finally {
            RenderSystem.enableCull();
        }
    }

    private static void emitRoundedPerimeter(
        BufferBuilder buf, Matrix4f mat, float x, float y, float w, float h, float r, int color, boolean closeLoop
    ) {
        emitArc(buf, mat, x + r, y + r, r, Math.PI, Math.PI * 1.5, color);
        emitArc(buf, mat, x + w - r, y + r, r, Math.PI * 1.5, Math.PI * 2.0, color);
        emitArc(buf, mat, x + w - r, y + h - r, r, 0.0, Math.PI * 0.5, color);
        emitArc(buf, mat, x + r, y + h - r, r, Math.PI * 0.5, Math.PI, color);
        if (closeLoop) {
            buf.vertex(mat, x, y + r, 0.0f).color(color);
        }
    }

    private static void emitArc(
        BufferBuilder buf, Matrix4f mat, float cx, float cy, float r, double a0, double a1, int color
    ) {
        for (int i = 0; i <= ARC_STEPS; i++) {
            double a = a0 + (a1 - a0) * (i / (double) ARC_STEPS);
            buf.vertex(mat, (float) (cx + Math.cos(a) * r), (float) (cy + Math.sin(a) * r), 0.0f).color(color);
        }
    }

    private static void emitArcGrad(
        BufferBuilder buf, Matrix4f mat, float cx, float cy, float r, double a0, double a1,
        float topY, float totalH, int topColor, int botColor
    ) {
        for (int i = 0; i <= ARC_STEPS; i++) {
            double a = a0 + (a1 - a0) * (i / (double) ARC_STEPS);
            float vx = (float) (cx + Math.cos(a) * r);
            float vy = (float) (cy + Math.sin(a) * r);
            float t = Math.max(0.0f, Math.min(1.0f, (vy - topY) / totalH));
            buf.vertex(mat, vx, vy, 0.0f).color(lerpArgb(topColor, botColor, t));
        }
    }

    private static void emitRingCorner(
        BufferBuilder buf, Matrix4f mat, float cx, float cy, float ro, float ri, double a0, double a1, int color
    ) {
        for (int i = 0; i <= ARC_STEPS; i++) {
            double a = a0 + (a1 - a0) * (i / (double) ARC_STEPS);
            float c = (float) Math.cos(a);
            float s = (float) Math.sin(a);
            buf.vertex(mat, cx + c * ro, cy + s * ro, 0.0f).color(color);
            buf.vertex(mat, cx + c * ri, cy + s * ri, 0.0f).color(color);
        }
    }

    public static int lerpArgb(int c0, int c1, float t) {
        float cl = Math.max(0.0f, Math.min(1.0f, t));
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * cl);
        int r = Math.round(r0 + (r1 - r0) * cl);
        int g = Math.round(g0 + (g1 - g0) * cl);
        int b = Math.round(b0 + (b1 - b0) * cl);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int darken(int argb, float factor) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, Math.round(((argb >>> 16) & 0xFF) * factor));
        int g = Math.min(255, Math.round(((argb >>> 8) & 0xFF) * factor));
        int b = Math.min(255, Math.round((argb & 0xFF) * factor));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int brighten(int argb, float factor) {
        return darken(argb, factor);
    }

    public static String formatDuration(long ms) {
        long clamped = Math.max(0L, ms);
        long totalTenths = clamped / 100L;
        long tenths = totalTenths % 10L;
        long totalSec = totalTenths / 10L;
        long secs = totalSec % 60L;
        long mins = totalSec / 60L;
        return String.format(Locale.ROOT, "%d:%02d.%d", mins, secs, tenths);
    }

    /**
     * Concept C VU-meter style segmented tracking quality bar (teal healthy -> amber peak).
     */
    public static void drawSegmentedQualityBar(Batcher2D b, int x, int y, int w, int h, float quality01) {
        if (b == null || w < 24 || h < 4) {
            return;
        }
        float q = Math.max(0.0f, Math.min(1.0f, quality01));
        int gap = 2;
        int segW = 5;
        int count = Math.max(4, Math.min(28, (w + gap) / (segW + gap)));
        float actualSegW = (w - (count - 1) * gap) / (float) count;
        int litCount = Math.round(q * count);

        for (int i = 0; i < count; i++) {
            float sx = x + i * (actualSegW + gap);
            float frac = (i + 0.5f) / count;
            int color;
            if (i < litCount) {
                if (q < 0.35f) {
                    color = ACCENT_RED;
                } else if (frac <= 0.65f) {
                    color = ACCENT_TEAL;
                } else {
                    color = ACCENT_AMBER;
                }
            } else {
                color = 0xFF2E2A25;
            }
            drawRoundedBox(b, sx, y, actualSegW, h, 1.2f, color);
        }
    }

    /**
     * Concept C tactile rotary dial indicator for Kinect motor tilt (-27..+27 deg).
     */
    public static void drawTiltDial(Batcher2D b, float cx, float cy, float radius, float tiltDeg) {
        if (b == null || radius < 8.0f) {
            return;
        }
        drawCircle(b, cx, cy, radius, INPUT_BG);
        b.outlineCenter(cx, cy, radius, CARD_BORDER_LIGHT);

        // Radial tick marks spanning -27..+27 degrees mapped across -110..+110 deg visual arc
        for (int i = -4; i <= 4; i++) {
            double ang = Math.toRadians(-90.0 + i * 25.0);
            float c = (float) Math.cos(ang);
            float s = (float) Math.sin(ang);
            float r0 = radius - (i == 0 ? 5.0f : 3.5f);
            float r1 = radius - 1.2f;
            int tickCol = i == 0 ? ACCENT_TEAL : TEXT_MUTED;
            drawLine(b, cx + c * r0, cy + s * r0, cx + c * r1, cy + s * r1, i == 0 ? 1.5f : 1.0f, tickCol);
        }

        float clamped = Math.max(-27.0f, Math.min(27.0f, tiltDeg));
        double pointerAng = Math.toRadians(-90.0 + (clamped / 27.0f) * 100.0f);
        float px = cx + (float) Math.cos(pointerAng) * (radius - 3.5f);
        float py = cy + (float) Math.sin(pointerAng) * (radius - 3.5f);
        drawLine(b, cx, cy, px, py, 2.0f, ACCENT_AMBER);
        drawCircle(b, cx, cy, 2.4f, TEXT_PRIMARY);
    }

    /**
     * Draws a crisp anti-culled GPU line segment with configurable thickness.
     */
    public static void drawLine(
        Batcher2D b, float x0, float y0, float x1, float y1, float thickness, int color
    ) {
        if (b == null || b.getContext() == null) {
            return;
        }
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.hypot(dx, dy);
        if (len < 0.1f) {
            return;
        }
        float half = Math.max(0.5f, thickness * 0.5f);
        float nx = (-dy / len) * half;
        float ny = (dx / len) * half;

        b.flush();
        Matrix4f mat = b.getContext().getMatrices().peek().getPositionMatrix();
        RenderSystem.enableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        try {
            BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            buf.vertex(mat, x0 + nx, y0 + ny, 0.0f).color(color);
            buf.vertex(mat, x0 - nx, y0 - ny, 0.0f).color(color);
            buf.vertex(mat, x1 - nx, y1 - ny, 0.0f).color(color);
            buf.vertex(mat, x1 + nx, y1 + ny, 0.0f).color(color);
            BufferRenderer.drawWithGlobalProgram(buf.end());
        } finally {
            RenderSystem.enableCull();
        }
    }

    // -------------------------------------------------------------------------
    // Standalone Desktop DCC Controls (replace native Minecraft BBS skins)
    // -------------------------------------------------------------------------

    /** The test device and the video reader have no hardware name: theirs is translated. */
    public static boolean hasGenericName(MocapDevice device) {
        return device.getCategory() == MocapDevice.DeviceCategory.VIRTUAL
            || device.getCategory() == MocapDevice.DeviceCategory.VIDEO_FILE;
    }

    public static IKey deviceName(MocapDevice device) {
        if (!hasGenericName(device)) {
            return IKey.raw(device.getDeviceName());
        }
        return L10n.lang(
            device.getCategory() == MocapDevice.DeviceCategory.VIRTUAL ? "bbsmocap.config.virtual.header" : "bbsmocap.video.header"
        );
    }

    private static MocapDevice trackedDevice;
    private static long lastSeenMs;

    /** Nobody tracked for more than a second, so that a short loss does not make the text blink. */
    public static boolean isPersonMissing(MocapDevice device) {
        long now = System.currentTimeMillis();
        if (device != trackedDevice || !device.canTransmitMotion()
            || (device.getLastPose() != null && device.getTrackingQuality() > 0.0f)) {
            trackedDevice = device;
            lastSeenMs = now;
        }
        return now - lastSeenMs > 1000L;
    }

    public static DesktopButton button(IKey label, Consumer<UIButton> cb) {
        return new DesktopButton(label, cb);
    }

    public static DesktopButton primaryButton(IKey label, Consumer<UIButton> cb) {
        DesktopButton b = new DesktopButton(label, cb);
        b.primary();
        return b;
    }

    public static DesktopButton dangerButton(IKey label, Consumer<UIButton> cb) {
        DesktopButton b = new DesktopButton(label, cb);
        b.danger();
        return b;
    }

    /** Opens a list of choices: name on the left, current value and chevron on the right. */
    public static SelectButton select(IKey name, Consumer<UIButton> cb) {
        return new SelectButton(name, cb);
    }

    /** Single-line text, vertically centered, without shadow (same rendering as the controls). */
    public static StudioLabel label(IKey text, int color) {
        StudioLabel label = new StudioLabel(text);
        label.color(color);
        label.h(12);
        return label;
    }

    /** Single-line state message preceded by a colored dot. */
    public static StatusLabel status(IKey text, int color) {
        StatusLabel label = new StatusLabel(text);
        label.color(color);
        label.h(12);
        return label;
    }

    /** Wrapped explanation: grows as tall as needed instead of being cut. */
    public static UIText hint(IKey text) {
        return new UIText(text).color(TEXT_MUTED, false).lineHeight(11).updates();
    }

    /** Vertical list of cards that keeps the scrollbar clear of the cards. */
    public static CardColumn cardColumn() {
        return new CardColumn();
    }

    public static DesktopIconButton iconButton(Icon icon, Consumer<UIIcon> cb) {
        return new DesktopIconButton(icon, cb);
    }

    public static DesktopToggle toggle(IKey label, boolean initial, Consumer<UIToggle> cb) {
        return new DesktopToggle(label, initial, cb);
    }

    public static DesktopToggle toggle(IKey label, Consumer<UIToggle> cb) {
        return new DesktopToggle(label, false, cb);
    }

    public static DesktopTrackpad trackpad(Consumer<Double> cb) {
        return new DesktopTrackpad(cb);
    }

    public static DesktopTextbox textbox(Consumer<String> cb) {
        return new DesktopTextbox(cb);
    }

    public static <T> DesktopLabelList<T> labelList(Consumer<List<Label<T>>> cb) {
        return new DesktopLabelList<>(cb);
    }

    public static DesktopStringList stringList(Consumer<List<String>> cb) {
        return new DesktopStringList(cb);
    }

    public static UICard card(int accentColor, IKey title) {
        return new UICard(accentColor, title, true);
    }

    public static UICard cardPanel(int accentColor, IKey title) {
        return new UICard(accentColor, title, false);
    }

    /**
     * Rounded matte desktop panel container with subtle header strip and 1px outline.
     */
    public static class UICard extends UIElement {
        private int accentColor;
        private IKey title;

        public UICard(int accentColor, IKey title) {
            this(accentColor, title, true);
        }

        public UICard(int accentColor, IKey title, boolean autoColumn) {
            this.accentColor = accentColor;
            this.title = title;
            if (autoColumn) {
                this.column(6).vertical().stretch().padding(8);
                if (title != null) {
                    UILabel spacer = new UILabel(IKey.EMPTY);
                    spacer.h(14);
                    this.add(spacer);
                }
            }
        }

        public void setAccentColor(int accentColor) {
            this.accentColor = accentColor;
        }

        public void setTitle(IKey title) {
            this.title = title;
        }

        @Override
        public void render(UIContext context) {
            String titleStr = this.title != null ? this.title.get() : null;
            drawCard(context.batcher, this.area.x, this.area.y, this.area.w, this.area.h, this.accentColor, titleStr);
            super.render(context);
        }
    }

    /**
     * Desktop matte rounded push-button with subtle top specular rim and hover states.
     */
    public static class DesktopButton extends UIButton {

        public DesktopButton(IKey label, Consumer<UIButton> callback) {
            super(label, callback);
        }

        /** The one next step of the screen. */
        public void primary() {
            this.color(PRIMARY_FILL);
        }

        public void danger() {
            this.color(DANGER_FILL);
        }

        public void neutral() {
            this.custom = false;
        }

        public void setPrimary(boolean primary) {
            if (primary) {
                this.primary();
            } else {
                this.neutral();
            }
        }

        @Override
        protected void renderSkin(UIContext context) {
            Area a = this.area;
            Batcher2D b = context.batcher;
            if (a.w <= 2 || a.h <= 2) {
                return;
            }

            boolean enabled = this.isEnabled();
            int base = this.custom ? (0xFF000000 | this.customColor) : CTRL_BG;
            int topCol;
            int botCol;
            int border;

            if (!enabled) {
                topCol = 0xFF22201D;
                botCol = 0xFF1E1C19;
                border = CARD_BORDER;
            } else if (this.pressed) {
                topCol = darken(base, 0.85f);
                botCol = darken(base, 0.78f);
                border = this.custom ? brighten(base, 1.15f) : CARD_BORDER_LIGHT;
            } else if (this.hover) {
                topCol = this.custom ? brighten(base, 1.18f) : CTRL_HOVER;
                botCol = this.custom ? base : 0xFF312D28;
                border = this.custom ? brighten(base, 1.28f) : 0xFF5A5248;
            } else {
                topCol = this.custom ? brighten(base, 1.10f) : 0xFF322F2A;
                botCol = this.custom ? base : 0xFF282521;
                border = this.custom ? brighten(base, 1.20f) : BORDER_CONTROL;
            }

            drawRoundedGradientVBox(b, a.x, a.y, a.w, a.h, 4.0f, topCol, botCol);
            drawRoundedOutline(b, a.x, a.y, a.w, a.h, 4.0f, border);

            this.renderContent(b, a, enabled);
        }

        protected void renderContent(Batcher2D b, Area a, boolean enabled) {
            String str = this.label != null ? this.label.get() : "";
            FontRenderer font = b.getFont();
            String fitted = font.limitToWidth(str, Math.max(8, a.w - 6));
            int tw = font.getWidth(fitted);
            int tx = Math.round(a.x + (a.w - tw) * 0.5f);
            int ty = Math.round(a.y + (a.h - font.getHeight()) * 0.5f + 0.5f) + (this.pressed ? 1 : 0);
            int tCol = enabled ? (this.textColor != 0xFFFFFFFF ? this.textColor : TEXT_PRIMARY) : TEXT_DISABLED;
            b.text(fitted, tx, ty, tCol, false);
        }
    }

    /**
     * Rounded matte icon button for toolbars and secondary controls.
     */
    public static class DesktopIconButton extends UIIcon {

        public DesktopIconButton(Icon icon, Consumer<UIIcon> callback) {
            super(icon, callback);
        }

        @Override
        protected void renderSkin(UIContext context) {
            Area a = this.area;
            Batcher2D b = context.batcher;
            boolean enabled = this.isEnabled();
            boolean hovered = enabled && this.hover;
            int bg = !enabled ? 0xFF201E1B : (this.pressed ? CTRL_PRESSED : (hovered ? CTRL_HOVER : CTRL_BG));
            int border = !enabled ? CARD_BORDER : (this.isActive() ? ACCENT_AMBER : (hovered ? 0xFF5A5248 : BORDER_CONTROL));
            drawRoundedBox(b, a.x, a.y, a.w, a.h, 4.0f, bg);
            drawRoundedOutline(b, a.x, a.y, a.w, a.h, 4.0f, border);

            Icon ic = this.getIcon();
            if (ic != null) {
                int col = !enabled ? TEXT_DISABLED : (this.isActive() ? ACCENT_AMBER : (hovered ? TEXT_PRIMARY : TEXT_SECONDARY));
                b.icon(ic, col, a.mx(), a.my(), 0.5f, 0.5f);
            }
        }
    }

    /**
     * Modern animated desktop pill switch control (replaces square Minecraft checkbox).
     */
    public static class DesktopToggle extends UIToggle {
        private float knobAnim;

        public DesktopToggle(IKey label, boolean value, Consumer<UIToggle> callback) {
            super(label, value, callback);
            this.knobAnim = value ? 1.0f : 0.0f;
        }

        @Override
        protected void renderSkin(UIContext context) {
            Area a = this.area;
            Batcher2D b = context.batcher;
            boolean on = this.getValue();
            float target = on ? 1.0f : 0.0f;
            this.knobAnim += (target - this.knobAnim) * 0.25f;
            if (Math.abs(target - this.knobAnim) < 0.01f) {
                this.knobAnim = target;
            }

            boolean enabled = this.isEnabled();
            if (this.hover && enabled) {
                drawRoundedBox(b, a.x - 4, a.y, a.w + 8, a.h, 4.0f, 0x16FFFFFF);
            }

            int pillW = 26;
            int pillH = 13;
            int px = a.ex() - pillW;
            int py = Math.round(a.my() - pillH * 0.5f);

            int trackBg = enabled ? lerpArgb(0xFF38342F, PRIMARY_FILL, this.knobAnim) : 0xFF25221E;
            int trackBorder = enabled ? lerpArgb(0xFF6B6459, ACCENT_AMBER, this.knobAnim) : CARD_BORDER;
            drawRoundedBox(b, px, py, pillW, pillH, pillH * 0.5f, trackBg);
            drawRoundedOutline(b, px, py, pillW, pillH, pillH * 0.5f, trackBorder);

            float minCx = px + 6.5f;
            float maxCx = px + pillW - 6.5f;
            float knobCx = minCx + (maxCx - minCx) * this.knobAnim;
            drawCircle(b, knobCx, py + pillH * 0.5f, 4.5f, enabled ? TEXT_PRIMARY : TEXT_DISABLED);

            FontRenderer font = b.getFont();
            String raw = this.label != null ? this.label.get() : "";
            int maxTextW = Math.max(10, px - a.x - 4);
            String fitted = font.limitToWidth(raw, maxTextW);
            int ty = Math.round(a.my() - font.getHeight() * 0.5f + 0.5f);
            b.text(fitted, a.x, ty, enabled ? (on ? TEXT_PRIMARY : TEXT_SECONDARY) : TEXT_DISABLED, false);
        }
    }

    /**
     * Blender / Cinema 4D horizontal scrub bar with proportional fill indicator
     * and seamless native text editing on click.
     */
    public static class DesktopTrackpad extends UITrackpad {

        public DesktopTrackpad(Consumer<Double> callback) {
            super(callback);
            this.textbox.setBackground(false);
            this.textbox.setBorder(false);
            this.textbox.setColor(TEXT_PRIMARY);
        }

        @Override
        public void render(UIContext context) {
            this.textbox.setBackground(false);
            this.textbox.setBorder(false);
            super.render(context);

            Area a = this.area;
            Batcher2D b = context.batcher;
            if (a.w <= 6 || a.h <= 4) {
                return;
            }

            if (this.textbox.isFocused()) {
                // Re-frame cleanly around active text input
                drawRoundedBox(b, a.x, a.y, a.w, a.h, 4.0f, INPUT_BG);
                drawRoundedOutline(b, a.x, a.y, a.w, a.h, 4.0f, ACCENT_AMBER);
                this.textbox.render(context);
                return;
            }

            boolean hovering = a.isInside(context);
            boolean dragging = this.isDraggingTime();
            int bg = dragging ? 0xFF211E1A : (hovering ? 0xFF23201C : 0xFF181714);
            int border = dragging ? ACCENT_AMBER : (hovering ? 0xFF5A5248 : CARD_BORDER);

            drawRoundedBox(b, a.x, a.y, a.w, a.h, 4.0f, bg);

            double span = this.max - this.min;
            if (span > 1e-5 && Double.isFinite(span)) {
                float frac = (float) Math.max(0.0, Math.min(1.0, (this.getValue() - this.min) / span));
                float fillW = (a.w - 2) * frac;
                if (fillW >= 3.0f) {
                    // The level sits under the text, never across it
                    drawRoundedBox(b, a.x + 1, a.y + 1, fillW, a.h - 2, 3.0f, dragging ? 0x4DF59E0B : 0x2BF59E0B);
                    b.box(a.x + 3, a.ey() - 3, Math.max(a.x + 4, a.x + fillW - 1), a.ey() - 1, ACCENT_AMBER);
                }
            }

            drawRoundedOutline(b, a.x, a.y, a.w, a.h, 4.0f, border);

            FontRenderer font = b.getFont();
            String valStr = UITrackpad.format(this.getValue());
            int vw = font.getWidth(valStr);
            int ty = Math.round(a.my() - font.getHeight() * 0.5f + 0.5f);

            String lbl = this.forcedLabel != null ? this.forcedLabel.get().trim() : "";
            if (!lbl.isEmpty()) {
                String fittedLbl = font.limitToWidth(lbl, Math.max(8, a.w - vw - 16));
                b.text(fittedLbl, a.x + 6, ty, TEXT_SECONDARY, false);
                b.text(valStr, a.ex() - vw - 6, ty, TEXT_PRIMARY, false);
            } else {
                b.text(valStr, Math.round(a.mx() - vw * 0.5f), ty, TEXT_PRIMARY, false);
            }
        }
    }

    /**
     * Desktop rounded inset text field with amber focus ring.
     */
    public static class DesktopTextbox extends UITextbox {

        public DesktopTextbox(Consumer<String> callback) {
            super(callback);
            this.noBorder().background(false);
            this.textbox.setColor(TEXT_PRIMARY);
        }

        @Override
        public void render(UIContext context) {
            Area a = this.area;
            Batcher2D b = context.batcher;
            boolean focused = this.textbox.isFocused();
            boolean hover = a.isInside(context);
            drawRoundedBox(b, a.x, a.y, a.w, a.h, 4.0f, INPUT_BG);
            drawRoundedOutline(b, a.x, a.y, a.w, a.h, 4.0f, focused ? ACCENT_AMBER : (hover ? BORDER_CONTROL : CARD_BORDER));
            super.render(context);
        }
    }

    /**
     * Desktop Outliner-style label list with smooth rounded row highlights.
     */
    public static class DesktopLabelList<T> extends UILabelList<T> {

        public DesktopLabelList(Consumer<List<Label<T>>> callback) {
            super(callback);
        }

        @Override
        public void render(UIContext context) {
            drawRoundedBox(context.batcher, this.area.x, this.area.y, this.area.w, this.area.h, 4.0f, INPUT_BG);
            super.render(context);
            drawRoundedOutline(context.batcher, this.area.x, this.area.y, this.area.w, this.area.h, 4.0f, CARD_BORDER);
        }

        @Override
        public void renderListElement(
            UIContext context, Label<T> element, int i, int x, int y, boolean hover, boolean selected
        ) {
            int rowH = this.scroll.scrollItemSize;
            int w = this.area.w;
            if (selected) {
                drawRoundedBox(context.batcher, x + 3, y + 1, w - 6, rowH - 2, 3.0f, 0x3AF59E0B);
                drawRoundedBox(context.batcher, x + 3, y + 3, 2.5f, rowH - 6, 1.2f, ACCENT_AMBER);
            } else if (hover) {
                drawRoundedBox(context.batcher, x + 3, y + 1, w - 6, rowH - 2, 3.0f, 0x15FFFFFF);
            } else if ((i & 1) == 1) {
                context.batcher.box(x + 2, y, x + w - 2, y + rowH, 0x08FFFFFF);
            }
            this.renderElementPart(context, element, i, x, y, hover, selected);
        }

        @Override
        protected void renderElementPart(
            UIContext context, Label<T> element, int i, int x, int y, boolean hover, boolean selected
        ) {
            FontRenderer font = context.batcher.getFont();
            String text = font.limitToWidth(this.elementToString(context, i, element), Math.max(8, this.area.w - 20));
            int ty = y + (this.scroll.scrollItemSize - font.getHeight()) / 2;
            context.batcher.text(text, x + 10, ty, selected || hover ? TEXT_PRIMARY : TEXT_SECONDARY, false);
        }
    }

    /**
     * Desktop Outliner-style string list with smooth rounded row highlights.
     */
    public static class DesktopStringList extends UIStringList {

        public DesktopStringList(Consumer<List<String>> callback) {
            super(callback);
        }

        @Override
        public void render(UIContext context) {
            drawRoundedBox(context.batcher, this.area.x, this.area.y, this.area.w, this.area.h, 4.0f, INPUT_BG);
            super.render(context);
            drawRoundedOutline(context.batcher, this.area.x, this.area.y, this.area.w, this.area.h, 4.0f, CARD_BORDER);
        }

        @Override
        public void renderListElement(
            UIContext context, String element, int i, int x, int y, boolean hover, boolean selected
        ) {
            int rowH = this.scroll.scrollItemSize;
            int w = this.area.w;
            if (selected) {
                drawRoundedBox(context.batcher, x + 3, y + 1, w - 6, rowH - 2, 3.0f, 0x3AF59E0B);
                drawRoundedBox(context.batcher, x + 3, y + 3, 2.5f, rowH - 6, 1.2f, ACCENT_AMBER);
            } else if (hover) {
                drawRoundedBox(context.batcher, x + 3, y + 1, w - 6, rowH - 2, 3.0f, 0x15FFFFFF);
            } else if ((i & 1) == 1) {
                context.batcher.box(x + 2, y, x + w - 2, y + rowH, 0x08FFFFFF);
            }
            this.renderElementPart(context, element, i, x, y, hover, selected);
        }

        @Override
        protected void renderElementPart(
            UIContext context, String element, int i, int x, int y, boolean hover, boolean selected
        ) {
            FontRenderer font = context.batcher.getFont();
            String text = font.limitToWidth(this.elementToString(context, i, element), Math.max(8, this.area.w - 20));
            int ty = y + (this.scroll.scrollItemSize - font.getHeight()) / 2;
            context.batcher.text(text, x + 10, ty, selected || hover ? TEXT_PRIMARY : TEXT_SECONDARY, false);
        }
    }

    /**
     * Shadowless, vertically centered label. BBS's own color(int) turns the shadow back on.
     */
    public static class StudioLabel extends UILabel {

        public StudioLabel(IKey label) {
            super(label);
            this.textShadow = false;
            this.labelAnchor(0.0F, 0.5F);
        }

        @Override
        public UILabel color(int color) {
            return this.color(color, false);
        }
    }

    /**
     * State message with a colored dot; an optional progress bar runs under the text.
     */
    public static class StatusLabel extends StudioLabel {
        private float progress = -1.0f;

        public StatusLabel(IKey label) {
            super(label);
        }

        public void set(IKey text, int color) {
            this.label = text;
            this.color(color);
        }

        public void setProgress(float progress) {
            this.progress = progress;
        }

        @Override
        public void render(UIContext context) {
            Batcher2D b = context.batcher;
            FontRenderer font = b.getFont();
            Area a = this.area;
            boolean bar = this.progress >= 0.0f;
            float cy = bar ? a.y + font.getHeight() * 0.5f : a.y + a.h * 0.5f;
            String text = font.limitToWidth(this.label.get(), Math.max(8, a.w - 9));
            drawCircle(b, a.x + 2.5f, cy, 2.5f, this.color);
            b.text(text, a.x + 9, Math.round(cy - font.getHeight() * 0.5f), this.color, false);
            if (bar) {
                drawProgressBar(b, a.x, a.ey() - 4, a.w, 4, this.progress, this.color);
            }
        }
    }

    /**
     * Button that opens a choice list, showing the current value.
     */
    public static class SelectButton extends DesktopButton {
        private IKey value = IKey.EMPTY;
        private int dotColor;

        public SelectButton(IKey name, Consumer<UIButton> callback) {
            super(name, callback);
        }

        public void setValue(IKey value) {
            this.value = value;
        }

        /** 0 hides the dot. */
        public void setDot(int color) {
            this.dotColor = color;
        }

        @Override
        protected void renderContent(Batcher2D b, Area a, boolean enabled) {
            FontRenderer font = b.getFont();
            int ty = Math.round(a.my() - font.getHeight() * 0.5f + 0.5f);
            int left = a.x + 7;
            int right = a.ex() - 17;
            if (this.dotColor != 0) {
                drawCircle(b, left + 2.0f, a.my(), 2.5f, this.dotColor);
                left += 9;
            }

            String name = this.label != null ? this.label.get() : "";
            String val = this.value != null ? this.value.get() : "";
            int main = enabled ? TEXT_PRIMARY : TEXT_DISABLED;
            if (val.isEmpty()) {
                b.text(font.limitToWidth(name, Math.max(8, right - left)), left, ty, main, false);
            } else {
                String fittedName = font.limitToWidth(name, Math.max(8, (right - left) / 2));
                int nameW = font.getWidth(fittedName) + 8;
                String fittedVal = font.limitToWidth(val, Math.max(8, right - left - nameW));
                b.text(fittedName, left, ty, enabled ? TEXT_SECONDARY : TEXT_DISABLED, false);
                b.text(fittedVal, right - font.getWidth(fittedVal), ty, main, false);
            }

            float cx = a.ex() - 9.0f;
            float cy = a.my();
            drawLine(b, cx - 3.0f, cy - 1.5f, cx, cy + 1.5f, 1.2f, enabled ? TEXT_SECONDARY : TEXT_DISABLED);
            drawLine(b, cx, cy + 1.5f, cx + 3.0f, cy - 1.5f, 1.2f, enabled ? TEXT_SECONDARY : TEXT_DISABLED);
        }
    }

    /**
     * Scrolling column of cards with a gutter reserved for the scrollbar.
     */
    public static class CardColumn extends UIScrollView {
        private static final int GUTTER = 8;

        public CardColumn() {
            this.column(8).vertical().stretch().scroll();
        }

        @Override
        protected void afterResizeApplied() {
            super.afterResizeApplied();
            this.area.w = Math.max(1, this.area.w - GUTTER);
        }

        @Override
        public void resize() {
            super.resize();
            this.area.w += GUTTER;
        }
    }
}
