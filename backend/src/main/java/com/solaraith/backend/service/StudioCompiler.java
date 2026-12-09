package com.solaraith.backend.service;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;
import java.util.zip.*;

@Component
class StudioCompiler {
    record Result(JsonNode spec, JsonNode changed, JsonNode files, WebsitePreview preview, byte[] zip) {}
    private final ObjectMapper mapper;
    private final Path root;
    StudioCompiler(ObjectMapper mapper, @Value("${app.generation.website.tooling-root:}") String root) {
        this.mapper=mapper;
        this.root=Path.of(root);
    }

    JsonNode plan(ObjectNode input) throws IOException, InterruptedException {
        if (!root.isAbsolute() || !Files.isRegularFile(root.resolve("backend/studio/plan.mjs")))
            throw new IllegalArgumentException("Set SOLARAITH_WEBSITE_TOOLING_ROOT to the repository root.");
        Path dir=Files.createTempDirectory("solaraith-plan-");
        try {
            mapper.writeValue(dir.resolve("input.json").toFile(),input);
            Path output=dir.resolve("specification.json");
            var builder=new ProcessBuilder("node",root.resolve("backend/studio/plan.mjs").toString())
                .directory(dir.toFile()).redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
            var env=builder.environment();
            env.clear();
            env.put("PATH","/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin");
            env.put("HOME",dir.toString());
            env.put("TMPDIR",dir.toString());
            Process child=builder.start();
            try {
                if (!child.waitFor(30,TimeUnit.SECONDS)) {
                    child.destroyForcibly();
                    throw new IllegalArgumentException("Application planning timed out.");
                }
                if (child.exitValue()!=0) throw new IllegalArgumentException("Invalid spec: planning or validation failed.");
                return mapper.readTree(output.toFile());
            } finally {
                child.descendants().forEach(ProcessHandle::destroyForcibly);
                if (child.isAlive()) child.destroyForcibly();
            }
        } finally {
            try(var paths=Files.walk(dir)) {
                for(var path:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    Result compile(ObjectNode input, BiConsumer<String,String> progress) throws IOException, InterruptedException {
        if (!root.isAbsolute() || !Files.isRegularFile(root.resolve("backend/studio/build.mjs")))
            throw new IllegalArgumentException("Set SOLARAITH_WEBSITE_TOOLING_ROOT to the repository root.");
        Path dir=Files.createTempDirectory("solaraith-candidate-");
        try {
            mapper.writeValue(dir.resolve("input.json").toFile(),input);
            Path events=dir.resolve("events");
            var builder=new ProcessBuilder("node","--max-old-space-size=384",root.resolve("backend/studio/build.mjs").toString())
                .directory(dir.toFile()).redirectOutput(events.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
            var env=builder.environment();
            env.clear();
            env.put("PATH","/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin");
            env.put("HOME",dir.toString());
            env.put("TMPDIR",dir.toString());
            Process child=builder.start();
            try (var reader=Files.newBufferedReader(events)) {
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(120);
                boolean exited;
                String failure="Compiler exited without a result. Check Node and run npm ci.";
                do {
                    exited=child.waitFor(100,TimeUnit.MILLISECONDS);
                    if (System.nanoTime()>deadline) throw new IllegalArgumentException("Build timed out.");
                    String line;
                    while ((line=reader.readLine())!=null) {
                        JsonNode event=mapper.readTree(line);
                        if (event.has("error")) failure=event.get("error").asText();
                        else progress.accept(event.get("stage").asText(),event.path("log").asText(null));
                    }
                } while (!exited);
                if (child.exitValue()!=0) throw new IllegalArgumentException(failure);
            } finally {
                child.descendants().forEach(ProcessHandle::destroyForcibly);
                if (child.isAlive()) child.destroyForcibly();
            }
            var output=mapper.readTree(dir.resolve("result.json").toFile());
            progress.accept("Preview",null);
            var preview=WebsitePreview.fromBuild(dir.resolve("dist"));
            progress.accept("Preview","Read compiled JavaScript and CSS");
            progress.accept("Archive",null);
            byte[] zip=archive(output.get("files"));
            progress.accept("Archive","Verified every ZIP entry against source · "+zip.length+" bytes");
            return new Result(output.get("spec"),output.get("changed"),output.get("files"),preview,zip);
        } finally {
            try(var paths=Files.walk(dir)) {
                for(var path:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    static byte[] archive(JsonNode files) throws IOException {
        var bytes=new ByteArrayOutputStream();
        try (var zip=new ZipOutputStream(bytes)) {
            for(var entry:files.properties()) {
                if (!entry.getKey().matches("(?:src/)?[A-Za-z0-9_-]+\\.[a-z0-9]+") || !entry.getValue().isTextual())
                    throw new IllegalArgumentException("Invalid source entry.");
                var item=new ZipEntry(entry.getKey());
                item.setTime(0);
                zip.putNextEntry(item);
                zip.write(entry.getValue().textValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        int count=0;
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null) {
                if (!files.path(entry.getName()).asText().equals(new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)))
                    throw new IOException("Archive verification failed.");
                count++;
            }
        }
        if (count==0 || count!=files.size()) throw new IOException("Archive entry count mismatch.");
        return bytes.toByteArray();
    }
}
