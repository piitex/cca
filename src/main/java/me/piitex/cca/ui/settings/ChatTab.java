package me.piitex.cca.ui.settings;

import me.piitex.cca.config.AppearanceSettings;
import me.piitex.cca.ui.Components;
import me.piitex.cca.ui.chat.AvatarBorderColor;
import me.piitex.cca.ui.chat.AvatarShape;
import me.piitex.cca.ui.chat.ChatPreview;
import me.piitex.cca.ui.chat.ChatStyleType;
import me.piitex.cca.ui.chat.NameAlign;
import me.piitex.cca.ui.chat.NameColor;
import me.piitex.cca.ui.chat.NamePosition;
import me.piitex.engine.ui.Element;
import me.piitex.engine.ui.containers.Container;

import java.util.Arrays;

// The Chat tab. A live preview in a column on the left and the options beside it. Numbers, colors and pictures only
// restyle the preview, toggles and dropdowns that change which rows exist redraw the screen.
final class ChatTab {
    private static final double GAP = 16;

    private final AppearanceSettings draft;
    private final ScrollMemory scroll;
    private final Runnable changed;
    private final Runnable redraw;

    private ChatPreview preview;

    ChatTab(AppearanceSettings draft, ScrollMemory scroll, Runnable changed, Runnable redraw) {
        this.draft = draft;
        this.scroll = scroll;
        this.changed = changed;
        this.redraw = redraw;
    }

    // panelWidth and panelHeight are the size the chat window will have.
    Element build(double width, double height, double panelWidth, double panelHeight) {
        Container holder = Components.transparent(width, height);
        preview = new ChatPreview(height, panelWidth, panelHeight);
        preview.show(draft);
        preview.element().setPosition(0, 0);
        holder.addElement(preview.element());

        double formX = ChatPreview.WIDTH + GAP;
        SettingsForm f = new SettingsForm(Math.max(0, width - formX), height, scroll);
        f.note("The preview scrolls. Once you pick a picture, the small box on top shows the whole window. Changes apply when you save.");
        style(f);
        window(f);
        boolean roleplay = ChatStyleType.fromId(draft.chatStyle.get()) == ChatStyleType.ROLEPLAY;
        if (roleplay) roleplayText(f);
        avatars(f, roleplay);
        if (roleplay) names(f); // The text style's bubbles have no names.
        Element form = f.finish();
        form.setPosition(formX, 0);
        holder.addElement(form);
        return holder;
    }

    private void style(SettingsForm f) {
        f.section("Chat style");
        f.row("Style", ChatStyleType.fromId(draft.chatStyle.get()).getBlurb(), SettingsUi.choice(draft.chatStyle,
                Arrays.stream(ChatStyleType.values()).map(ChatStyleType::getId).toList(),
                id -> ChatStyleType.fromId(id).getDisplayName(), this::restructured));
        f.endCard();
    }

    private void window(SettingsForm f) {
        new ImageSection(draft.chatImage, "chat window", () -> preview.image(), this::edited, this::restructured)
                .rows(f, "Chat window picture");
        f.endCard();
    }

    private void roleplayText(SettingsForm f) {
        f.section("Roleplay text");
        f.row("Quotes", "Text inside \"quotation marks\", the words a character says.", SettingsUi.color(draft.dialogueColor, false, this::edited));
        f.row("Actions", "Text inside *asterisks*, what a character does.", SettingsUi.color(draft.actionColor, false, this::edited));
        f.endCard();
    }

