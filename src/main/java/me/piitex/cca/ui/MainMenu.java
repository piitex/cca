package me.piitex.cca.ui;

import me.piitex.cca.App;
import me.piitex.cca.background.Backgrounds;
import me.piitex.cca.config.AppConfig;
import me.piitex.cca.model.Character;
import me.piitex.cca.model.User;
import me.piitex.cca.theme.Palette;
import me.piitex.cca.ui.chat.ChatMenu;
import me.piitex.cca.ui.creator.CharacterCreatorMenu;
import me.piitex.cca.ui.creator.CreatorMenu;
import me.piitex.cca.ui.creator.UserCreatorMenu;
import me.piitex.cca.ui.settings.ModelsMenu;
import me.piitex.cca.ui.settings.SettingsMenu;
import me.piitex.cca.ui.settings.UpdatesMenu;
import me.piitex.cca.update.AvailableUpdates;
import me.piitex.engine.Window;
import me.piitex.engine.WindowStyle;
import me.piitex.engine.scheduler.Scheduler;
import me.piitex.engine.ui.CursorMode;
import me.piitex.engine.ui.Element;
import me.piitex.engine.ui.color.Color;
import me.piitex.engine.ui.containers.Container;
import me.piitex.engine.ui.icons.Feather;
import me.piitex.engine.ui.image.IconAsset;
import me.piitex.engine.ui.layout.StackLayout;
import me.piitex.engine.ui.overlays.ButtonOverlay;
import me.piitex.engine.ui.overlays.IconOverlay;
import me.piitex.engine.ui.overlays.SeparatorOverlay;
import me.piitex.engine.ui.overlays.TextOverlay;
import me.piitex.engine.ui.theme.Theme;
import me.piitex.engine.ui.theme.ThemeManager;

import java.util.LinkedHashMap;
import java.util.Map;

// The main window: the tabs along the top and whatever section is open under them.
public class MainMenu {
    private final Window window = App.window;
    private final AppConfig appConfig = App.instance.getAppConfig();
    private final Theme theme = ThemeManager.getCurrent();

    private static final double TOP_BAR_HEIGHT = 56;
    private static final double TOP_BAR_INSET = 20;
    private static final double TAB_HEIGHT = 36;
    private static final double TAB_PADDING = 14;
    private static final double TAB_ICON = 16;
    private static final double TAB_GAP = 4;
    private static final float TAB_RADIUS = 8f;
    private static final double PADDING = 28;
    // The space above and below the hubs' new button.
    private static final double CREATE_INSET = 16;
    // The count of updates on their button, red whatever the theme so it reads as a notification.
    private static final double COUNT_SIZE = 16;
    private static final double COUNT_INSET = 2;
    private static final Color COUNT_COLOR = new Color(0.93f, 0.23f, 0.21f, 1f);

    private enum Section {CHARACTERS, USERS, MODELS, UPDATES, SETTINGS}

    private record NavItem(Section section, IconAsset icon, String label) {
    }

    // The label is null on the tabs that are only an icon.
    private record NavTab(Container tab, IconOverlay icon, TextOverlay label) {
    }

    // From the left, with their names.
    private static final NavItem[] NAV_ITEMS = {
            new NavItem(Section.CHARACTERS, Feather.USERS, "Characters"),
            new NavItem(Section.USERS, Feather.USER, "Users"),
            new NavItem(Section.MODELS, Feather.CPU, "Models"),
    };

    // At the far right, just their icons. Listed from the edge inwards.
    private static final NavItem[] NAV_ICONS = {
            new NavItem(Section.SETTINGS, Feather.SETTINGS, "Settings"),
            new NavItem(Section.UPDATES, Feather.REFRESH_CW, "Updates"),
    };

    private final Map<Section, NavTab> navTabs = new LinkedHashMap<>();
    private final CharacterHub hub = new CharacterHub(this);
    private final UserHub userHub = new UserHub(this);
    private Section activeSection = Section.CHARACTERS;

    // The chat, a creator, models or settings. Null shows the section's own page (the hub).
    private ContentMenu openMenu;
    // The chat waiting behind a character editor that was opened from it. It isn't closed, so saving or going back
    // returns to it as it was left.
    private ChatMenu chatBehind;

