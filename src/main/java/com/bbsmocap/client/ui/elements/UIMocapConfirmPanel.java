package com.bbsmocap.client.ui.elements;

import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIConfirmOverlayPanel;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlay;

/** Asks before a file is lost: a Cancel button, and an action button that says what it does. */
public class UIMocapConfirmPanel extends UIConfirmOverlayPanel {

    public static void open(UIContext context, IKey title, IKey message, IKey action, Runnable onConfirm) {
        UIOverlay.addOverlay(context, new UIMocapConfirmPanel(title, message, action, onConfirm), 300, 130);
    }

    private UIMocapConfirmPanel(IKey title, IKey message, IKey action, Runnable onConfirm) {
        super(title, message, (confirmed) -> {
            if (confirmed) {
                onConfirm.run();
            }
        });
        this.message.w(1.0F, -24);
        this.confirm.removeFromParent();

        MocapUiTheme.DesktopButton cancel = MocapUiTheme.button(L10n.lang("bbsmocap.record.cancel"), (b) -> this.close());
        cancel.relative(this.content).x(12).y(1.0F, -32).w(0.5F, -16).h(20);
        MocapUiTheme.DesktopButton accept = MocapUiTheme.dangerButton(action, (b) -> this.confirm());
        accept.relative(this.content).x(0.5F, 4).y(1.0F, -32).w(0.5F, -16).h(20);
        this.content.add(cancel, accept);
    }

    @Override
    protected void renderBackground(UIContext context) {
        super.renderBackground(context);
        MocapUiTheme.drawPanelBackdrop(context.batcher, this.content.area);
    }
}
