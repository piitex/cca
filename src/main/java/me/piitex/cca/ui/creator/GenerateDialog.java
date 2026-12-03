package me.piitex.cca.ui.creator;

import me.piitex.cca.App;
import me.piitex.cca.backend.model.ModelLibrary;
import me.piitex.cca.backend.server.ChatCompletion;
import me.piitex.cca.backend.server.ProfileWriter;
import me.piitex.cca.backend.server.ProfileWriter.Companion;
import me.piitex.cca.backend.server.ProfileWriter.Kind;
import me.piitex.cca.backend.server.ProfileWriter.Length;
import me.piitex.cca.backend.server.ProfileWriter.Part;
import me.piitex.cca.backend.server.ServerProcess;
import me.piitex.cca.config.ModelSettings;
import me.piitex.cca.theme.Palette;
import me.piitex.cca.ui.Components;
import me.piitex.engine.scheduler.Scheduler;
import me.piitex.engine.ui.color.Color;
import me.piitex.engine.ui.color.Paint;
import me.piitex.engine.ui.containers.Container;
import me.piitex.engine.ui.containers.ModalContainer;
import me.piitex.engine.ui.icons.Feather;
import me.piitex.engine.ui.overlays.ButtonOverlay;
import me.piitex.engine.ui.overlays.CheckBoxOverlay;
import me.piitex.engine.ui.overlays.TextAreaOverlay;
import me.piitex.engine.ui.overlays.TextFieldOverlay;
import me.piitex.engine.ui.overlays.TextFlowOverlay;
import me.piitex.engine.ui.overlays.TextOverlay;
import me.piitex.engine.ui.scroll.ScrollContainer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * "Generate with AI" for a creator: they describe who they want, the model writes it while they watch, and the parts
 * they keep are handed back to go into the form. Nothing is saved here.
 * <p>
 * One is kept per form so the description and options are still there the next time it opens.
 */
final class GenerateDialog {
    private static final double MAX_WIDTH = 760;
    private static final double MAX_HEIGHT = 680;
    private static final double MARGIN = 20;
    private static final double PADDING = 24;
    private static final double BUTTON_HEIGHT = 36;
    private static final double CARD_PADDING = 12;
    private static final double SMALL_HEIGHT = 28;
    // A cloud model that thinks first spends the limit on that too.
    private static final int CLOUD_THINKING_TOKENS = 4096;
    // Less room than this isn't worth sending.
    private static final int MIN_TOKENS = 200;
    private static final int IDEA_TOKENS = 200;
    // How many earlier ideas the model is told to steer clear of.
    private static final int REMEMBERED_IDEAS = 12;

    private enum Stage {PROMPT, WRITING, REVIEW, UNREADABLE, FAILED}

    // What's in the form when the dialog opens. Companion is null unless a user is being written for a character.
    record Form(Map<Part, String> text, Companion companion, String replyFormat) {
    }

    private final Kind kind;
    private final TextAreaOverlay promptField;
    private final TextFieldOverlay changeField;
    private final EnumSet<Part> wanted;
    private Length length = Length.MEDIUM;
    private boolean fitCompanion = true;
    private boolean opened;

    // The suggestions under the description. They start as fixed ones and the model can be asked for others.
    private List<String> ideas;
    private final List<String> seenIdeas;
    private ChatCompletion ideaRequest;
    private int ideaNumber;
    private ScrollContainer promptScroll;

    private ModalContainer modal;
    private Container panel;
    private Form form;
    private Consumer<Map<Part, String>> onFill;
    private Stage stage;

    // What the model has written so far, and what they've done with it.
    private final Map<Part, String> draft = new EnumMap<>(Part.class);
    private final EnumSet<Part> skipped = EnumSet.noneOf(Part.class);
    private final EnumSet<Part> rewritten = EnumSet.noneOf(Part.class);
    private final EnumSet<Part> unfinished = EnumSet.noneOf(Part.class);
    // Everything the last Generate asked for, so the missing ones can be asked for again.
    private List<Part> generated = List.of();
    // What went wrong, shown above the buttons.
    private String problem;
    private boolean ranOut;
    private String unreadable = "";

    // The request in flight. Anything from an older one is ignored, its number no longer matches.
    private ChatCompletion request;
    private int requestNumber;
    private List<Part> writing = List.of();
    private volatile String latest = "";
    private volatile boolean thinking;
    private final AtomicBoolean progressQueued = new AtomicBoolean();
    private ScrollContainer cards;
    private TextOverlay statusText;
    private double cardWidth;
    // The bottom of the part being written, and where the list was last scrolled to keep it in view.
    private double activeBottom;
    private double followed;