    private Container root;
    private Container topBar;
    private Container content;

    private int windowWidth;
    private int windowHeight;
    // The count the top bar was last drawn with.
    private int shownUpdates;

    public MainMenu() {
        createMenu();
        AvailableUpdates.watch(() -> Scheduler.runLater(this::refreshUpdateCount));
    }

    private void createMenu() {
        window.setStyle(WindowStyle.STANDARD);

        // Settings > Background, new installs get the constellation.
        Backgrounds.apply(window, App.instance.getAppearance());

        windowWidth = appConfig.getWidth();
        windowHeight = appConfig.getHeight();
        // The lock and setup screens are smaller and open wherever the OS put them, so the bigger window would run off the screen.
        boolean resized = window.getWindowOptions().getWidth() != windowWidth || window.getWindowOptions().getHeight() != windowHeight;
        window.setSize(windowWidth, windowHeight);
        if (resized) window.center();

        root = Components.transparent(windowWidth, windowHeight);
        window.addContainer(root);

        topBar = new Container(windowWidth, TOP_BAR_HEIGHT);
        styleTopBar();
        root.addElement(topBar);

        content = Components.transparent(windowWidth, Math.max(0, windowHeight - TOP_BAR_HEIGHT));
        content.setPosition(0, TOP_BAR_HEIGHT);
        root.addElement(content);

        renderTopBar();
        renderContent();

        window.onResize(this::onWindowResize);
        window.onClose(() -> {
            appConfig.setWidth(windowWidth);
            appConfig.setHeight(windowHeight);
        });

        root.fadeIn(0.5f);
    }

    // Slightly see through so the background shows a little, otherwise the bar looks dead next to the content.
    private void styleTopBar() {
        Components.fill(topBar, Palette.panel(0.92f));
        topBar.getStyling().setBorderThickness(0f);
        topBar.getStyling().setCornerRadius(0f);
    }

    // Repaints everything after a theme change. Nothing is recreated so an open chat or half filled creator keeps its state.
    public void refreshTheme() {
        styleTopBar();
        renderTopBar();
        renderContent();
    }

    // Everything is positioned by hand so a new window size has to be handed down.
    private void onWindowResize(int width, int height) {
        windowWidth = width;
        windowHeight = height;

        root.setWidth(width);
        root.setHeight(height);
        topBar.setWidth(width);
        content.setWidth(width);
        content.setHeight(Math.max(0, height - TOP_BAR_HEIGHT));

        renderTopBar();
        renderContent();
    }

    private void renderTopBar() {
        Components.clear(topBar);
        navTabs.clear();

        double width = topBar.getWidth();
        double badgeSize = 30;
        double tabY = (TOP_BAR_HEIGHT - TAB_HEIGHT) / 2.0;

        StackLayout badge = Components.gradientBadge(badgeSize, Feather.MESSAGE_CIRCLE, 15);
        badge.setPosition(TOP_BAR_INSET, (TOP_BAR_HEIGHT - badgeSize) / 2.0);
        topBar.addElement(badge);

        TextOverlay wordmark = new TextOverlay("CCA", 16f, Palette.text());
        wordmark.setPosition(TOP_BAR_INSET + badgeSize + 9, (TOP_BAR_HEIGHT - wordmark.getHeight()) / 2.0);
        topBar.addElement(wordmark);

        double x = TOP_BAR_INSET + badgeSize + 9 + wordmark.getWidth() + 24;
        for (NavItem item : NAV_ITEMS) {
            NavTab tab = buildNavTab(item, true);
            tab.tab().setPosition(x, tabY);
            topBar.addElement(tab.tab());
            navTabs.put(item.section(), tab);
            x += tab.tab().getWidth() + TAB_GAP;
        }

        shownUpdates = AvailableUpdates.count();
        double right = width - TOP_BAR_INSET;
        for (NavItem item : NAV_ICONS) {
            NavTab tab = buildNavTab(item, false);
            if (item.section() == Section.UPDATES && shownUpdates > 0) addUpdateCount(tab.tab(), shownUpdates);
            right -= tab.tab().getWidth();
            tab.tab().setPosition(right, tabY);
            topBar.addElement(tab.tab());
            navTabs.put(item.section(), tab);
            right -= TAB_GAP;
        }

        SeparatorOverlay line = new SeparatorOverlay(width);
        line.setLineColor(Palette.border());
        line.setPosition(0, TOP_BAR_HEIGHT - line.getHeight());
        topBar.addElement(line);

        highlightActiveNav();
    }

