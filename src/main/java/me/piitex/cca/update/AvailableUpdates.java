package me.piitex.cca.update;

import me.piitex.cca.App;
import me.piitex.cca.backend.local.BackendInstaller;
import me.piitex.cca.backend.local.BackendReleases;
import me.piitex.cca.backend.local.InstalledBackend;

import java.io.IOException;

/**
 * What the Updates screen has to offer, for the count on its button: a newer CCA, and a newer build of the installed
 * backend. Both are looked up when the main window opens, and the screen's own lookups keep the answers current.
 */
public final class AvailableUpdates {
    // Null until read, and if there's no backend on the computer.
    private static volatile InstalledBackend installed;

    private AvailableUpdates() {
    }

    public static boolean app() {
        AppReleases.Result latest = AppReleases.cachedResult();
        return latest != null && latest.isUpdate();
    }

    public static boolean backend() {
        BackendReleases.Result latest = BackendReleases.cachedResult();
        return latest != null && latest.updateFor(installed) != null;
    }

    public static int count() {
        return (app() ? 1 : 0) + (backend() ? 1 : 0);
    }

    // The Updates screen read the computer, so what's installed may not be what it was.
    public static void installedBackend(InstalledBackend backend) {
        installed = backend;
    }

    // Call once. changed is run, on other threads, whenever the count may be different.
    public static void watch(Runnable changed) {
        BackendInstaller installer = BackendInstaller.get();
        installer.addListener(() -> {
            if (installer.getStage() != BackendInstaller.Stage.DONE) return;
            installed = new InstalledBackend(installer.getOffer().variant().id(), installer.getOffer().build());
            changed.run();
        });
        // Apart, so a slow answer about one doesn't hold up the other.
        lookUp("app-update-check", () -> AppReleases.fetch(false), changed);
        lookUp("backend-update-check", () -> {
            installed = InstalledBackend.read(App.environment.getDataPath("backend"));
            if (installed != null) BackendReleases.fetch(false); // Nothing to update otherwise.
        }, changed);
    }

    private interface Lookup {
        void run() throws IOException, InterruptedException;
    }

    // Nobody asked for these, so a failure only goes in the log. The Updates screen says so when it's opened.
    private static void lookUp(String name, Lookup lookup, Runnable changed) {
        Thread.ofVirtual().name(name).start(() -> {
            try {
                lookup.run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException e) {
                App.logger.warn("Could not look for updates ({})", name, e);
                return;
            }
            changed.run();
        });
    }
}
