package me.piitex.cca.ui;

import me.piitex.cca.config.AppearanceSettings;
import me.piitex.cca.crypto.ProtectedImages;
import me.piitex.cca.model.HubItem;
import me.piitex.cca.theme.Palette;
import me.piitex.engine.gl.renderer.Renderer;
import me.piitex.engine.ui.CursorMode;
import me.piitex.engine.ui.color.Color;
import me.piitex.engine.ui.color.LinearGradient;
import me.piitex.engine.ui.color.Paint;
import me.piitex.engine.ui.containers.Container;
import me.piitex.engine.ui.containers.ReorderableGrid;
import me.piitex.engine.ui.icons.Feather;
import me.piitex.engine.ui.image.IconAsset;
import me.piitex.engine.ui.menu.PopupMenu;
import me.piitex.engine.ui.overlays.IconOverlay;
import me.piitex.engine.ui.overlays.TextOverlay;
import org.jetbrains.skia.Image;

import java.nio.file.Path;
import java.util.List;

// The character, user and folder cards on the hubs. Settings > Characters draws its preview with these too.
// The picture covers the whole card with the name along the bottom, the buttons show up under the pointer.
public final class CharacterCards {
    public static final Color BORDER = new Color(1f, 1f, 1f, 0.10f);

    // How tall a card is for its width.
    private static final double SHAPE = 1.35;
    private static final double NAME_HEIGHT = 40;
    private static final double INSET = 8;
    private static final double NAME_PADDING = 12;
    private static final double CORNER_SIZE = 30;
    private static final double CORNER_GAP = 6;
    private static final double MAIN_HEIGHT = 32;
    private static final float BUTTON_RADIUS = 8f;
    private static final float HOVER_BORDER = 2f;

    // What's drawn straight on a picture has its own colors, the theme's wouldn't read on every picture.
    // The main button is solid so it takes the theme's accent.
    private static final Color SCRIM = new Color(0f, 0f, 0f, 0.50f);
    private static final Color SCRIM_HOVER = new Color(0f, 0f, 0f, 0.75f);
    private static final Color COUNT_TEXT = new Color(1f, 1f, 1f, 0.75f);

    // The size and shape of a card, read from the appearance settings.
    public record Look(double width, double gap, float radius, boolean buttons, boolean folderPortraits) {

        public static Look of(AppearanceSettings settings) {
            return new Look(settings.cardWidth.get(), settings.cardGap.get(), settings.cardRadius.get(),
                    settings.cardButtons.get(), settings.folderPortraits.get());
        }

        public double height() {
            return Math.round(width * SHAPE);
        }
    }

    // What a card shows of a character or user, so Settings can draw made up ones.
    public record Face(String id, String displayName, String iconPath) {

        public static Face of(HubItem item) {
            return new Face(item.getId(), item.getDisplayName(), item.getIconPath());
        }

        String name() {
            return id.isBlank() ? "Unnamed" : id;
        }
    }

    // One of the buttons that show on a hovered card. The label is the text of the main one and the tooltip of the others.
    public record Button(IconAsset icon, String label, Runnable action) {
    }

    private CharacterCards() {
    }

    // main is the wide button above the name and corner the small ones down the right side. Under those there's always
    // a "more" button which opens the card's right click menu.
    public static Container character(Look look, Face character, Button main, List<Button> corner) {
        // No click handlers on the card itself. The grid reports clicks on release since a press could turn into a drag.
        Card card = new Card(look);
        card.setAccessibleName(character.name());
        card.addElement(portrait(character, look.width(), look.height(), look.radius(), 48f));
        card.addElement(nameStrip(look, character.name(), null));
        card.addActions(look, main, corner);
        return card;
    }

    public static Container folder(Look look, String folderName, List<Face> members, Button main, List<Button> corner) {
        Card card = new Card(look);
        card.setAccessibleName(folderName);

        Container preview = new Container(look.width(), look.height());
        preview.getStyling().setCornerRadius(look.radius());
        preview.getStyling().setBorderThickness(0f);
        Components.fill(preview, Palette.tintStrong());
        preview.setCursorMode(CursorMode.POINTER);

        double space = look.height() - NAME_HEIGHT;
        if (members.isEmpty() || !look.folderPortraits()) {
            IconOverlay icon = new IconOverlay(Feather.FOLDER, 48, 48);
            icon.setTint(Palette.accentColor());
            icon.setPosition((look.width() - 48) / 2.0, (space - 48) / 2.0);
            preview.addElement(icon);
        } else {
            // Up to four small portraits in a 2x2, the last one turns into "+N" when there are more.
            double inset = 14, tileGap = 8;
            double tileWidth = (look.width() - 2 * inset - tileGap) / 2.0;
            double tileHeight = (space - 2 * inset - tileGap) / 2.0;
            float tileRadius = Math.max(0f, look.radius() - 6f);
            for (int i = 0; i < Math.min(4, members.size()); i++) {
                Container mini;
                if (i == 3 && members.size() > 4) {
                    mini = new Container(tileWidth, tileHeight);
                    mini.getStyling().setCornerRadius(tileRadius);
                    mini.getStyling().setBorderThickness(0f);
                    Components.fill(mini, Palette.tintStrong());
                    TextOverlay more = new TextOverlay("+" + (members.size() - 3), 18f, Palette.text());
                    more.setPosition((tileWidth - more.getWidth()) / 2.0, (tileHeight - more.getHeight()) / 2.0);
                    mini.addElement(more);
                } else {
                    mini = portrait(members.get(i), tileWidth, tileHeight, tileRadius, 22f);
                }
                mini.setPosition(inset + (i % 2) * (tileWidth + tileGap), inset + (i / 2) * (tileHeight + tileGap));
                preview.addElement(mini);
            }
        }
        card.addElement(preview);
        card.addElement(nameStrip(look, folderName, String.valueOf(members.size())));
        card.addActions(look, main, corner);
        return card;
    }