    // Positioned by hand so the width follows the name.
    private NavTab buildNavTab(NavItem item, boolean named) {
        TextOverlay label = named ? new TextOverlay(item.label(), 13f, Palette.muted()) : null;
        double width = named ? TAB_PADDING + TAB_ICON + 8 + label.getWidth() + TAB_PADDING : TAB_HEIGHT;

        Container tab = new Container(width, TAB_HEIGHT);
        tab.getStyling().setBorderThickness(0f);
        tab.getStyling().setCornerRadius(TAB_RADIUS);
        // The colors are set in highlightActiveNav.
        tab.getStyling().setBackgroundColor(Color.TRANSPARENT);
        tab.setCursorMode(CursorMode.POINTER);
        tab.onMouseClick(event -> showSection(item.section()));

        IconOverlay icon = new IconOverlay(item.icon(), TAB_ICON, TAB_ICON);
        icon.setPosition(named ? TAB_PADDING : (width - TAB_ICON) / 2.0, (TAB_HEIGHT - TAB_ICON) / 2.0);
        icon.setCursorMode(CursorMode.POINTER);
        icon.onMouseClick(event -> showSection(item.section()));
        tab.addElement(icon);

        if (named) {
            label.setPosition(TAB_PADDING + TAB_ICON + 8, (TAB_HEIGHT - label.getHeight()) / 2.0);
            label.setCursorMode(CursorMode.POINTER);
            label.onMouseClick(event -> showSection(item.section()));
            tab.addElement(label);
        } else {
            tab.setTooltip(item.label());
        }
        return new NavTab(tab, icon, label);
    }

    // A red circle with the number over the top left of the icon.
    private void addUpdateCount(Container tab, int updates) {
        String tooltip = updates == 1 ? "1 update available" : updates + " updates available";
        tab.setTooltip(tooltip);

        Container circle = new Container(COUNT_SIZE, COUNT_SIZE);
        Components.fill(circle, COUNT_COLOR);
        circle.getStyling().setHoverColor(COUNT_COLOR);
        circle.getStyling().setBorderThickness(0f);
        circle.getStyling().setCornerRadius((float) (COUNT_SIZE / 2));
        circle.setPosition(COUNT_INSET, COUNT_INSET);
        circle.setTooltip(tooltip);
        circle.setCursorMode(CursorMode.POINTER);
        circle.onMouseClick(event -> showSection(Section.UPDATES));

        TextOverlay number = new TextOverlay(String.valueOf(updates), 11f, Color.WHITE);
        number.setTextColor(Color.WHITE); // The constructor's color is replaced by the theme's.
        number.setPosition((COUNT_SIZE - number.getWidth()) / 2.0, (COUNT_SIZE - number.getHeight()) / 2.0);
        number.setCursorMode(CursorMode.POINTER);
        number.onMouseClick(event -> showSection(Section.UPDATES));
        circle.addElement(number);
        tab.addElement(circle);
    }

    // The top bar is only redrawn when the number has changed.
    private void refreshUpdateCount() {
        if (AvailableUpdates.count() != shownUpdates) renderTopBar();
    }

    private void highlightActiveNav() {
        for (Map.Entry<Section, NavTab> entry : navTabs.entrySet()) {
            boolean active = entry.getKey() == activeSection;
            NavTab tab = entry.getValue();
            tab.tab().getStyling().setBackgroundColor(active ? Palette.tint() : Color.TRANSPARENT);
            tab.tab().getStyling().setHoverColor(active ? Palette.tintStrong() : Palette.buttonHover());
            tab.icon().setTint(active ? Palette.accentColor() : Palette.mutedColor());
            if (tab.label() != null) tab.label().setTextColor(active ? Palette.accent() : Palette.muted());
        }
    }