    GenerateDialog(Kind kind) {
        this.kind = kind;
        this.wanted = EnumSet.copyOf(Part.of(kind));
        this.ideas = kind == Kind.USER
                ? List.of("A broke treasure hunter", "A medic who talks too much", "A runaway noble")
                : List.of("A retired dragon who runs an inn", "A ship's computer that misses its crew", "A rival from art school");
        this.seenIdeas = new ArrayList<>(ideas);

        promptField = Components.textArea(110);
        promptField.setPlaceholder(kind == Kind.USER
                ? "e.g. A cartographer who is far braver on paper than in person."
                : "e.g. A sharp-tongued guide who leads travellers across a flooded wasteland.");

        changeField = new TextFieldOverlay(10, BUTTON_HEIGHT);
        changeField.setPlaceholder("Ask for a change, e.g. make them drier and less friendly");
        changeField.onSubmit(text -> revise());
    }

    void open(Form form, Consumer<Map<Part, String>> onFill) {
        this.form = form;
        this.onFill = onFill;
        // A name they already typed is kept unless they ask for a new one.
        if (!opened && !form.text().getOrDefault(Part.NAME, "").isBlank()) wanted.remove(Part.NAME);
        opened = true;
        clearDraft();
        changeField.setText("");
        stage = Stage.PROMPT;

        panel = new Container(width(), height());
        panel.useTheme();
        panel.getStyling().setCornerRadius(Components.PANEL_RADIUS);
        Components.fill(panel, Palette.panel(1f));
        panel.getStyling().setBorderThickness(1f);
        panel.getStyling().setBorderColor(Palette.border());

        modal = new ModalContainer(panel);
        // A stray click shouldn't throw away a reply.
        modal.setDismissOnBackdropClick(false);
        modal.onClose(this::abandon);
        render();
        modal.show(App.window);
        Scheduler.runLater(() -> App.window.requestFocus(promptField));
    }

    private double width() {
        return Math.min(MAX_WIDTH, App.window.getWindowOptions().getWidth() - 2 * MARGIN);
    }

    private double height() {
        return Math.min(MAX_HEIGHT, App.window.getWindowOptions().getHeight() - 2 * MARGIN);
    }

    private void clearDraft() {
        draft.clear();
        skipped.clear();
        rewritten.clear();
        unfinished.clear();
        generated = List.of();
        problem = null;
        ranOut = false;
        unreadable = "";
    }

    // Layout

    private void render() {
        double width = width(), height = height();
        panel.setWidth(width);
        panel.setHeight(height);
        Components.clear(panel);
        cards = null;
        promptScroll = null;
        // Escape only closes it while there's nothing to lose.
        modal.setDismissOnEscape(stage == Stage.PROMPT || stage == Stage.FAILED);

        double inner = width - 2 * PADDING;
        double top = renderHeader(inner);
        double bottom = height - PADDING;
        switch (stage) {
            case PROMPT -> renderPrompt(inner, top, bottom);
            case WRITING -> renderWriting(inner, top, bottom);
            case REVIEW -> renderReview(inner, top, bottom);
            case UNREADABLE -> renderUnreadable(inner, top, bottom);
            case FAILED -> renderFailed(inner, top, bottom);
        }
    }

    // The title with the model under it. Returns the y below them.
    private double renderHeader(double width) {
        String who = kind == Kind.USER ? "user" : "character";
        String title = switch (stage) {
            case PROMPT -> "Generate a " + who;
            case WRITING -> "Writing your " + who + "...";
            case REVIEW -> "Check what it wrote";
            case UNREADABLE -> "The model ignored the layout";
            case FAILED -> "That didn't work";
        };
        TextOverlay titleText = new TextOverlay(title, 18f, Palette.text());
        titleText.setPosition(PADDING, PADDING);
        panel.addElement(titleText);

        double y = PADDING + titleText.getHeight() + 6;
        statusText = Components.fitText(status(), 12f, Palette.muted(), width - 40);
        statusText.setTextColor(Palette.muted());
        statusText.setPosition(PADDING, y);
        panel.addElement(statusText);

        Container close = Components.iconButton(Feather.X, "Close", Palette.mutedColor(), Palette.buttonHover(), () -> modal.close());
        close.setPosition(PADDING + width - Components.CONTROL_SIZE, PADDING - 4);
        panel.addElement(close);
        return y + statusText.getHeight() + 18;
    }