    // The name along the bottom of a card, with a folder's count at the other end. The card's corners clip it.
    private static Container nameStrip(Look look, String name, String count) {
        Container strip = new Container(look.width(), NAME_HEIGHT);
        Components.fill(strip, SCRIM);
        strip.getStyling().setBorderThickness(0f);
        strip.getStyling().setCornerRadius(0f);
        strip.setCursorMode(CursorMode.POINTER);
        strip.setPosition(0, look.height() - NAME_HEIGHT);

        double countSpace = 0;
        if (count != null) {
            TextOverlay number = pinnedText(count, 13f, COUNT_TEXT);
            number.setPosition(look.width() - NAME_PADDING - number.getWidth(), (NAME_HEIGHT - number.getHeight()) / 2.0);
            strip.addElement(number);
            countSpace = number.getWidth() + 8;
        }

        TextOverlay text = Components.fitText(name, 14f, Color.WHITE, look.width() - 2 * NAME_PADDING - countSpace);
        text.setTextColor(Color.WHITE);
        text.setCursorMode(CursorMode.POINTER);
        text.setPosition(NAME_PADDING, (NAME_HEIGHT - text.getHeight()) / 2.0);
        strip.addElement(text);
        return strip;
    }

    private static Container cornerButton(IconAsset icon, String tooltip, Runnable action) {
        Container button = Components.iconButton(icon, tooltip, CORNER_SIZE, 15, BUTTON_RADIUS, Color.WHITE, SCRIM_HOVER, action);
        button.getStyling().setBackgroundColor(SCRIM);
        return button;
    }

    // A container and not a ButtonOverlay so the grid sees it takes clicks and doesn't start a drag on it.
    private static Container mainButton(Button main, double width) {
        Container button = new Container(width, MAIN_HEIGHT);
        button.getStyling().setBackgroundColor(Palette.accent());
        button.getStyling().setHoverColor(Palette.accentHover());
        button.getStyling().setBorderThickness(0f);
        button.getStyling().setCornerRadius(BUTTON_RADIUS);
        button.setCursorMode(CursorMode.POINTER);
        button.onMouseClick(event -> main.action().run());

        double iconSize = 14, gap = 7;
        TextOverlay text = pinnedText(main.label(), 13f, Color.WHITE);
        text.onMouseClick(event -> main.action().run());
        double x = (width - iconSize - gap - text.getWidth()) / 2.0;

        IconOverlay icon = new IconOverlay(main.icon(), iconSize, iconSize);
        icon.setTint(Color.WHITE);
        icon.setCursorMode(CursorMode.POINTER);
        icon.onMouseClick(event -> main.action().run());
        icon.setPosition(x, (MAIN_HEIGHT - iconSize) / 2.0);
        button.addElement(icon);

        text.setPosition(x + iconSize + gap, (MAIN_HEIGHT - text.getHeight()) / 2.0);
        button.addElement(text);
        return button;
    }

    // The character's icon, or their initial on their own color if they don't have one.
    private static Container portrait(Face character, double width, double height, float radius, float initialSize) {
        Container portrait = new Container(width, height);
        portrait.getStyling().setCornerRadius(radius);
        portrait.getStyling().setBorderThickness(0f);
        portrait.setCursorMode(CursorMode.POINTER);

        Image image = ProtectedImages.load(Path.of(character.iconPath()));
        if (image != null) {
            Components.fill(portrait, Color.TRANSPARENT);
            CoverImage icon = new CoverImage(image, width, height, radius);
            icon.setCursorMode(CursorMode.POINTER);
            portrait.addElement(icon);
        } else {
            styledFace(portrait, character, width, height, radius, initialSize);
        }
        return portrait;
    }

