package me.piitex.cca.ui.settings;

import me.piitex.cca.App;
import me.piitex.cca.backend.local.BackendInstaller;
import me.piitex.cca.backend.model.ModelLibrary;
import me.piitex.cca.ui.Components;
import me.piitex.cca.ui.SystemOpen;
import me.piitex.cca.update.AppReleases;
import me.piitex.cca.update.AppReleases.Release;
import me.piitex.cca.update.AppUpdater;
import me.piitex.cca.update.AppVersion;
import me.piitex.engine.input.Clipboard;
import me.piitex.engine.io.download.Download;
import me.piitex.engine.scheduler.Scheduler;
import me.piitex.engine.ui.Element;
import me.piitex.engine.ui.download.DownloadBarContainer;
import me.piitex.engine.ui.overlays.ButtonOverlay;
import me.piitex.engine.ui.overlays.FormattedTextOverlay;
import me.piitex.engine.ui.overlays.TextFlowOverlay;
import me.piitex.engine.ui.text.MarkdownFormatPreset;
import me.piitex.engine.ui.text.TextStyle;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import static me.piitex.cca.ui.settings.SettingsUi.CARD_PADDING;
import static me.piitex.cca.ui.settings.SettingsUi.CONTROL_HEIGHT;

/**
 * The App tab on the Updates screen: the version that's running, the latest release on GitHub and what's new in it.
 * The downloading and installing is AppUpdater's, which keeps going when this screen is closed.
 * <p>
 * GitHub is asked when CCA starts, for the count on the Updates button, and from here once that answer is a few
 * minutes old or when the button is pressed.
 */
final class AppTab {
    private static final double BUTTON_WIDTH = 150;
    private static final double CHECK_WIDTH = 160;
    private static final int NOTES_LIMIT = 4000;

    private final AppUpdater updater = AppUpdater.get();
    private final ScrollMemory scroll;
    private final Runnable redraw;
    private boolean closed;

    private boolean started;
    private boolean checking;
    private String actionError;
    private String checkError;
    private AppReleases.Result result = AppReleases.cachedResult();

    AppTab(ScrollMemory scroll, Runnable redraw) {
        this.scroll = scroll;
        this.redraw = redraw;
    }

    void close() {
        closed = true;
    }

    // The download started, moved on or finished.
    void updaterChanged() {
        redraw.run();
    }

    Element build(double width, double height) {
        if (!started) {
            started = true;
            checkReleases(false);
        }

        SettingsForm f = new SettingsForm(width, height, scroll);
        current(f);
        if (actionError != null) f.place(warn(actionError, f.width), 18);
        update(f);
        notes(f);
        return f.finish();
    }

    private void current(SettingsForm f) {
        ButtonOverlay check = Components.secondaryButton(checking ? "Checking..." : "Check for updates", 13f, CHECK_WIDTH, CONTROL_HEIGHT);
        check.setEnabled(!checking);
        check.onAction(() -> {
            checkReleases(true);
            redraw.run();
        });

        String version = AppVersion.current();
        f.section("This app");
        f.row(version.isEmpty() ? "CCA, version unknown" : "CCA " + version, status(), check);
        f.endCard();
        if (checkError != null) f.place(warn(checkError, f.width), 18);
    }

    private String status() {
        if (result == null) return checking ? "Asking GitHub for the latest release..." : "The latest release hasn't been looked up yet.";
        if (result.release() == null) return "Nothing has been released yet" + checkedAgo() + ".";
        if (result.isUpdate()) return "A newer version is available.";
        if (AppVersion.current().isEmpty()) return "The latest release is " + result.release().version() + ".";
        return "You have the latest version" + checkedAgo() + ".";
    }

    // The new version, and how far along getting it is.
    private void update(SettingsForm f) {
        AppUpdater.Stage stage = updater.getStage();
        // A download that's under way or done is shown even if GitHub can't be asked again.
        Release release = stage == AppUpdater.Stage.IDLE
                ? (result != null && result.isUpdate() ? result.release() : null)
                : updater.getRelease();
        if (release == null) return;

        switch (stage) {
            case IDLE -> offer(f, release);
            case DOWNLOADING -> {
                f.section("Downloading CCA " + release.version());
                for (Download download : updater.manager().getDownloads()) {
                    DownloadBarContainer bar = new DownloadBarContainer(download, f.width - 2 * CARD_PADDING);
                    bar.setManager(updater.manager());
                    f.custom(bar);
                }
                f.endCard();
            }
            case READY -> ready(f, release);
            case FAILED -> {
                ButtonOverlay dismiss = Components.secondaryButton("Dismiss", 13f, BUTTON_WIDTH, CONTROL_HEIGHT);
                dismiss.onAction(updater::dismiss);
                f.section("Update failed");
                f.row("Nothing was changed", updater.getMessage(), dismiss);
                f.endCard();
            }
        }
    }

    private void offer(SettingsForm f, Release release) {
        String published = release.published().isEmpty() ? "" : "Released " + release.published() + ". ";
        f.section("Update available");
        if (release.asset() == null) {
            f.row("CCA " + release.version(), published + "There's no download for this system, see the release page.", pageButton(release));
        } else {
            ButtonOverlay download = Components.accentButton("Download", 13f, BUTTON_WIDTH, CONTROL_HEIGHT);
            download.onAction(() -> {
                actionError = updater.start(release);
                redraw.run();
            });
            long size = release.asset().size();
            f.row("CCA " + release.version(), published + (size > 0 ? ModelLibrary.formatSize(size) + ". " : "")
                    + "Your characters, chats, models and settings are kept.", download);
        }
        f.endCard();
    }

