package com.bbsmocap.common;

import mchorse.bbs_mod.resources.Link;
import mchorse.bbs_mod.ui.utils.icons.Icon;

/**
 * Custom BBS Mocap icons backed by internal resources:
 * - icon_nobg.png: original transparent mocap runner with metallic tracking discs (for light badges)
 * - icon_light.png: bright monochrome-compatible variant (for dark UI toolbars, menus, watermarks)
 */
public final class MocapIcons {

    public static final Link MOCAP_NOBG_LINK = new Link(BBSMocapAddon.MOD_ID, "textures/icon_nobg.png");
    public static final Link MOCAP_LIGHT_LINK = new Link(BBSMocapAddon.MOD_ID, "textures/icon_light.png");
    public static final Link MOCAP_FULL_LINK = new Link(BBSMocapAddon.MOD_ID, "icon.png");

    public static final Icon MOCAP = new Icon(MOCAP_LIGHT_LINK, "bbsmocap:mocap", 0, 0, 16, 16, 16, 16);

    private MocapIcons() {}
}
