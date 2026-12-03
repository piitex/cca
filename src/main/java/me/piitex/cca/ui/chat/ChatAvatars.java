package me.piitex.cca.ui.chat;

import me.piitex.cca.background.Backgrounds;
import me.piitex.cca.background.ImageBackground;
import me.piitex.cca.config.ImageOptions;
import me.piitex.cca.crypto.ProtectedImages;
import me.piitex.cca.theme.Palette;
import me.piitex.cca.ui.Components;
import me.piitex.engine.ui.CursorMode;
import me.piitex.engine.ui.Element;
import me.piitex.engine.ui.containers.Container;
import me.piitex.engine.ui.color.Color;
import me.piitex.engine.ui.color.LinearGradient;
import me.piitex.engine.ui.icons.Feather;
import me.piitex.engine.ui.layout.Layout;
import me.piitex.engine.ui.layout.StackLayout;
import me.piitex.engine.ui.overlays.IconOverlay;
import me.piitex.engine.ui.overlays.TextOverlay;

import org.jetbrains.skia.Image;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

// The pictures next to messages. Shared by every style so a character looks the same everywhere, including the hub.
final class ChatAvatars {

    private static final int MAX_PICTURES = 8;
    private static final Map<Path, ImageBackground> PICTURES = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, ImageBackground> eldest) {
            return size() > MAX_PICTURES;
        }
    };

    private ChatAvatars() {
    }

    // The character's icon laid out by the fit settings, or their initial on their hub color. onClick may be null.
    static Element character(Speaker character, double width, double height, AvatarLook look, Runnable onClick) {
        AvatarFrame frame = new AvatarFrame(width, height, look, borderColor(character, look));
        frame.addInside(content(character, frame.innerWidth(), frame.innerHeight(), look.image()));
        if (onClick != null) frame.addInside(clickTarget(frame.innerWidth(), frame.innerHeight(), "Edit " + character.name(), onClick));
        return frame;
    }

    private static Element content(Speaker speaker, double width, double height, ImageOptions options) {
        ImageBackground picture = picture(Path.of(speaker.iconPath()), options);
        if (picture == null) return initialBadge(speaker, width, height);
        Container icon = Components.transparent(width, height);
        icon.setBackground(picture);
        return icon;
    }

    private static Color borderColor(Speaker speaker, AvatarLook look) {
        return switch (look.borderColorMode()) {
            case CUSTOM -> look.customBorderColor();
            case SPEAKER -> speaker == null ? Palette.accentColor() : Components.accentColorFor(speaker.id());
            case ACCENT -> Palette.accentColor();
        };
    }

    // Sits over the avatar and lightens it on hover. It's cut to the avatar's shape with everything else in the frame.
    private static Element clickTarget(double width, double height, String tooltip, Runnable onClick) {
        Container target = Components.transparent(width, height);
        target.getStyling().setHoverColor(new Color(1f, 1f, 1f, 0.15f));
        target.setTooltip(tooltip);
        target.setCursorMode(CursorMode.POINTER);
        target.onMouseClick(event -> onClick.run());
        return target;
    }

    // One layout per icon file, since a chat builds an avatar for every message. The picture itself is the one the hubs
    // use, so it's only read and decrypted once.
    private static ImageBackground picture(Path file, ImageOptions options) {
        Image image = ProtectedImages.load(file);
        if (image == null) return null;
        ImageBackground picture = PICTURES.computeIfAbsent(file, key -> new ImageBackground());
        Backgrounds.configure(picture, options, image);
        return picture;
    }

    private static Element initialBadge(Speaker speaker, double width, double height) {
        StackLayout badge = new StackLayout(width, height);
        badge.setAlignment(Layout.Alignment.CENTER);
        Components.fill(badge, Components.accentColorFor(speaker.id()));
        String name = speaker.name();
        String initial = name.isBlank() ? "?" : name.substring(0, 1).toUpperCase();
        badge.addElement(new TextOverlay(initial, (float) (Math.min(width, height) * 0.44), Color.WHITE));
        return badge;
    }

    // What the user's messages are signed with.
    static String userName(Speaker user) {
        return user == null || user.name().isBlank() ? "You" : user.name();
    }

    // The user template's icon or initial. Without a template the user gets the app's gradient badge.
    static Element user(Speaker user, double width, double height, AvatarLook look) {
        AvatarFrame frame = new AvatarFrame(width, height, look, borderColor(user, look));
        frame.addInside(user != null ? content(user, frame.innerWidth(), frame.innerHeight(), look.image())
                : appBadge(frame.innerWidth(), frame.innerHeight()));
        return frame;
    }

    private static Element appBadge(double width, double height) {
        double iconSize = Math.round(Math.min(width, height) * 0.47);
        StackLayout badge = new StackLayout(width, height);
        badge.setAlignment(Layout.Alignment.CENTER);
        badge.getStyling().setBackgroundColor(new LinearGradient(Palette.accentStart(), Palette.accentEnd()));
        IconOverlay icon = new IconOverlay(Feather.USER, iconSize, iconSize);
        icon.setTint(Color.WHITE);
        badge.addElement(icon);
        return badge;
    }
}
