package me.piitex.cca.ui.chat;

import me.piitex.cca.ui.Components;
import me.piitex.engine.ui.icons.Feather;
import me.piitex.engine.ui.image.IconAsset;
import me.piitex.engine.ui.menu.MenuItem;
import me.piitex.engine.ui.menu.PopupMenu;
import me.piitex.engine.utils.Platform;

// The right click menu on a message. Same actions as the button row so the two never get out of sync.
final class MessageActionMenu {

    private MessageActionMenu() {
    }

    // Null when there's nothing to offer, like a reply that's still generating.
    static PopupMenu build(MessageActions actions) {
        PopupMenu menu = Components.popupMenu();

        if (actions.editing() != null) {
            MenuItem save = Components.menuItem("Save", Feather.CHECK, actions.editing().save());
            save.setShortcut(Platform.getCurrent() == Platform.MACOS ? "Cmd+Enter" : "Ctrl+Enter");
            menu.add(save);
            MenuItem cancel = Components.menuItem("Cancel", Feather.X, actions.editing().cancel());
            cancel.setShortcut("Esc");
            menu.add(cancel);
            return menu;
        }

        MessageActions.Variants variants = actions.shownVariants();
        if (variants != null) {
            MenuItem previous = Components.menuItem("Previous response", Feather.CHEVRON_LEFT, variants.previous());
            previous.setShortcut(ChatShortcuts.PREVIOUS.label());
            previous.setEnabled(variants.index() > 0);
            menu.add(previous);
            MenuItem next = Components.menuItem("Next response", Feather.CHEVRON_RIGHT, variants.next());
            next.setShortcut(ChatShortcuts.NEXT.label());
            next.setEnabled(variants.index() < variants.count() - 1);
            menu.add(next);
            menu.addSeparator();
        }

        if (actions.copy() != null) menu.add(item("Copy", Feather.COPY, actions.copy(), null));
        if (actions.edit() != null) menu.add(item("Edit", Feather.EDIT, () -> actions.edit().accept(-1), actions.newest() ? ChatShortcuts.EDIT : null));
        if (actions.regenerate() != null) menu.add(item("Regenerate", Feather.REFRESH_CW, actions.regenerate(), ChatShortcuts.REGENERATE));
        if (actions.undo() != null) menu.add(item("Undo and edit prompt", Feather.ROTATE_CCW, actions.undo(), ChatShortcuts.UNDO));
        if (actions.branch() != null) menu.add(item("Branch into new chat", Feather.GIT_BRANCH, actions.branch(), null));
        if (actions.editCharacter() != null) menu.add(item("Edit character", Feather.USER, actions.editCharacter(), null));
        if (actions.delete() != null) {
            menu.addSeparator();
            MenuItem delete = Components.deleteItem("Delete", actions.delete());
            if (actions.newest()) delete.setShortcut(ChatShortcuts.DELETE.label());
            menu.add(delete);
        }

        return menu.getItems().isEmpty() ? null : menu;
    }

    private static MenuItem item(String text, IconAsset icon, Runnable action, ChatShortcuts shortcut) {
        MenuItem item = Components.menuItem(text, icon, action);
        if (shortcut != null) item.setShortcut(shortcut.label());
        return item;
    }
}