    private String status() {
        ModelSettings settings = App.instance.getModelSettings();
        if (stage == Stage.WRITING && latest.isEmpty()) {
            if (thinking) return "Thinking...";
            if (!settings.usesCloud() && ServerProcess.get().getState() != ServerProcess.State.READY) return "Loading the model...";
        }
        if (settings.usesCloud()) {
            String model = settings.cloudModel.get().trim();
            return "Cloud endpoint" + (model.isEmpty() ? "" : " · " + model);
        }
        Path model = ModelLibrary.resolve(settings);
        return model == null ? "No model chosen yet, see the Models page" : "Local model · " + model.getFileName();
    }

    private void renderPrompt(double width, double top, double bottom) {
        double buttonsY = bottom - BUTTON_HEIGHT;
        ScrollContainer scroll = new ScrollContainer(width, Math.max(0, buttonsY - 14 - top));
        double inner = width - scroll.getScrollBarStyle().getThickness() - 2 * scroll.getScrollBarStyle().getMargin();

        double y = label(scroll, kind == Kind.USER ? "Who do you want to play?" : "Who do you want to talk to?", 0);
        promptField.setPosition(0, y);
        promptField.setWidth(inner);
        promptField.setHeight(110);
        scroll.addElement(promptField);
        y += 110 + 10;

        List<ButtonOverlay> suggestions = new ArrayList<>();
        for (String idea : ideas) {
            ButtonOverlay button = chip(idea, false);
            // A long one in a narrow window is cut short on the chip, picking it still gives all of it.
            if (button.getWidth() > inner) {
                button = chip(Components.fitText(idea, 12f, Palette.text(), inner - 28).getText(), false);
            }
            button.onAction(() -> promptField.setText(idea));
            suggestions.add(button);
        }
        boolean thinkingUp = ideaRequest != null;
        ButtonOverlay shuffle = chip(thinkingUp ? "Thinking of ideas... Stop" : "New ideas", false);
        shuffle.setIcon(thinkingUp ? Feather.X : Feather.SHUFFLE);
        shuffle.setWidth(shuffle.getWidth() + 22);
        shuffle.getStyling().setBorderColor(Palette.accent());
        shuffle.onAction(() -> {
            if (ideaRequest != null) {
                cancelIdeas();
                redrawPrompt();
            } else {
                newIdeas();
            }
        });
        suggestions.add(shuffle);
        y = flow(scroll, suggestions, y, inner) + 8;

        if (form.companion() != null) {
            CheckBoxOverlay check = new CheckBoxOverlay(20, fitCompanion);
            check.onToggle(on -> fitCompanion = on);
            check.setPosition(0, y);
            scroll.addElement(check);
            TextFlowOverlay text = new TextFlowOverlay("Make them fit the character (sends its name, persona and scenario along)",
                    inner - 30, 13f, Palette.text());
            text.setPosition(30, y + 2);
            scroll.addElement(text);
            y += Math.max(20, text.getHeight()) + 16;
        }

        y = label(scroll, "Write these", y);
        List<ButtonOverlay> parts = new ArrayList<>();
        for (Part part : Part.of(kind)) {
            boolean on = wanted.contains(part);
            ButtonOverlay button = chip(part.label(kind), on);
            button.setIcon(on ? Feather.CHECK : Feather.PLUS);
            button.setWidth(button.getWidth() + 22);
            button.onAction(() -> {
                if (!wanted.remove(part)) wanted.add(part);
                problem = null;
                render();
            });
            parts.add(button);
        }
        y = flow(scroll, parts, y, inner) + 8;

        y = label(scroll, "Detail", y);
        List<ButtonOverlay> lengths = new ArrayList<>();
        for (Length option : Length.values()) {
            ButtonOverlay button = chip(option.label(), option == length);
            button.setWidth(100);
            button.onAction(() -> {
                length = option;
                render();
            });
            lengths.add(button);
        }
        y = flow(scroll, lengths, y, inner) + 8;

        if (wanted.stream().anyMatch(this::inForm)) {
            TextFlowOverlay note = muted("Some of these already have text in the form. You can still keep it after seeing "
                    + "what the model writes.", inner);
            note.setPosition(0, y);
            scroll.addElement(note);
        }
        scroll.setPosition(PADDING, top);
        panel.addElement(scroll);
        promptScroll = scroll;

        if (problem != null) {
            // Wraps beside the buttons.
            TextFlowOverlay warning = new TextFlowOverlay(problem, width - 270, 12f, Components.WARN);
            warning.setTextColor(Components.WARN);
            warning.setPosition(PADDING, buttonsY + (BUTTON_HEIGHT - warning.getHeight()) / 2);
            panel.addElement(warning);
        }
        ButtonOverlay generate = Components.accentButton("Generate", 14f, 140, BUTTON_HEIGHT);
        generate.onAction(this::generate);
        ButtonOverlay cancel = outlined("Cancel", 100);
        cancel.onAction(() -> modal.close());
        rightAligned(width, buttonsY, cancel, generate);
    }

