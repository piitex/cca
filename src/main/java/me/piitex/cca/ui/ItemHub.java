package me.piitex.cca.ui;

import me.piitex.cca.App;
import me.piitex.cca.model.HubItem;
import me.piitex.cca.model.HubLayout;
import me.piitex.cca.model.HubLayout.Entry;
import me.piitex.cca.model.HubLayout.Folder;
import me.piitex.cca.theme.Palette;
import me.piitex.engine.Window;
import me.piitex.engine.scheduler.Scheduler;
import me.piitex.engine.ui.Element;
import me.piitex.engine.ui.color.Color;
import me.piitex.engine.ui.containers.Container;
import me.piitex.engine.ui.containers.ModalContainer;
import me.piitex.engine.ui.containers.ReorderableGrid;
import me.piitex.engine.ui.icons.Feather;
import me.piitex.engine.ui.layout.Layout;
import me.piitex.engine.ui.layout.VerticalLayout;
import me.piitex.engine.ui.menu.MenuItem;
import me.piitex.engine.ui.menu.PopupMenu;
import me.piitex.engine.ui.overlays.ButtonOverlay;
import me.piitex.engine.ui.overlays.TextFieldOverlay;
import me.piitex.engine.ui.overlays.TextOverlay;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

// The Characters and Users pages. A grid of cards and folder cards that can be dragged around.
// Dropping a card on a folder moves it in, dropping it on another card makes a new folder.
// What a card does when it's opened, edited, copied or deleted is up to the page, see CharacterHub and UserHub.
public abstract class ItemHub<T extends HubItem> {
    private final MainMenu owner;
    private final Window window = App.window;
    // Read again every time the hub is built, so a saved setting shows up on the next redraw.
    private CharacterCards.Look look = CharacterCards.Look.of(App.instance.getAppearance());

    private static final Color CARD_BORDER = CharacterCards.BORDER;
    // Seconds the folder popout takes to close.
    private static final float POPOUT_CLOSE_SECONDS = 0.22f;

    private final HubLayout<T> layout;

    // The folder open in the popout over the hub, null when there isn't one.
    private Folder popoutFolder;
    private ModalContainer popout;
    private Container popoutPanel;
    // Where the user dragged the popout to, kept while it's rebuilt. Null centers it.
    private double[] popoutAt;
    private ReorderableGrid topGrid;
    // The part under the toolbar, redrawn on its own while searching so the search box keeps the keyboard.
    private Container body;
    // Kept between redraws along with what's typed in it. Made on first use.
    private TextFieldOverlay search;
    private String query = "";
    // Where each folder's card is on the hub, the popout shrinks back into it.
    private final Map<Folder, Container> folderCards = new HashMap<>();

    protected ItemHub(MainMenu owner, List<T> loaded, HubLayout.Keys keys) {
        this.owner = owner;
        this.layout = new HubLayout<>(loaded, App.instance.getAppConfig().layoutStorage(), keys);
    }

    // "Character" or "User", for the buttons and messages.
    protected abstract String noun();

    // Clicking a card.
    protected abstract void open(T item);

    // True when opening a card starts a chat, otherwise it's the same as editing it.
    protected boolean opensChat() {
        return false;
    }

    protected abstract void edit(T item);

    protected abstract void create();

    // Opens the creator filled in from the item, it saves as a new one.
    protected abstract void duplicateItem(T item);

    // Only the characters can be written out as cards for now.
    protected boolean canExport() {
        return false;
    }

    protected void exportItem(T item) {
    }

    // Deletes it from disk. The hub takes it off the page.
    protected abstract void erase(T item) throws IOException;

    protected abstract String deleteWarning();

    protected abstract String emptyHint();

    public void add(T item) {
        layout.add(item);
        clearSearch(); // It might not match and would seem to be missing.
    }

    public void addBeside(T original, T item) {
        layout.addBeside(original, item);
        clearSearch();
    }

    // How many there are, in folders or not.
    int count() {
        int count = 0;
        for (Entry<T> entry : layout.topLevel()) {
            count += entry.isFolder() ? layout.members(entry.folder()).size() : 1;
        }
        return count;
    }

