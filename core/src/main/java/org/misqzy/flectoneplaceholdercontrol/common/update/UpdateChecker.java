package org.misqzy.flectoneplaceholdercontrol.common.update;

import org.misqzy.flectoneplaceholdercontrol.common.config.migration.VersionComparator;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Checks a GitHub repository's tags for a newer version than the currently
 * running plugin build, using SnakeYAML (already a core dependency) to parse
 * the JSON tag list without adding an extra JSON library.
 */
public final class UpdateChecker {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int MAX_RESPONSE_BYTES = 256 * 1024;

    private UpdateChecker() {}

    public static Optional<String> latestVersionIfNewer(String owner, String repo, String currentVersion, Logger logger) {
        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()) {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.github.com/repos/" + owner + "/" + repo + "/tags?per_page=100"))
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "FlectonePlaceholderControl/" + (currentVersion != null ? currentVersion : "unknown"))
                    .timeout(TIMEOUT)
                    .GET()
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                try (InputStream ignored = response.body()) {
                    logFine(logger, "Update check: GitHub returned HTTP " + response.statusCode(), null);
                }
                return Optional.empty();
            }

            String body;
            try (InputStream in = response.body()) {
                body = readBoundedUtf8(in, MAX_RESPONSE_BYTES);
            }
            String latest = highestTag(body);
            if (latest != null && VersionComparator.compare(latest, currentVersion) > 0) {
                return Optional.of(latest);
            }
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logFine(logger, "Update check interrupted", e);
            return Optional.empty();
        } catch (Exception e) {
            logFine(logger, "Update check failed", e);
            return Optional.empty();
        }
    }

    private static String readBoundedUtf8(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
        byte[] buf = new byte[4096];
        int total = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("Update response exceeded " + maxBytes + " bytes");
            }
            out.write(buf, 0, n);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static void logFine(Logger logger, String message, Throwable t) {
        if (logger == null) return;
        if (t != null) logger.log(Level.FINE, message, t);
        else logger.log(Level.FINE, message);
    }

    static String highestTag(String tagsJson) {
        if (tagsJson == null || tagsJson.isBlank()) return null;
        LoaderOptions opts = new LoaderOptions();
        opts.setCodePointLimit(MAX_RESPONSE_BYTES);
        opts.setMaxAliasesForCollections(10);
        opts.setNestingDepthLimit(16);
        Object parsed = new Yaml(new SafeConstructor(opts)).load(tagsJson);
        if (!(parsed instanceof List<?> tags)) return null;

        String highest = null;
        for (Object entry : tags) {
            if (!(entry instanceof Map<?, ?> tag)) continue;
            Object name = tag.get("name");
            if (!(name instanceof String tagName) || tagName.isBlank()) continue;

            String trimmed = tagName.trim();
            if (!VersionComparator.isVersionLike(trimmed)) continue;
            String version = (trimmed.startsWith("v") || trimmed.startsWith("V")) ? trimmed.substring(1) : trimmed;
            // Skip pre-release tags so production servers only receive stable update notices.
            if (version.indexOf('-') >= 0) continue;
            if (highest == null || VersionComparator.compare(version, highest) > 0) {
                highest = version;
            }
        }
        return highest;
    }
}