    private void newIdeas() {
        ModelSettings settings = App.instance.getModelSettings();
        var messages = ProfileWriter.ideaMessages(kind, fitCompanion ? form.companion() : null, seenIdeas);
        int maxTokens = settings.usesCloud() ? IDEA_TOKENS + CLOUD_THINKING_TOKENS : IDEA_TOKENS;
        String grammar = settings.usesCloud() ? null : ProfileWriter.ideaGrammar();
        problem = null;
        int number = ++ideaNumber;
        ideaRequest = ChatCompletion.write(messages, maxTokens, grammar, new ChatCompletion.Listener() {
            @Override
            public void onProgress(String content, String reasoning) {
                // They're short enough to wait for.
            }

            @Override
            public void onComplete(String content, String reasoning, boolean cancelled) {
                Scheduler.runLater(() -> {
                    if (number == ideaNumber) showIdeas(ProfileWriter.ideas(content), null);
                });
            }

            @Override
            public void onError(String message) {
                Scheduler.runLater(() -> {
                    if (number == ideaNumber) showIdeas(List.of(), message);
                });
            }
        });
        redrawPrompt();
    }

    // The earlier ones stay if nothing usable came back.
    private void showIdeas(List<String> fresh, String error) {
        ideaRequest = null;
        if (fresh.isEmpty()) {
            problem = error != null ? error : "The model didn't come up with any ideas. Try again.";
        } else {
            ideas = fresh;
            seenIdeas.addAll(fresh);
            while (seenIdeas.size() > REMEMBERED_IDEAS) seenIdeas.removeFirst();
        }
        if (stage == Stage.PROMPT) redrawPrompt();
    }

    private void cancelIdeas() {
        ideaNumber++;
        if (ideaRequest != null) ideaRequest.cancel();
        ideaRequest = null;
    }

    // Ideas arrive while they may be typing or scrolled down, neither of which should move.
    private void redrawPrompt() {
        double offset = promptScroll == null ? 0 : promptScroll.getScrollOffsetY();
        render();
        if (promptScroll != null) promptScroll.scrollTo(0, Math.min(offset, promptScroll.getMaxScrollY()));
    }

    private boolean inForm(Part part) {
        return !form.text().getOrDefault(part, "").isBlank();
    }

    private void renderWriting(double width, double top, double bottom) {
        double buttonsY = bottom - BUTTON_HEIGHT;
        addCards(width, top, buttonsY - 14);

        TextOverlay hint = muted("Stop keeps whatever has been written so far.");
        hint.setPosition(PADDING, buttonsY + (BUTTON_HEIGHT - hint.getHeight()) / 2);
        panel.addElement(hint);

        ButtonOverlay stop = outlined("Stop", 110);
        stop.onAction(this::stop);
        rightAligned(width, buttonsY, stop);
    }

    private void renderReview(double width, double top, double bottom) {
        double buttonsY = bottom - BUTTON_HEIGHT;
        double changeY = buttonsY - 12 - BUTTON_HEIGHT;
        double listBottom = changeY - 14;

        List<Part> missing = missing();
        String notice = problem != null ? problem : missing.isEmpty() ? null
                : (ranOut ? "It ran out of room. " : "") + "Not finished: " + names(missing) + ".";
        if (notice != null) {
            double restWidth = missing.isEmpty() ? 0 : 140;
            TextFlowOverlay text = new TextFlowOverlay(notice, width - restWidth - 12, 12f, Components.WARN);
            text.setTextColor(Components.WARN);
            double rowHeight = Math.max(text.getHeight(), missing.isEmpty() ? 0 : SMALL_HEIGHT);
            double y = listBottom - rowHeight;
            text.setPosition(PADDING, y + (rowHeight - text.getHeight()) / 2);
            panel.addElement(text);
            if (!missing.isEmpty()) {
                ButtonOverlay rest = Components.secondaryButton("Write the rest", 12f, restWidth, SMALL_HEIGHT);
                rest.setPosition(PADDING + width - restWidth, y + (rowHeight - SMALL_HEIGHT) / 2);
                rest.onAction(() -> start(missing, ""));
                panel.addElement(rest);
            }
            listBottom = y - 10;
        }
        addCards(width, top, listBottom);

        double reviseWidth = 100;
        changeField.setPosition(PADDING, changeY);
        changeField.setWidth(width - reviseWidth - 10);
        changeField.setHeight(BUTTON_HEIGHT);
        panel.addElement(changeField);
        ButtonOverlay revise = Components.secondaryButton("Revise", 13f, reviseWidth, BUTTON_HEIGHT);
        revise.setPosition(PADDING + width - reviseWidth, changeY);
        revise.onAction(this::revise);
        panel.addElement(revise);

        ButtonOverlay back = outlined("Edit prompt", 120);
        back.setPosition(PADDING, buttonsY);
        back.onAction(this::backToPrompt);
        panel.addElement(back);

        ButtonOverlay fill = Components.accentButton("Fill in the form", 14f, 170, BUTTON_HEIGHT);
        fill.onAction(this::fill);
        ButtonOverlay discard = outlined("Discard", 100);
        discard.onAction(() -> modal.close());
        rightAligned(width, buttonsY, discard, fill);
    }

