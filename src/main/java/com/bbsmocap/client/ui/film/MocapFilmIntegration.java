package com.bbsmocap.client.ui.film;

import com.bbsmocap.common.MocapIcons;
import mchorse.bbs_mod.api.client.editor.FilmInterface;
import mchorse.bbs_mod.api.client.events.RegisterFilmInterfaceEvent;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.ui.framework.elements.buttons.UIIcon;
import mchorse.bbs_mod.ui.framework.elements.overlay.UIOverlay;
import mchorse.bbs_mod.ui.utils.icons.Icons;

import java.util.List;

/**
 * Pure BBS CML 3.0 API v2 integration into the Movie Editor (zero Mixins).
 *
 * Registers "Mocap Record" & "Mocap Editor" icon buttons in the film preview toolbar.
 */
public final class MocapFilmIntegration {

    private MocapFilmIntegration() {}

    public static void onRegisterFilmInterface(RegisterFilmInterfaceEvent event) {
        event.register(() -> FilmInterface.DEFAULT.withPreviewIcons((filmPanel) -> {
            UIIcon recordIcon = new UIIcon(MocapIcons.MOCAP, (icon) ->
                UIOverlay.addOverlay(filmPanel.getContext(), new UIMocapRecordOverlayPanel(), 0.80F, 0.80F)
            );
            recordIcon.tooltip(L10n.lang("bbsmocap.record.title"));

            UIIcon editorIcon = new UIIcon(Icons.CUT, (icon) ->
                UIOverlay.addOverlay(filmPanel.getContext(), new UIMocapEditorOverlayPanel(), 0.85F, 0.85F)
            );
            editorIcon.tooltip(L10n.lang("bbsmocap.editor.title"));

            return List.of(recordIcon, editorIcon);
        }));
    }
}