    private void ready(SettingsForm f, Release release) {
        Path file = updater.getFile();
        f.section("CCA " + release.version() + " is downloaded");
        if (AppUpdater.installsItself()) {
            boolean backend = BackendInstaller.get().isBusy();
            ButtonOverlay install = Components.accentButton("Close and install", 13f, BUTTON_WIDTH, CONTROL_HEIGHT);
            install.setEnabled(!backend);
            install.onAction(() -> {
                actionError = updater.install();
                if (actionError != null) redraw.run();
            });
            f.row("Ready to install", backend ? "Wait for the backend install to finish first."
                    : "CCA closes and the installer opens. Any reply or download still running is stopped.", install);
        } else {
            ButtonOverlay show = Components.secondaryButton("Show folder", 13f, BUTTON_WIDTH, CONTROL_HEIGHT);
            show.onAction(() -> SystemOpen.open(file.getParent().toString()));
            f.row("Saved to your computer", file.toString(), show);

            String name = file.getFileName().toString();
            String command = name.endsWith(".deb") ? "sudo apt install \"" + file + "\""
                    : name.endsWith(".rpm") ? "sudo rpm -U \"" + file + "\""
                    : null;
            if (command == null) {
                f.row("To install", "Quit CCA, extract the download and replace your old copy of the app with the new one.", Components.transparent(0, 0));
            } else {
                ButtonOverlay copy = Components.secondaryButton("Copy command", 13f, BUTTON_WIDTH, CONTROL_HEIGHT);
                copy.onAction(() -> Clipboard.copy(command));
                f.row("To install", "Quit CCA and run this in a terminal: " + command, copy);
            }
        }
        f.endCard();
    }

    private void notes(SettingsForm f) {
        if (result == null || result.release() == null) return;
        Release release = result.release();
        String notes = shortened(release.notes());

        f.section("What's new in " + release.version());
        if (!notes.isEmpty()) f.custom(formatted(notes, f.width - 2 * CARD_PADDING));
        f.row("Release page", "The full notes and every download are on GitHub.", pageButton(release));
        f.endCard();
    }

    private static ButtonOverlay pageButton(Release release) {
        ButtonOverlay page = Components.secondaryButton("Open GitHub", 13f, BUTTON_WIDTH, CONTROL_HEIGHT);
        // The address comes from the network, so only a GitHub page is handed to the OS.
        String address = release.page().startsWith("https://github.com/") ? release.page() : AppReleases.RELEASES_PAGE;
        page.onAction(() -> SystemOpen.open(address));
        return page;
    }

    private static String shortened(String notes) {
        String text = notes.strip();
        if (text.length() <= NOTES_LIMIT) return text;
        int end = text.lastIndexOf('\n', NOTES_LIMIT);
        return text.substring(0, end > 0 ? end : NOTES_LIMIT).stripTrailing() + "\n\n...";
    }

    // The notes are Markdown. They're laid out at their full height, so the tab's own scroll moves them.
    private static FormattedTextOverlay formatted(String markdown, double width) {
        // No colors in the styles, so the text takes the theme's like the rest of the tab.
        MarkdownFormatPreset preset = new MarkdownFormatPreset();
        preset.setBodyStyle(TextStyle.of(12f));
        preset.setCodeStyle(TextStyle.of(11f));
        for (int level = 1; level <= 6; level++) {
            preset.setHeadingStyle(level, TextStyle.bold(level == 1 ? 16f : level == 2 ? 14f : 13f));
        }
        preset.setHeadingSpacingBefore(14f);
        preset.setParagraphSpacing(8f);

        FormattedTextOverlay body = new FormattedTextOverlay(width, 1, preset);
        body.setScrollbarVisible(false); // or the text would wrap narrower to leave room for one
        body.setSource(markdown);
        body.setHeight(Math.ceil(body.getHeight() + body.getMaxScrollY()));
        body.setVerticalScrollEnabled(false);
        return body;
    }

    private void checkReleases(boolean force) {
        checking = true;
        checkError = null;
        actionError = null;
        Thread.ofVirtual().name("app-releases").start(() -> {
            AppReleases.Result fetched = null;
            String failure = null;
            try {
                fetched = AppReleases.fetch(force);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException e) {
                App.logger.warn("Could not check for a new version of CCA", e);
                failure = e instanceof IOException && e.getMessage() != null && e.getMessage().contains("HTTP 403")
                        ? "GitHub is limiting how often releases can be looked up from this connection. Try again in a little while."
                        : "Couldn't reach GitHub to look for a new version. Check your connection and try again.";
            }
            AppReleases.Result found = fetched;
            String message = failure;
            Scheduler.runLater(() -> {
                if (closed) return;
                checking = false;
                checkError = message;
                if (found != null) result = found;
                redraw.run();
            });
        });
    }

    private static TextFlowOverlay warn(String text, double width) {
        TextFlowOverlay flow = new TextFlowOverlay(text, width, 13f, Components.WARN);
        flow.setTextColor(Components.WARN); // The constructor's color is replaced by the theme's.
        return flow;
    }

    // ", checked 3 minutes ago"
    private String checkedAgo() {
        long minutes = Duration.between(result.checked(), Instant.now()).toMinutes();
        if (minutes < 1) return ", checked just now";
        return ", checked " + minutes + (minutes == 1 ? " minute ago" : " minutes ago");
    }
}
