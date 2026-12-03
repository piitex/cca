package me.piitex.cca.update;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * Asks GitHub what the latest release of CCA is. "Latest" leaves out drafts and pre-releases.
 * <p>
 * The files are picked by the end of their name, which the RenGL packager decides:
 * cca-1.0-windows-x64-setup.exe, cca-1.0-linux-x64.deb, cca-1.0-macos-arm64.tar.gz and so on.
 */
public final class AppReleases {
    private static final String LATEST_URL = "https://api.github.com/repos/piitex/cca/releases/latest";
    public static final String RELEASES_PAGE = "https://github.com/piitex/cca/releases";
    private static final Duration REUSE_FOR = Duration.ofMinutes(5);

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    // size is -1 and sha256 empty if GitHub didn't say.
    public record Asset(String name, String downloadUrl, long size, String sha256) {
    }

    // published is an ISO date, or empty. asset is null if the release has no file for this computer.
    public record Release(String version, String published, String notes, String page, Asset asset) {
    }

    // release is null if nothing has been released yet.
    public record Result(Release release, Instant checked) {
        public boolean isUpdate() {
            return release != null && !AppVersion.current().isEmpty() && AppVersion.isNewer(release.version(), AppVersion.current());
        }
    }

    // Read without a lock, a lookup holds the fetch lock for as long as GitHub takes to answer.
    private static volatile Result cached;
    private static final Object FETCH_LOCK = new Object();

    private AppReleases() {
    }

    // Null if nothing has been fetched yet.
    public static Result cachedResult() {
        return cached;
    }

    // Blocks on the network, so only call it from a background thread.
    public static Result fetch(boolean force) throws IOException, InterruptedException {
        synchronized (FETCH_LOCK) {
            Result last = cached;
            if (!force && last != null && Instant.now().isBefore(last.checked().plus(REUSE_FOR))) return last;

            HttpRequest request = HttpRequest.newBuilder(URI.create(LATEST_URL))
                    .header("Accept", "application/vnd.github+json")
                    .timeout(Duration.ofSeconds(20))
                    .GET()
                    .build();
            HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            Release release = null;
            if (response.statusCode() == 200) {
                release = parse(new JSONObject(response.body()), assetSuffix());
            } else if (response.statusCode() != 404) { // 404 is a repository with no releases.
                throw new IOException("GitHub API returned HTTP " + response.statusCode() + " for " + LATEST_URL);
            }
            Result fresh = new Result(release, Instant.now());
            cached = fresh;
            return fresh;
        }
    }

    static Release parse(JSONObject release, String suffix) {
        Asset found = null;
        JSONArray assets = release.optJSONArray("assets");
        if (assets != null && suffix != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                String name = asset.optString("name", "");
                // The name becomes a file on this computer, so one that could point somewhere else is skipped.
                if (!name.matches("[A-Za-z0-9._+-]+") || !name.endsWith(suffix)) continue;
                String digest = asset.optString("digest", "");
                found = new Asset(name, asset.optString("browser_download_url", ""), asset.optLong("size", -1),
                        digest.startsWith("sha256:") ? digest.substring("sha256:".length()) : "");
                break;
            }
        }
        String published = release.optString("published_at", "");
        return new Release(AppVersion.strip(release.optString("tag_name", "")),
                published.length() >= 10 ? published.substring(0, 10) : "",
                release.optString("body", ""),
                release.optString("html_url", RELEASES_PAGE),
                found);
    }

    // How the name of this computer's download ends, or null if none is built for it.
    static String assetSuffix() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String processor = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String arch = processor.equals("aarch64") || processor.equals("arm64") ? "arm64" : "x64";
        if (os.contains("win")) return "-windows-x64-setup.exe"; // Windows on ARM runs the x64 build too.
        if (os.contains("mac")) return "-macos-" + arch + ".tar.gz";
        if (!os.contains("linux")) return null;
        if (Files.exists(Path.of("/etc/debian_version"))) return "-linux-" + arch + ".deb";
        if (Files.exists(Path.of("/etc/redhat-release")) || Files.exists(Path.of("/etc/SuSE-release"))
                || Files.exists(Path.of("/usr/bin/zypper"))) {
            return "-linux-" + arch + ".rpm";
        }
        return null;
    }
}