    // The button for a new (Character or User), centered at the bottom where it's hard to miss. Returns its top, or
    // bottom when there's nothing yet since the empty page has its own button in the middle.
    double addCreateButton(Container content, double width, double bottom) {
        if (layout.isEmpty()) return bottom;
        double buttonWidth = 220, buttonHeight = 46;
        ButtonOverlay newItem = Components.accentButton("+ New " + noun(), 15f, buttonWidth, buttonHeight);
        newItem.setPosition((width - buttonWidth) / 2.0, bottom - buttonHeight);
        newItem.onAction(this::create);
        content.addElement(newItem);
        return bottom - buttonHeight;
    }

    // The toolbar between left and right: search, sort and new folder. Returns its bottom.
    double addToolbar(Container content, double left, double right, double y) {
        double height = Components.TOOLBAR_HEIGHT, gap = 8;
        Container folder = Components.toolButton(Feather.FOLDER_PLUS, "New folder", () -> promptFolderName("New folder", "", "Create", name -> {
            layout.createFolder(name);
            owner.renderContent();
        }));
        folder.setPosition(right - height, y);
        content.addElement(folder);
        right -= height + gap;

        // Only the order they were dragged into can be undone, so it's greyed out while they're by name.
        boolean sorted = layout.topLevelIsByName();
        Container sort = Components.toolButton(Feather.ALIGN_LEFT, sorted ? "Sorted by name" : "Sort A-Z", () -> {
            layout.resetTopOrder();
            owner.renderContent();
        });
        sort.setDisabled(sorted);
        sort.setPosition(right - height, y);
        content.addElement(sort);
        right -= height + gap;

        // Left out when the window is too narrow for it to be any use.
        double searchWidth = Math.min(220, right - left - 16);
        if (searchWidth >= 100) {
            TextFieldOverlay field = searchField();
            field.setWidth(searchWidth);
            field.setPosition(right - searchWidth, y);
            content.addElement(field);
        }
        return y + height;
    }

    private TextFieldOverlay searchField() {
        if (search != null) return search;
        search = new TextFieldOverlay(220, Components.TOOLBAR_HEIGHT);
        search.setPlaceholder("Search");
        search.getStyling().setCornerRadius(Components.TOOLBAR_RADIUS);
        search.onTextChanged(text -> {
            query = text.strip();
            refreshBody();
        });
        search.setKeyFilter((key, mods) -> {
            if (key != GLFW.GLFW_KEY_ESCAPE || search.getText().isEmpty()) return false;
            clearSearch();
            refreshBody();
            return true;
        });
        return search;
    }

    private void clearSearch() {
        query = "";
        if (search != null) search.setText("");
    }

    Element build(double width, double height) {
        look = CharacterCards.Look.of(App.instance.getAppearance());
        folderCards.clear();
        topGrid = null;
        if (layout.isEmpty()) {
            body = null;
            return buildEmptyState(width, height);
        }
        body = Components.transparent(width, height);
        fillBody();
        return body;
    }

    private void refreshBody() {
        if (body == null) return;
        Components.clear(body);
        fillBody();
    }

