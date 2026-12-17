package com.solaraith.backend.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.UUID;

/** Opt-in capture for one disposable local workflow. Never writes to application logs. */
final class InteractiveRejectionCapture {
    private static final int MAX_BYTES = 32 * 1024;
    private static final int MAX_FILES = 4;
    private static final String PREFIX = "solaraith.interactive.capture-";

    private InteractiveRejectionCapture() {}

    static void record(UUID workflow, AiService.ArtifactResult result) {
        if (workflow == null || result.inference() == null || !"ollama".equals(result.inference().provider())
                || !workflow.toString().equals(System.getProperty(PREFIX + "workflow"))) return;
        String directory = System.getProperty(PREFIX + "directory");
        if (directory == null || directory.isBlank() || result.content() == null) return;
        try {
            save(Path.of(directory),result.content());
        } catch (IOException | IllegalArgumentException | UnsupportedOperationException | SecurityException ignored) {
            // A refused or unavailable capture destination must not change the generation outcome.
        }
    }

    static void save(Path directory, String response) throws IOException {
        if (!directory.isAbsolute() || response.length() > MAX_BYTES) return;
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_BYTES) return;
        var attributes = Files.readAttributes(directory,PosixFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        var owner = directory.getFileSystem().getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
        if (!attributes.isDirectory() || !attributes.owner().equals(owner)
                || !attributes.permissions().equals(PosixFilePermissions.fromString("rwx------"))) return;
        for (int slot = 1; slot <= MAX_FILES; slot++) {
            Path destination = directory.resolve("rejected-" + slot + ".txt");
            try (var channel = Files.newByteChannel(destination,Set.of(StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE),PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                return;
            } catch (FileAlreadyExistsException ignored) {
                // Keep the original capture and try the next bounded slot.
            }
        }
    }
}