    private void renderUnreadable(double width, double top, double bottom) {
        double buttonsY = bottom - BUTTON_HEIGHT;
        TextFlowOverlay intro = muted("Some small models answer in one block instead of the sections asked for. "
                + "Nothing is thrown away.", width);
        intro.setPosition(PADDING, top);
        panel.addElement(intro);

        double listTop = top + intro.getHeight() + 12;
        ScrollContainer scroll = new ScrollContainer(width, Math.max(0, buttonsY - 14 - listTop));
        TextFlowOverlay reply = new TextFlowOverlay(unreadable, width - 20, 13f, Palette.text());
        reply.setPosition(0, 0);
        scroll.addElement(reply);
        scroll.setPosition(PADDING, listTop);
        panel.addElement(scroll);

        ButtonOverlay back = outlined("Edit prompt", 120);
        back.setPosition(PADDING, buttonsY);
        back.onAction(this::backToPrompt);
        panel.addElement(back);

        String persona = Part.PERSONA.label(kind);
        ButtonOverlay use = Components.secondaryButton("Put it all in " + persona, 13f, 180, BUTTON_HEIGHT);
        use.onAction(() -> {
            draft.put(Part.PERSONA, unreadable);
            generated = List.of();
            stage = Stage.REVIEW;
            render();
        });
        ButtonOverlay again = Components.accentButton("Try again", 14f, 130, BUTTON_HEIGHT);
        again.onAction(this::generate);
        rightAligned(width, buttonsY, use, again);
    }

    private void renderFailed(double width, double top, double bottom) {
        double buttonsY = bottom - BUTTON_HEIGHT;
        TextFlowOverlay reason = new TextFlowOverlay(problem == null ? "" : problem, width, 13f, Components.WARN);
        reason.setTextColor(Components.WARN);
        reason.setPosition(PADDING, top);
        panel.addElement(reason);

        TextFlowOverlay hint = muted("Your description is kept.", width);
        hint.setPosition(PADDING, top + reason.getHeight() + 10);
        panel.addElement(hint);

        ButtonOverlay back = outlined("Edit prompt", 120);
        back.setPosition(PADDING, buttonsY);
        back.onAction(this::backToPrompt);
        panel.addElement(back);

        ButtonOverlay again = Components.accentButton("Try again", 14f, 130, BUTTON_HEIGHT);
        again.onAction(this::generate);
        ButtonOverlay close = outlined("Close", 100);
        close.onAction(() -> modal.close());
        rightAligned(width, buttonsY, close, again);
    }

    // The sections

    private void addCards(double width, double top, double bottom) {
        cards = new ScrollContainer(width, Math.max(0, bottom - top));
        cardWidth = width - cards.getScrollBarStyle().getThickness() - 2 * cards.getScrollBarStyle().getMargin();
        fillCards();
        cards.setPosition(PADDING, top);
        panel.addElement(cards);
    }

    private void fillCards() {
        Components.clear(cards);
        boolean busy = stage == Stage.WRITING;
        activeBottom = 0;
        Map<Part, String> incoming = busy ? ProfileWriter.parse(latest, writing, true) : Map.of();
        Part current = null;
        for (Part part : incoming.keySet()) current = part;

        // A reply that isn't following the layout still shows as it comes in.
        if (busy && incoming.isEmpty() && latest.length() > 200) {
            placeCard("Reply", "", latest, true, false, null, 0);
            return;
        }

        double y = 0;
        for (Part part : Part.of(kind)) {
            boolean beingWritten = busy && writing.contains(part);
            if (!beingWritten && !draft.containsKey(part)) continue;
            if (beingWritten) {
                String text = incoming.getOrDefault(part, "");
                String state = !incoming.containsKey(part) ? "Waiting" : part == current ? "Writing..." : "Done";
                y = placeCard(part.label(kind), state, text, part == current, !incoming.containsKey(part), null, y);
            } else {
                y = placeCard(part.label(kind), busy ? "" : state(part), draft.get(part), false,
                        !busy && skipped.contains(part), busy ? null : part, y);
            }
        }
    }