    // The grid of everything, or of what matches the search.
    private void fillBody() {
        boolean searching = !query.isEmpty();
        List<Entry<T>> shown = searching ? matches() : layout.topLevel();
        folderCards.clear();
        topGrid = null;
        if (shown.isEmpty()) {
            body.addElement(Components.emptyState(body.getWidth(), body.getHeight(), Feather.SEARCH,
                    "No matches", "No " + noun().toLowerCase() + " or folder has that in its name."));
            return;
        }

        ReorderableGrid grid = new ReorderableGrid(body.getWidth(), body.getHeight(), look.width(), look.height(), look.gap());

        Map<Container, Entry<T>> byCard = new HashMap<>();
        List<Container> cards = new ArrayList<>();
        for (Entry<T> entry : shown) {
            Container card = entry.isFolder() ? folderCard(entry.folder()) : card(entry.item());
            if (entry.isFolder()) folderCards.put(entry.folder(), card);
            card.setContextMenu(entry.isFolder() ? folderMenu(entry.folder()) : itemMenu(entry.item()));
            byCard.put(card, entry);
            cards.add(card);
        }
        grid.setItems(cards);

        grid.onItemClick(card -> {
            Entry<T> entry = byCard.get(card);
            if (entry.isFolder()) {
                openPopout(entry.folder());
            } else {
                open(entry.item());
            }
        });
        grid.onLift((card, lifted) -> card.getStyling().setBorderColor(lifted ? Palette.accent() : CARD_BORDER));

        // Search results aren't an order to rearrange, a dragged card goes back.
        if (searching) {
            grid.onReorder(order -> Scheduler.runLater(this::refreshBody));
            body.addElement(grid);
            return;
        }
        topGrid = grid;

        // Only cards can be dropped onto something, not folders.
        grid.setDropTargets((dragged, target) -> !byCard.get(dragged).isFolder() && dragged != target);
        grid.onTargetHighlight((card, on) -> {
            card.getStyling().setBorderColor(on ? Palette.accent() : CARD_BORDER);
            card.getStyling().setBorderThickness(on ? 2.5f : Components.theme().getBorderThickness());
        });
        grid.onDropOnto((dragged, target) -> {
            T item = byCard.get(dragged).item();
            Entry<T> onto = byCard.get(target);
            if (onto.isFolder()) {
                layout.move(item, onto.folder());
                owner.renderContent();
                return;
            }
            // Put the cards back while the name is asked for, nothing is grouped unless they confirm.
            owner.renderContent();
            promptFolderName("New folder", "New folder", "Create", name -> {
                layout.group(onto.item(), item, name);
                owner.renderContent();
            });
        });

        grid.onReorder(order -> {
            boolean wasCustom = !layout.topLevelIsByName();
            layout.setTopOrder(order.stream().map(byCard::get).toList());
            // The sort button turns on once the order is custom, so redraw to show it.
            if (wasCustom != !layout.topLevelIsByName()) Scheduler.runLater(owner::renderContent);
        });
        body.addElement(grid);
    }

    // Folders with the search in their name, and matching items whether or not they're in a folder.
    private List<Entry<T>> matches() {
        String wanted = query.toLowerCase(Locale.ROOT);
        List<Entry<T>> found = new ArrayList<>();
        for (Entry<T> entry : layout.topLevel()) {
            if (!entry.isFolder()) {
                if (matches(entry.item(), wanted)) found.add(entry);
                continue;
            }
            if (entry.folder().getName().toLowerCase(Locale.ROOT).contains(wanted)) found.add(entry);
            for (T member : layout.members(entry.folder())) {
                if (matches(member, wanted)) found.add(new Entry<>(member, null));
            }
        }
        return found;
    }

    private boolean matches(T item, String wanted) {
        return item.getId().toLowerCase(Locale.ROOT).contains(wanted) || item.getDisplayName().toLowerCase(Locale.ROOT).contains(wanted);
    }

    private Element buildEmptyState(double width, double height) {
        VerticalLayout box = new VerticalLayout(width, height);
        box.setAlignment(Layout.Alignment.CENTER);
        box.setSpacing(14f);
        Components.clearStyle(box);

        box.addElement(Components.gradientBadge(64, Feather.USERS, 28));
        box.addElement(new TextOverlay("No " + noun().toLowerCase() + "s yet", 16f, Palette.text()));
        box.addElement(new TextOverlay(emptyHint(), 13f, Palette.muted()));

        ButtonOverlay create = Components.accentButton("Create " + noun(), 15f, 200, 46);
        create.onAction(this::create);
        box.addElement(create);
        return box;
    }

    // Folder popout

    // Called after every redraw. Rebuilds the popout over the hub so it shows any changes, or closes it
    // if the hub isn't showing anymore.
    void updatePopout(boolean hubVisible) {
        if (popoutFolder != null && hubVisible && layout.folders().contains(popoutFolder)) {
            showPopout(false);
        } else {
            closePopout(false);
        }
    }

    private void openPopout(Folder folder) {
        popoutFolder = folder;
        showPopout(true);
    }

    // Fades out when the user closes it, the hub going away or a rebuild closes it right away.
    private void closePopout(boolean animate) {
        popoutFolder = null;
        popoutAt = null;
        ModalContainer old = popout;
        popout = null;
        if (old == null) return;
        if (animate) old.close();
        else old.closeImmediately();
    }

