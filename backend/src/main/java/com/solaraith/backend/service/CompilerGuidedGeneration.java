package com.solaraith.backend.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.ToolProvider;

final class CompilerGuidedGeneration {
    private static final Pattern FORBIDDEN_FRAGMENT = Pattern.compile(
            "(?im)^\\s*(?:import|package|export|class|interface)\\b|\\b(?:TODO|FIXME|UnsupportedOperationException|NotImplementedError)\\b");
    private static final Pattern EMPTY_RESULT = Pattern.compile(
            "(?s)^(?:return\\s+(?:null|true|false|0|\\[\\]|List\\.of\\(\\))\\s*;?|return\\s*;?)$");

    record Attempt(int attempt, AiService.ArtifactResult generation, String diagnostic) {}

    private CompilerGuidedGeneration() {}

    static String generate(AiService ai, GenerationCapability capability, String path, String prompt,
            Function<String, String> assemble, Consumer<String> validate, Consumer<Attempt> observe) {
        String feedback = "";
        for (int attempt = 1; attempt <= 2; attempt++) {
            var generated = ai.generateArtifact(prompt + feedback, null, path, capability);
            try {
                if (Set.of("length", "max_tokens").contains(generated.finishReason() == null ? "" : generated.finishReason())) {
                    throw new IllegalArgumentException("Generation reached its output limit.");
                }
                String source = assemble.apply(fragment(generated.content()));
                validate.accept(source);
                observe.accept(new Attempt(attempt, generated, null));
                return source;
            } catch (IllegalArgumentException failure) {
                String reason = WorkflowArtifactCheckpoint.sanitizeReason(failure.getMessage());
                observe.accept(new Attempt(attempt, generated, reason));
                feedback = "\nPrevious attempt rejected: " + reason + ". Return only the corrected body.\n";
            }
        }
        throw new IllegalStateException("Implementation unit failed its two validation attempts.");
    }

    static String react(Map<String, List<String>> imports, String body) {
        if (!body.matches("(?s).*\\breturn\\s*\\(?\\s*<[A-Za-z].*")) {
            throw new IllegalArgumentException("Render the project-specific JSX from the component body.");
        }
        return reactModule(imports, body, "");
    }

    static String reviewedReact(List<String> hooks, String body) {
        return reviewedReact(hooks,body,false);
    }

    static String reviewedReact(List<String> hooks, String body, boolean defaultReact) {
        // Strict TypeScript verifies every reachable return against the trusted signature.
        hooks.forEach(CompilerGuidedGeneration::identifier);
        String bindings = hooks.isEmpty() ? "" : "{ " + String.join(", ",hooks) + " }";
        if (defaultReact) bindings = bindings.isEmpty() ? "React" : "React, " + bindings;
        return "import " + bindings + " from \"react\";\n\nexport default function App(): React.ReactElement | null {\n"
                + body + "\n}\n";
    }