    // No icon: a diagonal gradient from the character's color, soft circles, a gloss on the top and the initial with a shadow.
    private static void styledFace(Container portrait, Face character, double width, double height, float radius, float initialSize) {
        Color[] colors = Components.accentPairFor(character.id());
        LinearGradient gradient = new LinearGradient(colors[0], colors[1]);
        portrait.getStyling().setBackgroundColor(gradient);
        portrait.getStyling().setHoverColor(gradient);

        // The circles stay inside the portrait so the rounded corners never have anything sticking out of them.
        double big = width * 0.38, small = width * 0.24;
        portrait.addElement(decoration(big, big, width * 0.6, height - width * 0.4, (float) (big / 2), new Color(1f, 1f, 1f, 0.12f)));
        portrait.addElement(decoration(small, small, width * 0.1, width * 0.1, (float) (small / 2), new Color(1f, 1f, 1f, 0.09f)));

        // Fades out before the bottom, so the rounded bottom corners of this piece are never seen.
        portrait.addElement(decoration(width, height * 0.5, 0, 0, radius, new LinearGradient(new Color(1f, 1f, 1f, 0.24f), new Color(1f, 1f, 1f, 0f), 90f)));

        String displayName = character.displayName();
        String initial = displayName.isBlank() ? "?" : displayName.substring(0, 1).toUpperCase();
        double shadow = Math.max(1.5, width * 0.012);

        TextOverlay initialShadow = pinnedText(initial, initialSize, new Color(0f, 0f, 0f, 0.28f));
        initialShadow.setPosition((width - initialShadow.getWidth()) / 2.0 + shadow, (height - initialShadow.getHeight()) / 2.0 + shadow);
        portrait.addElement(initialShadow);

        TextOverlay initialFace = pinnedText(initial, initialSize, Color.WHITE);
        initialFace.setPosition((width - initialFace.getWidth()) / 2.0, (height - initialFace.getHeight()) / 2.0);
        portrait.addElement(initialFace);
    }

    // A shape behind the initial. It stays the same color on hover and lets the card have the click.
    private static Container decoration(double width, double height, double x, double y, float radius, Paint paint) {
        Container shape = new Container(width, height);
        shape.getStyling().setBackgroundColor(paint);
        shape.getStyling().setHoverColor(paint);
        shape.getStyling().setCornerRadius(radius);
        shape.getStyling().setBorderThickness(0f);
        shape.setCursorMode(CursorMode.POINTER);
        shape.setPosition(x, y);
        return shape;
    }

    // Pinned, or the theme's text color replaces it and a light theme puts dark text on a picture.
    private static TextOverlay pinnedText(String value, float size, Color color) {
        TextOverlay text = new TextOverlay(value, size, color);
        text.setTextColor(color);
        text.setCursorMode(CursorMode.POINTER);
        return text;
    }

    // The picture covers the card, so the outline has to be drawn over the top of it, and the buttons are only
    // there while the pointer is on the card.
    private static final class Card extends Container {
        private final Paint hoverOutline = Palette.accent();
        private Container actions;

        Card(Look look) {
            super(look.width(), look.height());
            useTheme();
            getStyling().setCornerRadius(look.radius());
            getStyling().setBorderColor(BORDER);
            getStyling().setHoverColor(Palette.rowHover());
            setCursorMode(CursorMode.POINTER);
        }

        void addActions(Look look, Button main, List<Button> corner) {
            if (!look.buttons()) return;
            actions = Components.transparent(look.width(), look.height());
            actions.setEnabled(false);

            double x = look.width() - INSET - CORNER_SIZE, y = INSET;
            for (Button button : corner) {
                Container small = cornerButton(button.icon(), button.label(), button.action());
                small.setPosition(x, y);
                actions.addElement(small);
                y += CORNER_SIZE + CORNER_GAP;
            }

            // Anchored to the card, the button itself is gone once the pointer moves onto the menu.
            double moreY = y;
            Container more = cornerButton(Feather.MORE_HORIZONTAL, "More", () -> {
                PopupMenu menu = getContextMenu();
                if (menu != null) menu.show(this, getAbsoluteX() + x, getAbsoluteY() + moreY + CORNER_SIZE + 4);
            });
            more.setPosition(x, moreY);
            actions.addElement(more);

            Container wide = mainButton(main, look.width() - 2 * INSET);
            wide.setPosition(INSET, look.height() - NAME_HEIGHT - INSET - MAIN_HEIGHT);
            actions.addElement(wide);
            addElement(actions);
        }

        @Override
        public void update(float delta) {
            // Not while cards are being dragged around, the buttons would flash on every card passed over.
            boolean dragging = getParent() instanceof ReorderableGrid grid && grid.isReordering();
            if (actions != null) actions.setEnabled(isHovered() && !dragging);
            super.update(delta);
        }

        @Override
        public void render(Renderer renderer) {
            super.render(renderer);
            if (!isEnabled()) return;
            // A border color other than the usual one is the hub showing a lifted card or a drop target.
            boolean hovering = isHovered() && BORDER.equals(getStyling().getBorderColor());
            Paint outline = hovering ? hoverOutline : getStyling().getBorderColor();
            float thickness = hovering ? HOVER_BORDER : getStyling().getBorderThickness();
            if (thickness > 0f) {
                renderer.drawBorder((float) getX(), (float) getY(), (float) getWidth(), (float) getHeight(),
                        outline, thickness, getStyling().getCornerRadius());
            }
        }
    }
}