    // A folder's cards in a see through panel over the hub, not the tabs. Dragging a card out of the panel and
    // letting go over the hub takes it out of the folder. Clicking outside, Done or Escape closes it.
    private void showPopout(boolean animate) {
        Folder folder = popoutFolder;
        ModalContainer old = popout;
        popout = null; // So closing the old one isn't taken as the user closing the popout.
        if (old != null) {
            popoutAt = new double[]{popoutPanel.getX(), popoutPanel.getY()};
            old.closeImmediately();
        }

        List<T> members = layout.members(folder);
        double pad = 24, headerHeight = 50;
        // The popout sits over the content, the tabs stay usable.
        double[] area = owner.contentBounds();
        double windowWidth = area[2], windowHeight = area[3];

        int maxColumns = (int) Math.max(2, Math.min(App.instance.getAppearance().popoutColumns.get(), (windowWidth - 2 * pad - 96 + look.gap()) / (look.width() + look.gap())));
        int columns = Math.max(2, Math.min(maxColumns, members.size()));
        double gridWidth = columns * look.width() + (columns - 1) * look.gap();
        int rows = Math.max(1, (members.size() + columns - 1) / columns);
        double fullHeight = rows * (look.height() + look.gap()) - look.gap();
        double gridHeight = members.isEmpty() ? 150 : Math.min(fullHeight, Math.max(look.height(), windowHeight - 2 * pad - headerHeight - 96));

        double panelWidth = gridWidth + 2 * pad;
        Container panel = new Container(panelWidth, pad + headerHeight + gridHeight + pad);
        Components.fill(panel, Palette.panel(App.instance.getAppearance().popoutOpacity.get().floatValue()));
        panel.getStyling().setBorderColor(Palette.border());
        panel.getStyling().setBorderThickness(1f);
        panel.getStyling().setCornerRadius(20f);
        // Can be dragged by anything that isn't a card or a button.
        panel.setDraggable(true);
        popoutPanel = panel;

        ModalContainer modal = new ModalContainer(panel);
        modal.setBackdropColor(new Color(0f, 0f, 0f, 0.22f));
        if (!animate) modal.setFadeSeconds(0f);
        modal.setCloseAnimation(closeAnimation(folder));
        modal.onClose(() -> {
            if (popout == modal) {
                popout = null;
                popoutFolder = null;
            }
        });

        boolean sorted = layout.membersAreByName(folder);
        double buttonsWidth = 80 + 8 + (sorted ? 0 : 100 + 8);
        TextOverlay title = Components.fitText(folder.getName(), 20f, Palette.text(), panelWidth - 2 * pad - buttonsWidth - 12);
        title.setPosition(pad, pad);
        panel.addElement(title);

        ButtonOverlay done = Components.accentButton("Done", 13f, 80, 34);
        done.setPosition(panelWidth - pad - 80, pad - 2);
        done.onAction(() -> closePopout(true));
        panel.addElement(done);

        if (!sorted) {
            ButtonOverlay sort = Components.textButton("Sort A-Z", 100, 34);
            sort.setPosition(panelWidth - pad - 80 - 8 - 100, pad - 2);
            sort.onAction(() -> {
                layout.resetMembersOrder(folder);
                owner.renderContent();
            });
            panel.addElement(sort);
        }

        if (members.isEmpty()) {
            TextOverlay empty = new TextOverlay("This folder is empty", 16f, Palette.text());
            empty.setPosition((panelWidth - empty.getWidth()) / 2.0, pad + headerHeight + (gridHeight - empty.getHeight()) / 2.0);
            panel.addElement(empty);
        } else {
            ReorderableGrid grid = buildPopoutGrid(modal, panel, folder, members, gridWidth, gridHeight);
            grid.setPosition(pad, pad + headerHeight);
            panel.addElement(grid);
        }

        popout = modal;
        modal.setArea(area[0], area[1], area[2], area[3]);
        modal.show(window);
        if (popoutAt != null) panel.moveTo(popoutAt[0], popoutAt[1]);
    }

    // What plays when the popout is closed, picked in the settings.
    private ModalContainer.CloseAnimation closeAnimation(Folder folder) {
        return switch (App.instance.getAppearance().popoutClose.get()) {
            case "none" -> null;
            case "fade" -> ModalContainer.CloseAnimation.fade(POPOUT_CLOSE_SECONDS);
            default -> (modal, onFinished) -> {
                // Asked when it closes, the card may have moved since the popout opened.
                Container card = folderCards.get(folder);
                if (card == null) {
                    ModalContainer.CloseAnimation.fade(POPOUT_CLOSE_SECONDS).play(modal, onFinished);
                    return;
                }
                double x = card.getAbsoluteX() + card.getWidth() / 2, y = card.getAbsoluteY() + card.getHeight() / 2;
                float endScale = (float) Math.min(0.5, card.getWidth() / modal.getContent().getWidth());
                ModalContainer.CloseAnimation.shrink(POPOUT_CLOSE_SECONDS, x, y, endScale).play(modal, onFinished);
            };
        };
    }

