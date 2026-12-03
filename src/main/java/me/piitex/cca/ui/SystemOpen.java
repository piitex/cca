package me.piitex.cca.ui;

import me.piitex.cca.App;

import java.io.IOException;
import java.util.Locale;

// Hands a folder or web address to the OS. AWT's Desktop can't be used next to the engine's window.
public final class SystemOpen {

    private SystemOpen() {
    }

    public static void open(String target) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String opener = os.contains("mac") ? "open" : os.contains("win") ? "explorer" : "xdg-open";
        try {
            new ProcessBuilder(opener, target).start();
        } catch (IOException e) {
            App.logger.error("Could not open {}", target, e);
        }
    }
}
