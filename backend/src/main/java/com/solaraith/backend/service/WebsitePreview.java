package com.solaraith.backend.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.exception.ResourceNotFoundException;

/** An inert, fixed-shape representation of the assets from the trusted Vite build. */
public record WebsitePreview(String script, String stylesheet) {
    static final String PATH = "preview/bundle.json";
    private static final int MAX_SCRIPT = 1_000_000;
    private static final int MAX_STYLE = 256_000;

    static WebsitePreview fromBuild(Path dist) throws IOException {
        try (var entries = Files.list(dist.resolve("assets"))) {
            var files = entries.sorted().toList();
            var scripts = files.stream().filter(path -> path.getFileName().toString().matches("[A-Za-z0-9_-]+\\.js")).toList();
            var styles = files.stream().filter(path -> path.getFileName().toString().matches("[A-Za-z0-9_-]+\\.css")).toList();
            if (files.size() != 2 || scripts.size() != 1 || styles.size() != 1) {
                throw new IllegalArgumentException("Website preview requires one bundled script and one stylesheet.");
            }
            return new WebsitePreview(asset(scripts.getFirst(), MAX_SCRIPT), asset(styles.getFirst(), MAX_STYLE));
        }
    }

    private static String asset(Path path, int limit) throws IOException {
        if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || Files.size(path) < 1 || Files.size(path) > limit) {
            throw new IllegalArgumentException("Compiled website asset is missing or exceeds the preview limit.");
        }
        return Base64.getEncoder().encodeToString(Files.readAllBytes(path));
    }

    String serialize(ObjectMapper mapper) {
        try {
            return mapper.writeValueAsString(this);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode the compiled website preview.");
        }
    }

    static WebsitePreview read(ObjectMapper mapper, String saved) {
        try {
            if (saved != null && saved.length() <= 1_675_000) {
                var preview = mapper.readValue(saved, WebsitePreview.class);
                if (preview != null && valid(preview.script, MAX_SCRIPT) && valid(preview.stylesheet, MAX_STYLE)) return preview;
            }
        } catch (JsonProcessingException | IllegalArgumentException ignored) {
            // Treat corrupt persisted contents as unavailable.
        }
        throw new ResourceNotFoundException("The compiled website preview is unavailable");
    }

    private static boolean valid(String value, int limit) {
        if (value == null || value.isEmpty() || value.length() > 4 * ((limit + 2) / 3)) return false;
        return Base64.getDecoder().decode(value).length <= limit;
    }
}