    private ReorderableGrid buildPopoutGrid(ModalContainer modal, Container panel, Folder folder, List<T> members, double gridWidth, double gridHeight) {
        ReorderableGrid grid = new ReorderableGrid(gridWidth, gridHeight, look.width(), look.height(), look.gap());
        // Leaving the panel takes a card out, not leaving the grid. The header is part of the popout.
        grid.setDropBounds(panel);

        Map<Container, T> byCard = new HashMap<>();
        List<Container> cards = new ArrayList<>();
        for (T item : members) {
            Container card = card(item);
            card.setContextMenu(itemMenu(item));
            byCard.put(card, item);
            cards.add(card);
        }
        grid.setItems(cards);
        grid.onItemClick(card -> {
            T item = byCard.get(card);
            closePopout(true);
            open(item);
        });

        // The grid clips cards at its edge, so once the pointer leaves the panel the card is swapped for
        // a copy on the modal that follows the pointer over the hub.
        Container[] held = new Container[1];
        Container[] ghost = new Container[1];
        double[] center = new double[2];
        grid.onLift((card, lifted) -> {
            held[0] = lifted ? card : null;
            card.getStyling().setBorderColor(lifted ? Palette.accent() : CARD_BORDER);
        });
        grid.onFollow((card, x, y) -> {
            center[0] = x + look.width() / 2;
            center[1] = y + look.height() / 2;
            if (ghost[0] != null) ghost[0].setPosition(x, y);
        });
        grid.onOutsideChanged(out -> {
            Container card = held[0];
            if (card == null) return;
            if (out) {
                ghost[0] = card(byCard.get(card));
                ghost[0].getStyling().setBorderColor(Palette.accent());
                ghost[0].setPosition(center[0] - look.width() / 2, center[1] - look.height() / 2);
                modal.addElement(ghost[0]);
                card.setEnabled(false);
            } else {
                if (ghost[0] != null) modal.removeElement(ghost[0]);
                ghost[0] = null;
                card.setEnabled(true);
            }
        });
        grid.onDropOutside(card -> moveOutOfFolder(byCard.get(card), center[0], center[1]));

        grid.onReorder(order -> {
            boolean wasCustom = !layout.membersAreByName(folder);
            layout.setMembersOrder(folder, order.stream().map(byCard::get).toList());
            if (wasCustom != !layout.membersAreByName(folder)) Scheduler.runLater(owner::renderContent);
        });
        return grid;
    }

    // Dropped over the hub grid it goes in that slot, anywhere else it goes next to its folder.
    private void moveOutOfFolder(T item, double x, double y) {
        int slot = topGrid != null && topGrid.contains(x, y) ? topGrid.slotIndexAt(x, y) : -1;
        layout.move(item, null);
        if (slot >= 0) {
            List<Entry<T>> order = new ArrayList<>(layout.topLevel());
            Entry<T> mine = order.stream().filter(e -> !e.isFolder() && e.item() == item).findFirst().orElse(null);
            if (mine != null) {
                order.remove(mine);
                order.add(Math.min(slot, order.size()), mine);
                layout.setTopOrder(order);
            }
        }
        owner.renderContent();
    }

    // Right click menus

    private PopupMenu itemMenu(T item) {
        Folder current = layout.folderOf(item);

        List<MenuItem> move = new ArrayList<>();
        for (Folder folder : layout.folders()) {
            MenuItem entry = Components.menuItem(folder.getName(), Feather.FOLDER, () -> {
                layout.move(item, folder);
                owner.renderContent();
            });
            entry.setEnabled(folder != current);
            move.add(entry);
        }
        if (!move.isEmpty()) move.add(MenuItem.separator());
        move.add(Components.menuItem("New folder...", Feather.FOLDER_PLUS, () -> promptFolderName("New folder", "", "Create", name -> {
            layout.move(item, layout.createFolder(name));
            owner.renderContent();
        })));

        PopupMenu menu = Components.popupMenu();
        menu.add(Components.menuItem("Edit", Feather.EDIT, () -> edit(item)));
        menu.add(Components.menuItem("Duplicate", Feather.COPY, () -> duplicateItem(item)));
        if (canExport()) menu.add(Components.menuItem("Export as card...", Feather.DOWNLOAD, () -> exportItem(item)));
        menu.addSeparator();
        MenuItem moveMenu = MenuItem.submenu("Move to folder", move.toArray(new MenuItem[0]));
        moveMenu.setIcon(Feather.FOLDER);
        menu.add(moveMenu);
        if (current != null) {
            menu.add(Components.menuItem("Remove from folder", Feather.X, () -> {
                layout.move(item, null);
                owner.renderContent();
            }));
        }
        menu.addSeparator();
        menu.add(Components.deleteItem("Delete", () -> confirmDelete(item)));
        return menu;
    }