    private void avatars(SettingsForm f, boolean roleplay) {
        f.section("Avatars");
        f.row("Show avatars", "Pictures next to messages.", SettingsUi.toggle(draft.avatarShow, this::restructured));
        if (draft.avatarShow.get()) {
            f.row("Show yours", "Also show a picture next to your own messages.", SettingsUi.toggle(draft.avatarShowUser, this::edited));
            f.row("Shape", "How avatars are cut.", SettingsUi.choice(draft.avatarShape,
                    Arrays.stream(AvatarShape.values()).map(AvatarShape::getId).toList(),
                    id -> AvatarShape.fromId(id).getLabel(), this::restructured));
            if (AvatarShape.fromId(draft.avatarShape.get()) == AvatarShape.ROUNDED) {
                f.row("Corner roundness", "How round the corners are, as a percent of the avatar's short side.", SettingsUi.intSpinner(draft.avatarRoundness, 0, 50, 1, this::edited));
            }
            if (roleplay) {
                f.row("Portrait width", "How wide the picture is on each message.", SettingsUi.intSpinner(draft.portraitWidth, 16, 600, 1, this::edited));
                f.row("Portrait height", "How tall the picture is on each message.", SettingsUi.intSpinner(draft.portraitHeight, 16, 600, 1, this::edited));
            } else {
                f.row("Width", "How wide an avatar is. Type any size.", SettingsUi.intSpinner(draft.avatarWidth, 16, 256, 1, this::edited));
                f.row("Height", "How tall an avatar is. Type any size.", SettingsUi.intSpinner(draft.avatarHeight, 16, 256, 1, this::edited));
            }
            avatarBorder(f);
            new ImageSection(draft.avatarImage, "avatar", () -> null, this::edited, this::restructured).layout(f, "Avatar picture");
        }
        f.endCard();
    }

    private void avatarBorder(SettingsForm f) {
        f.section("Avatar border");
        f.row("Thickness", "A line around each avatar. 0 is no border.", SettingsUi.intSpinner(draft.avatarBorderWidth, 0, 12, 1, this::edited));
        f.row("Spacing", "Room between the border and the picture.", SettingsUi.intSpinner(draft.avatarBorderGap, 0, 12, 1, this::edited));
        f.row("Color", "Per character uses the color of their initial badge.", SettingsUi.choice(draft.avatarBorderColorMode,
                Arrays.stream(AvatarBorderColor.values()).map(AvatarBorderColor::getId).toList(),
                id -> AvatarBorderColor.fromId(id).getLabel(), this::restructured));
        if (AvatarBorderColor.fromId(draft.avatarBorderColorMode.get()) == AvatarBorderColor.CUSTOM) {
            f.row("Custom color", "The color of the border.", SettingsUi.color(draft.avatarBorderColor, true, this::edited));
        }
    }

    private void names(SettingsForm f) {
        f.section("Names");
        f.row("Show names", "Who each message is from.", SettingsUi.toggle(draft.nameShow, this::restructured));
        if (draft.nameShow.get()) {
            f.row("Show yours", "Also put your name on your own messages.", SettingsUi.toggle(draft.nameShowUser, this::edited));
            if (draft.avatarShow.get()) {
                f.row("Position", "Where the name sits around the picture.", SettingsUi.choice(draft.namePosition,
                        Arrays.stream(NamePosition.values()).map(NamePosition::getId).toList(),
                        id -> NamePosition.fromId(id).getLabel(), this::edited));
                f.row("Spacing", "Room between the picture and the name.", SettingsUi.intSpinner(draft.nameGap, 0, 80, 1, this::edited));
            }
            f.row("Alignment", "Where the name lines up in its space. Above or below the picture, that's the picture's width.", SettingsUi.choice(draft.nameAlign,
                    Arrays.stream(NameAlign.values()).map(NameAlign::getId).toList(),
                    id -> NameAlign.fromId(id).getLabel(), this::edited));
            f.row("Size", "How big the name is.", SettingsUi.intSpinner(draft.nameSize, 10, 48, 1, this::edited));
            f.row("Bold", null, SettingsUi.toggle(draft.nameBold, this::edited));
            f.row("Italic", null, SettingsUi.toggle(draft.nameItalic, this::edited));
            f.row("Color", "Per character uses the color of their initial badge.", SettingsUi.choice(draft.nameColorMode,
                    Arrays.stream(NameColor.values()).map(NameColor::getId).toList(),
                    id -> NameColor.fromId(id).getLabel(), this::restructured));
            if (NameColor.fromId(draft.nameColorMode.get()) == NameColor.CUSTOM) {
                f.row("Custom color", "The color of the names.", SettingsUi.color(draft.nameColor, true, this::edited));
            }
        }
        f.endCard();
    }

    private void edited() {
        preview.show(draft);
        changed.run();
    }

    private void restructured() {
        changed.run();
        redraw.run();
    }
}