    private String state(Part part) {
        if (part == Part.LOREBOOK) {
            int count = ProfileWriter.lore(draft.get(part)).size();
            if (count == 0) return "No \"keyword: entry\" lines, nothing to add";
            if (inForm(part)) return "Added to the entries already there";
        }
        if (unfinished.contains(part)) return "Unfinished";
        if (inForm(part)) return "Replaces what's in the form";
        return rewritten.contains(part) ? "Rewritten" : "";
    }

    // One part with its state, and Rewrite and Use buttons when part isn't null. Returns the y for the next one.
    private double placeCard(String title, String state, String text, boolean active, boolean faded, Part part, double y) {
        double inner = cardWidth - 2 * CARD_PADDING;
        TextFlowOverlay body = text.isEmpty() ? null
                : new TextFlowOverlay(text, inner, 13f, faded ? Palette.muted() : Palette.text());
        if (body != null && faded) body.setTextColor(Palette.muted());
        double cardHeight = CARD_PADDING + SMALL_HEIGHT + (body == null ? 0 : 6 + body.getHeight()) + CARD_PADDING;

        Container card = new Container(cardWidth, cardHeight);
        Components.fill(card, Palette.field());
        card.getStyling().setCornerRadius(14f);
        card.getStyling().setBorderThickness(1f);
        card.getStyling().setBorderColor(active ? Palette.accent() : Palette.border());

        TextOverlay heading = new TextOverlay(title, 13f, Palette.accent());
        heading.setTextColor(faded ? Palette.muted() : Palette.accent());
        heading.setPosition(CARD_PADDING, CARD_PADDING + (SMALL_HEIGHT - heading.getHeight()) / 2);
        card.addElement(heading);

        double buttons = 0;
        if (part != null) {
            boolean kept = !skipped.contains(part);
            ButtonOverlay use = chip(kept ? "Using" : "Skipped", kept);
            use.setWidth(92);
            if (kept) {
                use.setIcon(Feather.CHECK);
            }
            use.setHeight(SMALL_HEIGHT);
            use.setPosition(cardWidth - CARD_PADDING - 92, CARD_PADDING);
            use.onAction(() -> {
                if (!skipped.remove(part)) skipped.add(part);
                problem = null;
                redrawKeepingScroll();
            });
            card.addElement(use);

            ButtonOverlay rewrite = Components.secondaryButton("Rewrite", 12f, 80, SMALL_HEIGHT);
            rewrite.setPosition(cardWidth - CARD_PADDING - 92 - 8 - 80, CARD_PADDING);
            rewrite.onAction(() -> start(List.of(part), ""));
            card.addElement(rewrite);
            buttons = 92 + 8 + 80 + 12;
        }

        if (!state.isEmpty()) {
            double stateX = CARD_PADDING + heading.getWidth() + 10;
            TextOverlay stateText = Components.fitText(state, 12f, Palette.muted(), Math.max(20, cardWidth - CARD_PADDING - buttons - stateX));
            stateText.setTextColor(Palette.muted());
            stateText.setPosition(stateX, CARD_PADDING + (SMALL_HEIGHT - stateText.getHeight()) / 2);
            card.addElement(stateText);
        }

        if (body != null) {
            body.setPosition(CARD_PADDING, CARD_PADDING + SMALL_HEIGHT + 6);
            card.addElement(body);
        }
        card.setPosition(0, y);
        cards.addElement(card);
        if (active) activeBottom = y + cardHeight;
        return y + cardHeight + 10;
    }

    private void redrawKeepingScroll() {
        double offset = cards == null ? 0 : cards.getScrollOffsetY();
        render();
        if (cards != null) cards.scrollTo(0, Math.min(offset, cards.getMaxScrollY()));
    }

    // Asking the model

    private void generate() {
        if (promptField.getText().isBlank()) {
            showPromptProblem("Describe who you want first.");
            return;
        }
        if (wanted.isEmpty()) {
            showPromptProblem("Pick at least one thing to write.");
            return;
        }
        clearDraft();
        generated = Part.of(kind).stream().filter(wanted::contains).toList();
        start(generated, "");
    }

