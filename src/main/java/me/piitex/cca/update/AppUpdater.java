package me.piitex.cca.update;

import me.piitex.cca.App;
import me.piitex.cca.backend.model.ModelLibrary;
import me.piitex.cca.update.AppReleases.Asset;
import me.piitex.cca.update.AppReleases.Release;
import me.piitex.engine.io.download.Download;
import me.piitex.engine.io.download.DownloadListener;
import me.piitex.engine.io.download.DownloadManager;
import me.piitex.engine.io.download.DownloadState;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

/**
 * Downloads a new version of CCA. Lives for the whole run, like BackendInstaller, so a download keeps going while
 * the user is somewhere else.
 * <p>
 * On Windows the download is the setup program: CCA starts it and closes, so the files it replaces aren't in use.
 * The user's data is in a folder of its own that the setup doesn't touch. On Linux and macOS installing needs
 * administrator rights or replacing the running app, so the file goes in the Downloads folder for the user to install.
 * <p>
 * A file is only kept if it matches the SHA-256 GitHub reports for it.
 */
public final class AppUpdater {
    private static final AppUpdater INSTANCE = new AppUpdater();

    public enum Stage {IDLE, DOWNLOADING, READY, FAILED}

    private final DownloadManager manager = new DownloadManager(1);
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private volatile Stage stage = Stage.IDLE;
    private volatile Release release;
    private volatile Path file;
    private volatile String message = "";
    private final Object lock = new Object();

    private AppUpdater() {
    }

    public static AppUpdater get() {
        return INSTANCE;
    }

    public static boolean installsItself() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("win");
    }

    public DownloadManager manager() {
        return manager;
    }

    public Stage getStage() {
        return stage;
    }

    // What's being downloaded, or was the last time. Null before the first.
    public Release getRelease() {
        return release;
    }

    // Where the download goes. Only complete once the stage is READY.
    public Path getFile() {
        return file;
    }

    // Why it failed, empty otherwise.
    public String getMessage() {
        return message;
    }

    // Called from whatever thread changed something. Move to the render thread before touching the UI.
    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    // Returns why it couldn't start, or null once it's going.
    public String start(Release chosen) {
        Asset asset = chosen.asset();
        if (asset == null) return "This release has no download for this computer.";
        if (asset.sha256().isEmpty()) return "GitHub didn't give a checksum for this file, so it can't be checked. Download it from the release page instead.";

        Path target;
        synchronized (lock) {
            if (stage == Stage.DOWNLOADING) return "The update is already downloading.";
            try {
                Path folder = downloadFolder();
                Files.createDirectories(folder);
                target = folder.resolve(asset.name());
                Files.deleteIfExists(target);
                long free = Files.getFileStore(folder).getUsableSpace();
                if (asset.size() > free) {
                    return "Not enough free space. This needs " + ModelLibrary.formatSize(asset.size()) + " and the drive has " + ModelLibrary.formatSize(free) + " free.";
                }
            } catch (IOException e) {
                App.logger.error("Could not prepare the update download", e);
                return "Couldn't prepare the download: " + e.getMessage();
            }
            manager.clearFinished();
            release = chosen;
            file = target;
            message = "";
            stage = Stage.DOWNLOADING;
        }

        Download download = new Download(URI.create(asset.downloadUrl()), target);
        download.setDisplayName("CCA " + chosen.version());
        if (asset.size() > 0) download.setExpectedSize(asset.size());
        download.setExpectedSha256(asset.sha256());
        download.addListener(new DownloadListener() {
            @Override
            public void onStateChanged(Download d, DownloadState state) {
                if (state == DownloadState.CANCELLED) finish(Stage.IDLE, "");
                else notifyListeners();
            }

            @Override
            public void onComplete(Download d) {
                App.logger.info("Downloaded the update to {}", d.getTarget());
                finish(Stage.READY, "");
            }

            @Override
            public void onFailed(Download d, Throwable error) {
                App.logger.error("Could not download the update", error);
                finish(Stage.FAILED, "The download failed: " + error.getMessage());
            }
        });
        App.logger.info("Downloading CCA {}", chosen.version());
        manager.add(download);
        notifyListeners();
        return null;
    }

    // Windows only. Starts the setup program and closes CCA. Returns why it couldn't, or null if the app is closing.
    public String install() {
        Path setup = file;
        if (!installsItself() || stage != Stage.READY || setup == null) return "There's no update ready to install.";
        if (!Files.isRegularFile(setup)) {
            finish(Stage.IDLE, "");
            return "The downloaded installer is gone. Download it again.";
        }
        try {
            // Not started from the install folder, which would keep it in use.
            new ProcessBuilder(setup.toString())
                    .directory(setup.getParent().toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException e) {
            App.logger.error("Could not start the installer", e);
            return "Couldn't start the installer: " + e.getMessage();
        }
        App.logger.info("Closing to install CCA {}", release.version());
        App.window.close();
        return null;
    }

    // Back to nothing downloaded, after a failure has been read.
    public void dismiss() {
        synchronized (lock) {
            if (stage != Stage.FAILED) return;
            stage = Stage.IDLE;
            message = "";
        }
        manager.clearFinished();
        notifyListeners();
    }

    // Installers that have done their job. Called at startup, when nothing is being downloaded.
    public static void removeOldInstallers() {
        Path folder = App.environment.getDataPath("app-update");
        if (AppVersion.current().isEmpty() || !Files.isDirectory(folder)) return;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path old : files.toList()) {
                String[] parts = old.getFileName().toString().split("-"); // cca-1.1-windows-x64-setup.exe
                if (parts.length > 1 && AppVersion.isNewer(parts[1], AppVersion.current())) continue;
                Files.delete(old);
            }
        } catch (IOException e) {
            App.logger.warn("Could not clear out old installers", e); // Tried again next time.
        }
    }

    private static Path downloadFolder() {
        if (installsItself()) return App.environment.getDataPath("app-update");
        Path downloads = Path.of(System.getProperty("user.home"), "Downloads");
        return Files.isDirectory(downloads) ? downloads : App.environment.getDataPath("app-update");
    }

    private void finish(Stage result, String reason) {
        synchronized (lock) {
            stage = result;
            message = reason;
        }
        notifyListeners();
    }

    private void notifyListeners() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                App.logger.error("An update listener threw an exception!", e);
            }
        }
    }
}
