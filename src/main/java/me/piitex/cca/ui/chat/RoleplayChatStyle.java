package me.piitex.cca.ui.chat;

import me.piitex.cca.config.AppearanceSettings;
import me.piitex.cca.model.Character;
import me.piitex.cca.model.ChatMessage;
import me.piitex.cca.model.Role;
import me.piitex.cca.theme.AppTheme;
import me.piitex.cca.theme.Palette;
import me.piitex.cca.ui.Components;
import me.piitex.engine.ui.Element;
import me.piitex.engine.ui.color.Color;
import me.piitex.engine.ui.containers.Container;
import me.piitex.engine.ui.overlays.SeparatorOverlay;
import me.piitex.engine.ui.overlays.TextOverlay;
import me.piitex.engine.ui.text.TextSpan;
import me.piitex.engine.ui.theme.Theme;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Each message is a full width card with the speaker's picture and name on top, then the text at a bigger
 * size. Made for replies that are a few paragraphs long.
 * <p>
 * The character and the user get the same portrait, and their names are set out the same way, see {@link NameLook}.
 * "Dialogue" and *actions* are colored differently from the narration.
 */
final class RoleplayChatStyle implements ChatStyle {
    private final Theme theme = Components.theme();

    private static final double CARD_PADDING = 22;
    private static final double SECTION_GAP = 16;
    // How far in from the top or bottom of the portrait a name beside it sits.
    private static final double NAME_INSET = 4;
    // The least room a name beside a very wide portrait is cut to.
    private static final double MIN_NAME_WIDTH = 40;
    private static final float BODY_FONT = 16f;
    private static final float BODY_LINE_SPACING = 7f;

    // "straight" or “curly” quotes, or *asterisks*. One pattern so the matches come out in order and never overlap.
    private static final Pattern MARKUP = Pattern.compile("\"[^\"\\n]*\"|“[^”\\n]*”|\\*[^*\\n]+\\*");

    private final AvatarLook avatars;
    private final NameLook names;
    private final Color dialogue;
    private final Color action;
    private final MessageBody.Look look = new MessageBody.Look(BODY_FONT, Palette.text(), BODY_LINE_SPACING, this::styleSpans);
    private final MessageBody.Kept bodies = new MessageBody.Kept(look);

    RoleplayChatStyle(AppearanceSettings settings) {
        avatars = AvatarLook.of(settings);
        names = NameLook.of(settings);
        dialogue = colorOf(settings.dialogueColor.get(), Color.LIGHT_YELLOW);
        action = colorOf(settings.actionColor.get(), Color.LIGHT_BLUE);
    }

    private static Color colorOf(String hex, Color fallback) {
        Color parsed = AppTheme.parseHex(hex);
        return parsed == null ? fallback : parsed;
    }