    private void showPromptProblem(String message) {
        stage = Stage.PROMPT;
        problem = message;
        render();
    }

    private void revise() {
        String change = changeField.getText().trim();
        if (stage != Stage.REVIEW || change.isEmpty() || draft.isEmpty()) return;
        start(List.copyOf(draft.keySet()), change);
    }

    private void backToPrompt() {
        problem = null;
        stage = Stage.PROMPT;
        render();
        Scheduler.runLater(() -> App.window.requestFocus(promptField));
    }

    private void start(List<Part> parts, String change) {
        // The model has something better to do now.
        cancelIdeas();
        ModelSettings settings = App.instance.getModelSettings();
        // The model keeps to what's already in the form for anything it isn't writing, and to its own earlier reply.
        Map<Part, String> written = new EnumMap<>(Part.class);
        form.text().forEach((part, text) -> {
            if (!wanted.contains(part)) written.put(part, text);
        });
        // A cut off part is started over, unless a change was asked for, which needs the text it's changing.
        draft.forEach((part, text) -> {
            if (!unfinished.contains(part) || !change.isEmpty()) written.put(part, text);
        });

        ProfileWriter.Brief brief = new ProfileWriter.Brief(kind, promptField.getText(), length, parts, written, change,
                fitCompanion ? form.companion() : null, form.replyFormat());
        var messages = ProfileWriter.messages(brief);
        int maxTokens = settings.usesCloud() ? length.tokens() + CLOUD_THINKING_TOKENS
                : ProfileWriter.maxTokens(brief, messages, settings.contextSize.get());
        if (maxTokens < MIN_TOKENS) {
            problem = "That doesn't fit the model's context size. Shorten it, or raise the context size in Models.";
            if (draft.isEmpty()) stage = Stage.PROMPT;
            render();
            return;
        }

        writing = brief.parts();
        latest = "";
        thinking = false;
        problem = null;
        ranOut = false;
        followed = 0;
        stage = Stage.WRITING;
        int number = ++requestNumber;
        String grammar = settings.usesCloud() ? null : ProfileWriter.grammar(brief);
        request = ChatCompletion.write(messages, maxTokens, grammar, new ChatCompletion.Listener() {
            @Override
            public void onProgress(String content, String reasoning) {
                if (number != requestNumber) return;
                latest = content;
                thinking = !reasoning.isEmpty();
                if (!progressQueued.getAndSet(true)) Scheduler.runLater(GenerateDialog.this::showProgress);
            }

            @Override
            public void onComplete(String content, String reasoning, boolean cancelled) {
                Scheduler.runLater(() -> {
                    if (number == requestNumber) finish(content, cancelled, request != null && request.isTruncated());
                });
            }

            @Override
            public void onError(String message) {
                Scheduler.runLater(() -> {
                    if (number == requestNumber) fail(message);
                });
            }
        });
        render();
    }

    private void showProgress() {
        progressQueued.set(false);
        if (stage != Stage.WRITING || cards == null) return;
        statusText.setText(status());
        double offset = cards.getScrollOffsetY();
        // It follows the writing until they scroll somewhere else.
        boolean following = Math.abs(offset - followed) < 2;
        fillCards();
        if (following) {
            followed = Math.max(0, Math.min(activeBottom - cards.getHeight(), cards.getMaxScrollY()));
            cards.scrollTo(0, followed);
        } else {
            cards.scrollTo(0, Math.min(offset, cards.getMaxScrollY()));
        }
    }

    // Doesn't wait for the request to notice, which could take as long as the model takes to load.
    private void stop() {
        if (request == null) return;
        request.cancel();
        requestNumber++;
        finish(latest, true, false);
    }

    // Puts what came in into the draft. A part that was cut off never replaces a finished one.
    private void finish(String content, boolean stopped, boolean truncated) {
        Map<Part, String> reply = ProfileWriter.parse(content, writing, false);
        request = null;
        if (reply.isEmpty()) {
            if (!draft.isEmpty()) {
                if (!stopped) problem = "The reply couldn't be read, so the earlier text is kept.";
                stage = Stage.REVIEW;
            } else if (stopped) {
                stage = Stage.PROMPT;
            } else if (content.isBlank()) {
                problem = "The model didn't write anything.";
                stage = Stage.FAILED;
            } else {
                unreadable = content.strip();
                stage = Stage.UNREADABLE;
            }
            render();
            return;
        }

        Part cut = null;
        if (stopped || truncated) {
            for (Part part : reply.keySet()) cut = part;
        }
        for (Map.Entry<Part, String> entry : reply.entrySet()) {
            Part part = entry.getKey();
            boolean finished = draft.containsKey(part) && !unfinished.contains(part);
            if (part == cut && finished) continue;
            if (finished) rewritten.add(part);
            draft.put(part, entry.getValue());
            skipped.remove(part);
            if (part == cut) unfinished.add(part);
            else unfinished.remove(part);
        }
        ranOut = truncated;
        stage = Stage.REVIEW;
        // Rewriting one part leaves them where they were, a whole reply is read from the top.
        if (writing.size() == 1) redrawKeepingScroll();
        else render();
    }

