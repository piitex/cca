package me.piitex.cca.update;

import me.piitex.cca.App;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.util.Properties;

/**
 * Which version of CCA is running, and how two version numbers compare.
 * <p>
 * Start with -Dcca.version=0.9 to pretend to be an older version, which is how the updater is tried out.
 */
public final class AppVersion {
    private static final String CURRENT = read();

    private AppVersion() {
    }

    // Empty if it couldn't be read, which shouldn't happen in a built app.
    public static String current() {
        return CURRENT;
    }

    private static String read() {
        String forced = System.getProperty("cca.version");
        if (forced != null) return strip(forced);
        try (InputStream in = AppVersion.class.getResourceAsStream("/version.properties")) {
            if (in == null) return "";
            Properties properties = new Properties();
            properties.load(in);
            String version = properties.getProperty("version", "").strip();
            return version.startsWith("$") ? "" : strip(version); // Unfilled if an IDE copied the file as it is.
        } catch (IOException e) {
            App.logger.warn("Could not read the app's version", e);
            return "";
        }
    }

    // "1.2" from a tag like "v1.2".
    public static String strip(String tag) {
        String version = tag.strip();
        return version.startsWith("v") || version.startsWith("V") ? version.substring(1) : version;
    }

    public static boolean isNewer(String candidate, String than) {
        return compare(candidate, than) > 0;
    }

    // 1.10 is after 1.9, 1.0 is the same as 1.0.0, and 1.1-beta comes before 1.1.
    static int compare(String first, String second) {
        String[] a = strip(first).split("-", 2);
        String[] b = strip(second).split("-", 2);
        String[] left = a[0].split("\\.");
        String[] right = b[0].split("\\.");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int result = number(left, i).compareTo(number(right, i));
            if (result != 0) return result;
        }
        if (a.length != b.length) return a.length > b.length ? -1 : 1;
        return a.length == 2 ? a[1].compareToIgnoreCase(b[1]) : 0;
    }

    private static BigInteger number(String[] parts, int index) {
        if (index >= parts.length || !parts[index].matches("\\d+")) return BigInteger.ZERO;
        return new BigInteger(parts[index]);
    }
}