    @Override
    public Element buildMessage(ChatMessage message, Character character, Speaker speaker, Speaker user, double width, MessageActions actions) {
        boolean fromUser = message.getSender() == Role.USER;
        double innerWidth = Math.max(0, width - 2 * CARD_PADDING);

        Element picture = !avatars.shownFor(fromUser) ? null
                : fromUser ? ChatAvatars.user(user, avatars.portraitWidth(), avatars.portraitHeight(), avatars)
                : ChatAvatars.character(speaker, avatars.portraitWidth(), avatars.portraitHeight(), avatars, actions.editCharacter());

        TextOverlay nameText = !names.shownFor(fromUser) ? null
                : names.text(fromUser ? ChatAvatars.userName(user) : speaker.name(), fromUser ? user : speaker,
                nameRoom(picture, innerWidth));

        SeparatorOverlay divider = new SeparatorOverlay(innerWidth);
        divider.setLineColor(Palette.border());

        boolean editing = actions.editing() != null;
        MessageBody body = editing ? actions.editing().body() : bodies.get(message.getContent(), innerWidth, actions);
        body.fit(innerWidth);

        double headerHeight = placeHeader(picture, nameText, innerWidth);
        // With no picture and no name the card is just the text, with nothing to divide it from.
        boolean hasHeader = picture != null || nameText != null;
        double dividerY = CARD_PADDING + headerHeight + SECTION_GAP;
        double bodyY = hasHeader ? dividerY + divider.getHeight() + SECTION_GAP : CARD_PADDING;
        double actionsY = bodyY + body.getHeight() + SECTION_GAP - 6;
        double cardHeight = actionsY + MessageActionBar.HEIGHT + CARD_PADDING - 8;

        Container card = new Container(width, cardHeight);
        card.getStyling().setCornerRadius(18f);
        card.getStyling().setBorderThickness(editing ? 1.5f : 1f);
        card.getStyling().setBorderColor(editing ? Palette.accent() : Palette.border());
        // The user's cards get the same tint as their text bubbles.
        Components.fill(card, fromUser ? Palette.tint() : Palette.field());

        if (picture != null) card.addElement(picture);
        if (nameText != null) card.addElement(nameText);
        if (hasHeader) {
            divider.setPosition(CARD_PADDING, dividerY);
            card.addElement(divider);
        }

        body.setPosition(CARD_PADDING, bodyY);
        card.addElement(body);

        Container bar = MessageActionBar.build(actions);
        if (bar != null) {
            bar.setPosition(CARD_PADDING - 6, actionsY); // Lines up the icons with the text, not their hover circles.
            card.addElement(bar);
        }

        card.setContextMenu(MessageActionMenu.build(actions));
        return card;
    }

    // The widest a name can be where it's going to sit.
    private double nameRoom(Element picture, double innerWidth) {
        if (picture == null || names.position() == NamePosition.ABOVE || names.position() == NamePosition.BELOW) return innerWidth;
        return Math.max(MIN_NAME_WIDTH, innerWidth - picture.getWidth() - names.gap());
    }

    // Positions the picture and name at the top of the card and returns how tall they are together. Either may be null.
    private double placeHeader(Element picture, TextOverlay name, double innerWidth) {
        if (name == null) {
            if (picture == null) return 0;
            picture.setPosition(CARD_PADDING, CARD_PADDING);
            return picture.getHeight();
        }
        if (picture == null) {
            name.setPosition(CARD_PADDING + names.align().offset(innerWidth, name.getWidth()), CARD_PADDING);
            return name.getHeight();
        }

        NamePosition position = names.position();
        if (position == NamePosition.ABOVE || position == NamePosition.BELOW) {
            boolean above = position == NamePosition.ABOVE;
            double x = CARD_PADDING + names.align().offset(picture.getWidth(), name.getWidth());
            name.setPosition(x, above ? CARD_PADDING : CARD_PADDING + picture.getHeight() + names.gap());
            picture.setPosition(CARD_PADDING, above ? CARD_PADDING + name.getHeight() + names.gap() : CARD_PADDING);
            return picture.getHeight() + names.gap() + name.getHeight();
        }

        double spare = picture.getHeight() - name.getHeight();
        double down = switch (position) {
            case MIDDLE -> Math.max(0, spare / 2);
            case BOTTOM -> Math.max(0, spare - NAME_INSET);
            default -> NAME_INSET;
        };
        double besideX = picture.getWidth() + names.gap();
        picture.setPosition(CARD_PADDING, CARD_PADDING);
        name.setPosition(CARD_PADDING + besideX + names.align().offset(innerWidth - besideX, name.getWidth()), CARD_PADDING + down);
        return Math.max(picture.getHeight(), down + name.getHeight());
    }

    @Override
    public MessageBody.Look look() {
        return look;
    }

    @Override
    public void startRedraw() {
        bodies.startPass();
    }

    @Override
    public double messageGap() {
        return 18;
    }

    // Uses the matcher's char indexes as they are. TextSpan says code points but the text area actually
    // slices lines with substring, so converting would shift every span after an emoji.
    private List<TextSpan> styleSpans(String text) {
        List<TextSpan> spans = new ArrayList<>();
        Matcher matcher = MARKUP.matcher(text);
        while (matcher.find()) {
            Color color = text.charAt(matcher.start()) == '*' ? action : dialogue;
            spans.add(new TextSpan(matcher.start(), matcher.end(), color));
        }
        return spans;
    }
}