    private void fail(String message) {
        request = null;
        problem = message;
        stage = draft.isEmpty() ? Stage.FAILED : Stage.REVIEW;
        render();
    }

    // Asked for by the last Generate and still not there in full.
    private List<Part> missing() {
        return generated.stream().filter(part -> !draft.containsKey(part) || unfinished.contains(part)).toList();
    }

    private String names(List<Part> parts) {
        List<String> names = parts.stream().map(part -> part.label(kind).toLowerCase(Locale.ROOT)).toList();
        if (names.size() == 1) return "the " + names.getFirst();
        return "the " + String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.getLast();
    }

    private void fill() {
        Map<Part, String> kept = new LinkedHashMap<>();
        draft.forEach((part, text) -> {
            if (skipped.contains(part) || text.isBlank()) return;
            if (part == Part.LOREBOOK && ProfileWriter.lore(text).isEmpty()) return;
            kept.put(part, text);
        });
        if (kept.isEmpty()) {
            problem = "There's nothing to fill in, every part is skipped.";
            redrawKeepingScroll();
            return;
        }
        modal.close();
        onFill.accept(kept);
    }

    // Closed by any route, so nothing keeps generating behind them.
    private void abandon() {
        cancelIdeas();
        requestNumber++;
        if (request != null) request.cancel();
        request = null;
    }

    // Small pieces

    private double label(ScrollContainer scroll, String text, double y) {
        TextOverlay label = muted(text);
        label.setPosition(0, y);
        scroll.addElement(label);
        return y + label.getHeight() + 6;
    }

    private static TextOverlay muted(String text) {
        TextOverlay overlay = new TextOverlay(text, 12f, Palette.muted());
        overlay.setTextColor(Palette.muted());
        return overlay;
    }

    private static TextFlowOverlay muted(String text, double width) {
        TextFlowOverlay overlay = new TextFlowOverlay(text, width, 12f, Palette.muted());
        overlay.setTextColor(Palette.muted());
        return overlay;
    }

    private static ButtonOverlay outlined(String text, double width) {
        ButtonOverlay button = Components.secondaryButton(text, 13f, width, BUTTON_HEIGHT);
        Paint clear = Color.TRANSPARENT;
        button.getStyling().setBackgroundColor(clear);
        button.getStyling().setBorderThickness(1f);
        button.getStyling().setBorderColor(Palette.border());
        return button;
    }

    // A choice that's either on or off, sized to its text.
    private static ButtonOverlay chip(String text, boolean on) {
        double width = new TextOverlay(text, 12f, Palette.text()).getWidth() + 28;
        ButtonOverlay button = Components.secondaryButton(text, 12f, width, 32);
        button.getStyling().setBackgroundColor(on ? Palette.tintStrong() : Color.TRANSPARENT);
        button.getStyling().setHoverColor(on ? Palette.tintStrong() : Palette.buttonHover());
        button.getStyling().setBorderThickness(1f);
        button.getStyling().setBorderColor(on ? Palette.accent() : Palette.border());
        button.getStyling().setCornerRadius(10f);
        return button;
    }

    // Left to right, wrapping. Returns the y under the last row.
    private static double flow(ScrollContainer scroll, List<ButtonOverlay> buttons, double y, double width) {
        double x = 0;
        for (ButtonOverlay button : buttons) {
            if (x > 0 && x + button.getWidth() > width) {
                x = 0;
                y += button.getHeight() + 8;
            }
            button.setPosition(x, y);
            scroll.addElement(button);
            x += button.getWidth() + 8;
        }
        return y + (buttons.isEmpty() ? 0 : buttons.getLast().getHeight() + 8);
    }

    // Against the right edge, in the order given.
    private void rightAligned(double width, double y, ButtonOverlay... buttons) {
        double x = PADDING + width;
        for (int i = buttons.length - 1; i >= 0; i--) {
            x -= buttons[i].getWidth();
            buttons[i].setPosition(x, y);
            panel.addElement(buttons[i]);
            x -= 10;
        }
    }
}
