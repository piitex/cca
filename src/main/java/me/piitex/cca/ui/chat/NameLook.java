package me.piitex.cca.ui.chat;

import me.piitex.cca.config.AppearanceSettings;
import me.piitex.cca.theme.AppTheme;
import me.piitex.cca.theme.Palette;
import me.piitex.cca.ui.Components;
import me.piitex.engine.ui.color.Color;
import me.piitex.engine.ui.color.Paint;
import me.piitex.engine.ui.overlays.TextOverlay;

// The name settings, read once when a style is made.
record NameLook(boolean show, boolean showUser, NamePosition position, NameAlign align, int gap, int size,
                boolean bold, boolean italic, NameColor colorMode, Color customColor) {

    static NameLook of(AppearanceSettings s) {
        Color custom = AppTheme.parseHex(s.nameColor.get());
        return new NameLook(s.nameShow.get(), s.nameShowUser.get(), NamePosition.fromId(s.namePosition.get()),
                NameAlign.fromId(s.nameAlign.get()), s.nameGap.get(), s.nameSize.get(), s.nameBold.get(),
                s.nameItalic.get(), NameColor.fromId(s.nameColorMode.get()), custom == null ? Color.WHITE : custom);
    }

    boolean shownFor(boolean fromUser) {
        return show && (!fromUser || showUser);
    }

    // The name as drawn, cut off with an ellipsis past maxWidth. speaker may be null.
    TextOverlay text(String name, Speaker speaker, double maxWidth) {
        TextOverlay text = new TextOverlay(name.isBlank() ? "Unnamed" : name, size, Palette.text());
        // A color given to the constructor gives way to the theme's, so any other one has to be set.
        if (colorMode != NameColor.TEXT) text.setTextColor(color(speaker));
        text.setBold(bold);
        text.setItalic(italic);
        text.setMaxWidth(Math.max(1, maxWidth));
        return text;
    }

    private Paint color(Speaker speaker) {
        return switch (colorMode) {
            case TEXT -> Palette.text();
            case ACCENT -> Palette.accent();
            case SPEAKER -> speaker == null ? Palette.accent() : Components.accentColorFor(speaker.id());
            case CUSTOM -> customColor;
        };
    }
}