    private PopupMenu folderMenu(Folder folder) {
        PopupMenu menu = Components.popupMenu();
        menu.add(Components.menuItem("Open", Feather.FOLDER, () -> openPopout(folder)));
        menu.add(Components.menuItem("Rename...", Feather.EDIT, () -> renameFolder(folder)));
        menu.addSeparator();
        menu.add(Components.deleteItem("Delete folder", () -> deleteFolder(folder)));
        return menu;
    }

    private void renameFolder(Folder folder) {
        promptFolderName("Rename folder", folder.getName(), "Rename", name -> {
            layout.renameFolder(folder, name);
            owner.renderContent();
        });
    }

    // Only removes the folder, the cards go back to the top level.
    private void deleteFolder(Folder folder) {
        layout.deleteFolder(folder);
        owner.renderContent();
    }

    private void promptFolderName(String title, String initial, String confirmLabel, Consumer<String> onConfirm) {
        Folder open = suspendPopout();
        Components.promptText(title, "Folder name", initial, confirmLabel, 40, false, name -> {
            popoutFolder = open;
            onConfirm.accept(name);
        }, () -> Scheduler.runLater(() -> reopenPopout(open)));
    }

    // Deleting can't be undone, so always ask first.
    private void confirmDelete(T item) {
        Folder open = suspendPopout();
        Components.confirmDelete("Delete " + item.getDisplayName() + "?", deleteWarning(),
                () -> delete(item, open), () -> Scheduler.runLater(() -> reopenPopout(open)));
    }

    private void delete(T item, Folder open) {
        try {
            erase(item);
            layout.remove(item);
        } catch (IOException e) {
            App.logger.error("Could not delete {} '{}'", noun().toLowerCase(), item.getId(), e);
        }
        // The redraw brings the popout back with the card gone.
        popoutFolder = open;
        owner.renderContent();
    }

    // Only one dialog can be open, so showing one closes the folder popout. This remembers the folder and where
    // it was dragged to. Confirming sets popoutFolder back before redrawing, canceling calls reopenPopout.
    private Folder suspendPopout() {
        Folder open = popoutFolder;
        if (open != null) popoutAt = new double[]{popoutPanel.getX(), popoutPanel.getY()};
        return open;
    }

    private void reopenPopout(Folder folder) {
        if (folder == null || popoutFolder != null || !layout.folders().contains(folder)) return;
        popoutFolder = folder;
        showPopout(false);
    }

    private Container card(T item) {
        CharacterCards.Button copy = new CharacterCards.Button(Feather.COPY, "Duplicate " + noun().toLowerCase(), () -> duplicateItem(item));
        CharacterCards.Button edit = new CharacterCards.Button(Feather.EDIT, "Edit " + noun().toLowerCase(), () -> edit(item));
        if (!opensChat()) {
            return CharacterCards.character(look, CharacterCards.Face.of(item),
                    new CharacterCards.Button(Feather.EDIT, "Edit", () -> edit(item)), List.of(copy));
        }
        return CharacterCards.character(look, CharacterCards.Face.of(item),
                new CharacterCards.Button(Feather.MESSAGE_CIRCLE, "Chat", () -> open(item)), List.of(edit, copy));
    }

    private Container folderCard(Folder folder) {
        return CharacterCards.folder(look, folder.getName(), layout.members(folder).stream().map(CharacterCards.Face::of).toList(),
                new CharacterCards.Button(Feather.FOLDER, "Open", () -> openPopout(folder)),
                List.of(new CharacterCards.Button(Feather.EDIT, "Rename folder", () -> renameFolder(folder))));
    }
}