    private void showSection(Section section) {
        // Clicking Characters or Users while a chat or an editor is open goes back to the hub.
        boolean hubSection = section == Section.CHARACTERS || section == Section.USERS;
        if (section == activeSection && !(hubSection && openMenu != null)) return;
        dropMenu();
        activeSection = section;
        if (section == Section.MODELS) openMenu = new ModelsMenu(this);
        if (section == Section.UPDATES) openMenu = new UpdatesMenu(this);
        if (section == Section.SETTINGS) openMenu = new SettingsMenu(this);
        highlightActiveNav();
        renderContent();
    }

    private void open(Section section, ContentMenu menu) {
        dropMenu();
        activeSection = section;
        openMenu = menu;
        highlightActiveNav();
        renderContent();
    }

    private void dropMenu() {
        if (openMenu != null) openMenu.close();
        openMenu = null;
        if (chatBehind != null) chatBehind.close();
        chatBehind = null;
    }

    // Back out of the chat or creator to the section's own page. An editor opened from a chat goes back to the chat.
    public void closeMenu() {
        if (chatBehind != null) {
            returnToChat();
            return;
        }
        dropMenu();
        renderContent();
    }

    // The character editor on top of the open chat. The character can be any member of a group chat.
    public void editCharacterFromChat(Character character) {
        if (!(openMenu instanceof ChatMenu chat)) return;
        chat.suspend();
        chatBehind = chat;
        openMenu = new CharacterCreatorMenu(this, character);
        renderContent();
    }

    private void returnToChat() {
        openMenu.close();
        openMenu = chatBehind;
        chatBehind = null;
        ((ChatMenu) openMenu).resume();
        renderContent();
    }

    // Where the content area is in the window, x, y, width and height. The folder popout covers just this part.
    double[] contentBounds() {
        return new double[]{content.getAbsoluteX(), content.getAbsoluteY(), content.getWidth(), content.getHeight()};
    }

    // Everything in the content area is rebuilt from scratch. Menus call this when they change.
    public void renderContent() {
        // The Updates screen redraws after its own lookups, which can change the number on its button.
        refreshUpdateCount();
        Components.clear(content);

        double contentWidth = content.getWidth();
        String title = openMenu != null ? openMenu.getTitle() : switch (activeSection) {
            case CHARACTERS -> "Characters";
            case USERS -> "Users";
            case MODELS -> "Models";
            case UPDATES -> "Updates";
            case SETTINGS -> "Settings";
        };

        ItemHub<?> shownHub = openMenu != null ? null : switch (activeSection) {
            case CHARACTERS -> hub;
            case USERS -> userHub;
            default -> null;
        };

        // These pages have no header, the lit nav button already says where this is and their panel gets the room.
        boolean headerless = openMenu instanceof SettingsMenu || openMenu instanceof ModelsMenu || openMenu instanceof UpdatesMenu;
        double bodyY = headerless ? PADDING : addHeader(title, shownHub, contentWidth);

        // The cards stop above the button so it never covers them.
        double bodyBottom = content.getHeight() - PADDING;
        if (shownHub != null) {
            double bottom = content.getHeight() - CREATE_INSET;
            double top = shownHub.addCreateButton(content, contentWidth, bottom);
            if (top < bottom) bodyBottom = top - CREATE_INSET;
        }

        double bodyWidth = Math.max(0, contentWidth - 2 * PADDING);
        double bodyHeight = Math.max(0, bodyBottom - bodyY);

        Element body;
        if (openMenu != null) {
            body = openMenu.render(bodyWidth, bodyHeight);
        } else if (shownHub != null) {
            body = shownHub.build(bodyWidth, bodyHeight);
        } else {
            body = Components.emptyState(bodyWidth, bodyHeight, Feather.SLIDERS, title + " isn't built yet", "Check back in a future update.");
        }
        body.setPosition(PADDING, bodyY);
        content.addElement(body);

        // The folder popouts sit over their hub so they're rebuilt with it.
        hub.updatePopout(activeSection == Section.CHARACTERS && openMenu == null);
        userHub.updatePopout(activeSection == Section.USERS && openMenu == null);
    }