    private static String reactModule(Map<String, List<String>> imports, String body, String returnType) {
        var scaffold = new StringBuilder();
        imports.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            if (!Set.of("react", "./api").contains(entry.getKey())) throw new IllegalArgumentException("Unsupported import.");
            entry.getValue().forEach(CompilerGuidedGeneration::identifier);
            scaffold.append("import { ").append(String.join(", ", entry.getValue()))
                    .append(" } from \"").append(entry.getKey()).append("\";\n");
        });
        return scaffold.append("\nexport default function App()").append(returnType).append(" {\n")
                .append(body.indent(2)).append("}\n").toString();
    }

    static String javaService(String name, String repository, String interfaceName,
            String returnType, String method, String inputType, String body) {
        for (String identifier : List.of(name, repository, interfaceName, returnType, method, inputType)) identifier(identifier);
        return """
                package generated.app;

                import java.util.Locale;
                import org.springframework.stereotype.Service;

                @Service
                public final class %s implements %s {
                    private final %s repository;
                    public %s(%s repository) {
                        this.repository = repository;
                    }
                    @Override
                    public %s %s(%s input) {
                %s    }
                }
                """.formatted(name, interfaceName, repository, name, repository, returnType, method, inputType, body.indent(8));
    }

    static String javaRecord(String name, Map<String, String> fields) {
        identifier(name);
        if (fields.isEmpty()) throw new IllegalArgumentException("DTO requires typed fields.");
        var declarations = fields.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry -> {
            identifier(entry.getKey());
            if (!Set.of("String", "int", "long", "boolean", "java.math.BigDecimal", "java.util.UUID",
                    "java.time.OffsetDateTime").contains(entry.getValue())) throw new IllegalArgumentException("Unsupported DTO type.");
            return entry.getValue() + " " + entry.getKey();
        }).toList();
        return "package generated.app;\npublic record " + name + "(" + String.join(", ", declarations) + ") {}\n";
    }

    static void compileJava(Map<String, String> sources, String dependencies) {
        Path work = null;
        try {
            var compiler = ToolProvider.getSystemJavaCompiler();
            if (compiler == null) throw new IllegalStateException("A JDK is required for Java compilation.");
            work = Files.createTempDirectory("solaraith-java-gate-");
            var files = new java.util.ArrayList<Path>();
            for (var source : sources.entrySet()) {
                if (!source.getKey().matches("[A-Za-z_$][A-Za-z0-9_$]*\\.java")) throw new IllegalArgumentException("Invalid Java filename.");
                files.add(Files.writeString(work.resolve(source.getKey()), source.getValue()));
            }
            var diagnostics = new DiagnosticCollector<javax.tools.JavaFileObject>();
            try (var manager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, java.nio.charset.StandardCharsets.UTF_8)) {
                var options = List.of("-proc:none", "--release", "21", "-classpath", dependencies, "-d", work.toString());
                if (!compiler.getTask(null, manager, diagnostics, options, null, manager.getJavaFileObjectsFromPaths(files)).call()) {
                    String reason = diagnostics.getDiagnostics().stream().filter(value -> value.getKind() == Diagnostic.Kind.ERROR)
                            .limit(3).map(value -> "line " + value.getLineNumber() + " " + value.getMessage(Locale.ROOT)
                                    .replaceAll("\\s+", " ")).collect(java.util.stream.Collectors.joining("; "));
                    throw new IllegalArgumentException("javac: " + reason);
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Java compiler workspace unavailable.", exception);
        } finally {
            if (work != null) deleteTree(work);
        }
    }

    static void compileTypeScript(Path compiler, Path project) {
        Path log = null;
        try {
            log = Files.createTempFile("solaraith-typecheck-", ".log");
            Process process = new ProcessBuilder(compiler.toAbsolutePath().toString(), "--project",
                    project.toAbsolutePath().toString(), "--noEmit", "--strict", "--pretty", "false")
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("TypeScript compiler exceeded its runtime limit.");
            }
            if (process.exitValue() != 0) {
                String diagnostic;
                try (var lines = Files.lines(log)) {
                    diagnostic = lines.limit(3).map(line -> line.replace(project.toAbsolutePath().getParent().toString() + "/", ""))
                            .collect(java.util.stream.Collectors.joining("; "));
                }
                throw new IllegalArgumentException("tsc: " + diagnostic);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("TypeScript compiler unavailable.", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("TypeScript compilation was interrupted.", exception);
        } finally {
            if (log != null) {
                try { Files.deleteIfExists(log); } catch (IOException ignored) { }
            }
        }
    }

    private static void identifier(String identifier) {
        if (!SourceVersion.isIdentifier(identifier) || SourceVersion.isKeyword(identifier)
                || !identifier.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
            throw new IllegalArgumentException("Invalid scaffold identifier.");
        }
    }

    private static String fragment(String response) {
        String body = response == null ? "" : response.strip();
        if (body.startsWith("```") && body.endsWith("\n```")) {
            int line = body.indexOf('\n');
            if (line >= 0) body = body.substring(line + 1, body.length() - 4).strip();
        }
        if (body.isBlank() || body.length() > 12000 || FORBIDDEN_FRAGMENT.matcher(body).find()
                || EMPTY_RESULT.matcher(body).matches()) throw new IllegalArgumentException("Supply a complete implementation body without declarations or placeholders.");
        return body;
    }

    private static void deleteTree(Path root) {
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        } catch (IOException ignored) { }
    }
}
