package me.piitex.cca.ui.chat;

import me.piitex.cca.config.AppearanceSettings;
import me.piitex.cca.config.ImageOptions;
import me.piitex.cca.theme.AppTheme;
import me.piitex.engine.ui.color.Color;

// The avatar settings, read once when a style is made. userSize is the user's badge in the roleplay style.
record AvatarLook(boolean show, boolean showUser, AvatarShape shape, int roundness, double width, double height,
                  double portraitWidth, double portraitHeight, double userSize, int borderWidth, int borderGap,
                  AvatarBorderColor borderColorMode, Color customBorderColor, ImageOptions image) {

    static AvatarLook of(AppearanceSettings s) {
        Color custom = AppTheme.parseHex(s.avatarBorderColor.get());
        return new AvatarLook(s.avatarShow.get(), s.avatarShowUser.get(), AvatarShape.fromId(s.avatarShape.get()),
                s.avatarRoundness.get(), s.avatarWidth.get(), s.avatarHeight.get(), s.portraitWidth.get(),
                s.portraitHeight.get(), s.avatarUserSize.get(), s.avatarBorderWidth.get(), s.avatarBorderGap.get(),
                AvatarBorderColor.fromId(s.avatarBorderColorMode.get()), custom == null ? Color.WHITE : custom, s.avatarImage);
    }

    boolean shownFor(boolean fromUser) {
        return show && (!fromUser || showUser);
    }
}