    // The title row and what sits beside it. Returns where the body starts.
    private double addHeader(String title, ItemHub<?> shownHub, double contentWidth) {
        double headerY = PADDING;
        TextOverlay titleText = new TextOverlay(title, 24f, Palette.text());
        titleText.setPosition(PADDING, headerY);
        content.addElement(titleText);
        double headerBottom = headerY + titleText.getHeight();

        // The hubs have a count by the title and their toolbar beside it, with no line under them, and the button for a
        // new one at the bottom.
        if (shownHub != null) {
            TextOverlay count = new TextOverlay(String.valueOf(shownHub.count()), 14f, Palette.muted());
            double countX = PADDING + titleText.getWidth() + 10;
            count.setPosition(countX, headerY + (titleText.getHeight() - count.getHeight()) / 2.0 + 2);
            content.addElement(count);

            double toolbarY = headerY + (titleText.getHeight() - Components.TOOLBAR_HEIGHT) / 2.0;
            double toolbarBottom = shownHub.addToolbar(content, countX + count.getWidth(), contentWidth - PADDING, toolbarY);
            return Math.max(headerBottom, toolbarBottom) + 20;
        }

        double buttonY = headerY - 4;
        if (openMenu instanceof ChatMenu || openMenu instanceof CreatorMenu) {
            ButtonOverlay back = Components.textButton("< Back", 90, 36);
            back.setPosition(contentWidth - PADDING - 90, buttonY);
            back.onAction(this::closeMenu);
            content.addElement(back);
            headerBottom = Math.max(headerBottom, buttonY + 36);
            if (openMenu instanceof ChatMenu chat) {
                ButtonOverlay edit = Components.secondaryButton("Edit Character", 13f, 130, 36);
                edit.setPosition(contentWidth - PADDING - 90 - 10 - 130, buttonY);
                edit.onAction(() -> editCharacterFromChat(chat.getCharacter()));
                content.addElement(edit);
            }
        }

        double dividerY = headerBottom + 20;
        SeparatorOverlay divider = new SeparatorOverlay(Math.max(0, contentWidth - 2 * PADDING));
        divider.setLineColor(Palette.border());
        divider.setPosition(PADDING, dividerY);
        content.addElement(divider);
        return dividerY + divider.getHeight() + 20;
    }

    void openChat(Character character) {
        App.logger.info("Opening chat for '{}'", character.getId());
        open(Section.CHARACTERS, new ChatMenu(this, character));
    }

    void openCreateCharacter() {
        open(Section.CHARACTERS, new CharacterCreatorMenu(this));
    }

    void editCharacter(Character character) {
        open(Section.CHARACTERS, new CharacterCreatorMenu(this, character));
    }

    void duplicateCharacter(Character original) {
        open(Section.CHARACTERS, CharacterCreatorMenu.duplicating(this, original));
    }

    // The original is set when this came from Duplicate, so the new card goes next to it.
    public void onCharacterCreated(Character character, Character original) {
        App.logger.info("Created character '{}'", character.getId());
        if (original != null) hub.addBeside(original, character);
        else hub.add(character);
        backToCharacters();
    }

    // The edited character is the same object the hub already has, so just go back.
    public void onCharacterEdited(Character character) {
        if (chatBehind != null) returnToChat();
        else backToCharacters();
    }

    // showSection does nothing when already on that page, so it has to be redrawn here.
    private void backToCharacters() {
        dropMenu();
        if (activeSection == Section.CHARACTERS) renderContent();
        else showSection(Section.CHARACTERS);
    }

    void openCreateUser() {
        open(Section.USERS, new UserCreatorMenu(this));
    }

    void editUser(User user) {
        open(Section.USERS, new UserCreatorMenu(this, user));
    }

    void duplicateUser(User original) {
        open(Section.USERS, UserCreatorMenu.duplicating(this, original));
    }

    public void onUserCreated(User user, User original) {
        App.logger.info("Created user '{}'", user.getId());
        if (original != null) userHub.addBeside(original, user);
        else userHub.add(user);
        backToUsers();
    }

    // The edited user is the same object the hub already has, so just go back.
    public void onUserEdited(User user) {
        backToUsers();
    }

    private void backToUsers() {
        dropMenu();
        if (activeSection == Section.USERS) renderContent();
        else showSection(Section.USERS);
    }
}
