package com.solaraith.backend.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.entity.TaskStage;

final class FrontendWebsite {
    static final String APP = "frontend/src/App.tsx";
    static final String STYLE = "frontend/src/styles.css";
    static final List<String> SCAFFOLDS = List.of("frontend/package.json", "frontend/index.html",
            "frontend/src/main.tsx", "frontend/tsconfig.json");
    static final int APP_OUTPUT = 8192;
    static final int STYLE_OUTPUT = 3500;
    static final Map<String, Object> SCHEMA = Map.of("type", "object", "additionalProperties", false,
            "required", List.of("source"), "properties", Map.of("source", Map.of("type", "string")));
    private static final Pattern CLASS_LITERAL = Pattern.compile(
            "className\\s*=\\s*(?:\\{\\s*)?(['\"`])([^'\"`]*)\\1");
    private static final Pattern CLASS_NAME = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_-]*");
    private static final Pattern CSS_CLASS_SELECTOR = Pattern.compile("\\.([a-zA-Z_][a-zA-Z0-9_-]*)");
    private static final Pattern CSS_PRELUDE = Pattern.compile("([^{};]+)\\{");
    private static final Pattern CSS_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern BROWSER_ESCAPE = Pattern.compile(
            "(?i)\\b(?:fetch|WebSocket|XMLHttpRequest|EventSource|sendBeacon|dangerouslySetInnerHTML|eval|Worker|SharedWorker)\\b"
                    + "|<\\s*(?:iframe|script|object|embed)\\b|https?://|(?:src|href|action)\\s*=\\s*['\"]//"
                    + "|\\b(?:import|require)\\s*\\(|(?:__proto__|\\bconstructor\\s*\\[)");
    private static final Pattern CSS_IMPORT = Pattern.compile(
            "(?i)@\\s*import\\b|url\\s*\\(|image-set\\s*\\(|\\\\|https?://");

    private static final String CHECK_IMPORTS = """
            const ts = require(process.argv[2]);
            const fs = require('node:fs');
            const source = ts.createSourceFile('App.tsx', fs.readFileSync('src/App.tsx', 'utf8'),
                ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
            const allowAdaptiveApi = process.argv[3] === 'adaptive-api';
            let invalid = source.referencedFiles.length || source.typeReferenceDirectives.length
                || source.libReferenceDirectives.length || source.amdDependencies.length || source.moduleName;
            function inspect(node) {
                if (ts.isImportEqualsDeclaration(node) || ts.isImportTypeNode(node)
                        || node.kind === ts.SyntaxKind.ImportKeyword) invalid = true;
                if ((ts.isImportDeclaration(node) || ts.isExportDeclaration(node))
                        && node.moduleSpecifier && node.moduleSpecifier.text !== 'react'
                        && !(allowAdaptiveApi && ts.isImportDeclaration(node) && node.moduleSpecifier.text === './api')) invalid = true;
                ts.forEachChild(node, inspect);
            }
            inspect(source);
            if (invalid) {
                console.error('App.tsx must use only static React imports and no compiler references.');
                process.exit(1);
            }
            """;

    private FrontendWebsite() {}

    static List<String> paths(TaskStage stage) {
        return switch (stage) {
            case REQUIREMENT -> List.of("docs/website-requirements.md");
            case ARCHITECTURE -> List.of("docs/website-architecture.md");
            case FRONTEND -> java.util.stream.Stream.concat(SCAFFOLDS.stream(), java.util.stream.Stream.of(APP, STYLE)).toList();
            case BACKEND -> List.of("docs/backend-deferred.md");
            case DATABASE -> List.of("docs/browser-data.md");
            case TESTING -> List.of("docs/website-testing.md");
            case CODE_REVIEW -> List.of("docs/website-review.md");
            case DEVOPS -> List.of("README.md");
        };
    }

    static String report(TaskStage stage, String requirements) {
        return switch (stage) {
            case REQUIREMENT -> "# Website requirements\n\n" + requirements;
            case ARCHITECTURE -> """
                    # Frontend-first architecture

                    React and TypeScript render a responsive website using local sample data.
                    Component state controls interaction. Browser storage may retain explicitly requested local records.
                    Backend services, accounts, database and deployment are deferred.
                    """;
            case BACKEND -> """
                    # Backend integration deferred

                    The website simulates operations in the browser. No API, identity verification, payment or production backend is implemented.
                    Any future server integration must replace the local actions with authenticated, independently validated services.
                    """;
            case DATABASE -> """
                    # Browser data

                    Sample data and browser-local storage have no server synchronization. Stored records belong to this browser profile.
                    PostgreSQL and migrations are deferred. Do not use this prototype for sensitive data.
                    """;
            case TESTING -> """
                    # Website testing

                    The isolated strict TypeScript check and production bundle completed.
                    Browser interactions and runtime behavior require a separate restricted preview check.
                    """;
            case CODE_REVIEW -> """
                    # Website review

                    Source passed the frontend import, HTML, CSS, dependency, and offline-source restrictions,
                    plus strict TypeScript and bundling. Review requirement coverage and behavior in a restricted browser.
                    """;
            case DEVOPS -> """
                    # Website preview

                    Open Preview Website in Generated deliverables to use the compiled site in an isolated frame.
                    Download ZIP exports the website source under frontend/. No generated backend is required.
                    """;
            case FRONTEND -> throw new IllegalArgumentException("Frontend produces source artifacts.");
        };
    }

    static String appPrompt(String requirements) {
        return """
                Generate only App.tsx for a responsive React TypeScript website.
                Return JSON with one string field: source. Import only React. Export default function App().
                Implement every requested interaction, validation, feedback and browser-local persistence.
                Use compact data-driven rendering and reusable components with stable literal className values
                for the stylesheet. Use responsive-ready semantic markup. Use in-page confirmation controls.
                Use local synthetic data meeting requested minimums. Omit CSS, commentary, lengthy SVG paths,
                unnecessary abstractions, external URLs, network calls, scripts, credentials and placeholders.
                Aim for fewer than 4500 completion tokens including JSON.
                Keep the implementation under 180 source lines using readable compact functions.
                Reuse one editor, one list renderer and derived filters/counts. Use native inputs,
                selects and progress elements. Represent sample records as compact arrays.
                Use semantic HTML and existing local stylesheet classes, with at most one small
                inline palette object. Avoid icon libraries, SVG artwork, repeated inline styles,
                per-card dialogs and decorative sections. Preserve every requested operation.
                User website requirements:
                %s
                """.formatted(requirements);
    }

    static String stylePrompt(String requirements, String app) {
        return stylePrompt(requirements,app,true);
    }

    static String stylePrompt(String requirements, String app, boolean fixedTarget) {
        return """
                Generate only styles.css for a validated React website. Return JSON with one string field: source.
                Style the actual class names below, with a professional responsive layout, accessible contrast
                and focus states. Reuse layout rules, variables and breakpoints. Avoid excessive decoration,
                duplicated rules, external assets, URLs and imports. %s
                Apply the requested visual direction and style interactive states already provided by the markup.
                Validated App.tsx literal class names: %s
                User website requirements:
                %s
                """.formatted(fixedTarget?"Aim for fewer than 2500 completion tokens.":"Respect the configured output limit.",
                        String.join(", ", classes(app)), requirements);
    }

    static String readSource(ObjectMapper mapper, String response) {
        if (response == null) throw new IllegalArgumentException("Website output is missing.");
        try {
            var result = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readTree(response);
            if (result == null || !result.isObject() || result.size() != 1 || !result.path("source").isTextual()) {
                throw new IllegalArgumentException("Website output must contain exactly one source string.");
            }
            return result.path("source").asText();
        } catch (IOException exception) {
            throw new IllegalArgumentException("Website output must be a single valid JSON object.");
        }
    }

    static Map<String, String> scaffolds() {
        var files = new LinkedHashMap<String, String>();
        SCAFFOLDS.forEach(path -> files.put(path, DeterministicScaffolds.artifact(path).orElseThrow()));
        return files;
    }

    static List<String> classes(String app) {
        return CLASS_LITERAL.matcher(app).results()
                .flatMap(match -> java.util.Arrays.stream(match.group(2).split("\\s+")))
                .filter(name -> CLASS_NAME.matcher(name).matches()).distinct().sorted().toList();
    }

    static void checkApp(String app) {
        ProductInput.rejectMetadata(app);
        if (app.isBlank() || BROWSER_ESCAPE.matcher(app).find()) {
            throw new IllegalArgumentException("Website App.tsx must use local data without network or embedded content.");
        }
        if (classes(app).isEmpty()) {
            throw new IllegalArgumentException("Website App.tsx must provide stable literal className values for styling.");
        }
    }

    static void checkStyle(String app, String css) {
        if (css.isBlank() || CSS_IMPORT.matcher(css).find()) {
            throw new IllegalArgumentException("Website styles.css must use local styles without imports or external assets.");
        }
        var classNames = new java.util.HashSet<>(classes(app));
        boolean matches = CSS_PRELUDE.matcher(CSS_COMMENT.matcher(css).replaceAll("")).results()
                .filter(prelude -> !prelude.group(1).stripLeading().startsWith("@"))
                .flatMap(prelude -> CSS_CLASS_SELECTOR.matcher(prelude.group(1)).results())
                .anyMatch(selector -> classNames.contains(selector.group(1)));
        if (!matches) {
            throw new IllegalArgumentException("Website styles.css must include a selector matching a literal App.tsx className.");
        }
    }

    static void typeCheckApp(Map<String, String> files, Path toolingRoot) {
        var inputs = new LinkedHashMap<>(files);
        inputs.put(STYLE, "");
        runIsolated(inputs, toolingRoot, null, false);
    }

    static WebsitePreview buildIsolated(Map<String, String> files, Path toolingRoot, Path output) {
        return runIsolated(files, toolingRoot, output, true);
    }

    static WebsitePreview testIsolated(Map<String,String> files,Path root,String acceptance) {
        return runIsolated(files,root,null,true,acceptance);
    }

    static WebsitePreview adaptive(Map<String,String> files, Path root, String acceptance) {
        return adaptive(files,root,acceptance,()->{});
    }

    static WebsitePreview adaptive(Map<String,String> files, Path root, String acceptance,Runnable compiled) {
        return runIsolated(files,root,null,true,acceptance,false,true,compiled);
    }

    private static WebsitePreview runIsolated(Map<String, String> files, Path toolingRoot, Path output, boolean bundle) {
        return runIsolated(files,toolingRoot,output,bundle,null);
    }

    private static WebsitePreview runIsolated(Map<String,String> files,Path toolingRoot,Path output,boolean bundle,String acceptance) {
        return runIsolated(files,toolingRoot,output,bundle,acceptance,false);
    }

    static WebsitePreview component(Map<String,String> files, Path root, String criteria, boolean bundle) {
        return runIsolated(files,root,null,bundle,criteria,true);
    }

    static com.fasterxml.jackson.databind.JsonNode normalizeComponent(String body, Path root, ObjectMapper mapper)
            throws IOException {
        Path work = Files.createTempDirectory("solaraith-component-");
        try {
            Files.writeString(work.resolve("response.tsx"),body);
            Files.writeString(work.resolve("hooks.json"),mapper.writeValueAsString(InteractiveComponent.HOOKS));
            execute(work,"Component",root.resolve("backend/studio/check-component.cjs"),"--normalize");
            return mapper.readTree(work.resolve("normalized.json").toFile());
        } finally {
            deleteWorkspace(work);
        }
    }

    private static WebsitePreview runIsolated(Map<String,String> files, Path toolingRoot, Path output,
            boolean bundle, String acceptance, boolean component) {
        return runIsolated(files,toolingRoot,output,bundle,acceptance,component,false,()->{});
    }

    private static WebsitePreview runIsolated(Map<String,String> files, Path toolingRoot, Path output,
            boolean bundle, String acceptance, boolean component, boolean adaptive,Runnable compiled) {
        if (toolingRoot == null || !toolingRoot.isAbsolute()) {
            throw new IllegalStateException("Configure a trusted absolute website tooling directory before generation.");
        }
        Path modules = toolingRoot.resolve("node_modules");
        Path tsc = modules.resolve("typescript/bin/tsc");
        Path vite = modules.resolve("vite/bin/vite.js");
        if (!Files.isRegularFile(tsc) || !Files.isRegularFile(vite)) {
            throw new IllegalStateException("Trusted TypeScript and Vite tooling is unavailable.");
        }
        Path work = null;
        try {
            work = Files.createTempDirectory("solaraith-website-build-");
            Files.createSymbolicLink(work.resolve("node_modules"), modules.toRealPath());
            var paths = new java.util.ArrayList<>(paths(TaskStage.FRONTEND));
            boolean api = adaptive && files.containsKey(AdaptiveStudioStorage.API_PATH);
            if(api) paths.add(AdaptiveStudioStorage.API_PATH);
            for (String name : paths) {
                String content = files.get(name);
                if (content == null) throw new IllegalArgumentException("Website bundle is missing " + name + ".");
                Path path = work.resolve(name.substring("frontend/".length()));
                Files.createDirectories(path.getParent());
                Files.writeString(path, content);
            }
            Path check = work.resolve("check-imports.cjs");
            Files.writeString(check, CHECK_IMPORTS);
            execute(work, "Imports", check, modules.resolve("typescript").toString(),api?"adaptive-api":"");
            if(acceptance!=null) Files.writeString(work.resolve("acceptance.json"),acceptance);
            if(component) {
                Files.writeString(work.resolve("hooks.json"),new ObjectMapper().writeValueAsString(InteractiveComponent.HOOKS));
                execute(work,"Component",toolingRoot.resolve("backend/studio/check-component.cjs"));
            }
            execute(work, "TypeScript", tsc, "--project", "tsconfig.json", "--strict", "--noEmit", "--pretty", "false");
            if (!bundle) return null;
            execute(work, "Vite", vite, "build", "--base", "./");
            if (!Files.isRegularFile(work.resolve("dist/index.html"))) {
                throw new IllegalStateException("The website build did not emit a preview entry point.");
            }
            WebsitePreview preview = WebsitePreview.fromBuild(work.resolve("dist"));
            compiled.run();
            if(acceptance!=null) {
                execute(work,"Website browser checks",toolingRoot.resolve("backend/studio/website-test.mjs"));
            }
            if (output != null) {
                Files.createDirectory(output);
                try (var artifacts = Files.walk(work.resolve("dist"))) {
                    for (Path path : artifacts.toList()) {
                        if (path.equals(work.resolve("dist"))) continue;
                        Path target = output.resolve(work.resolve("dist").relativize(path).toString());
                        if (Files.isDirectory(path)) Files.createDirectory(target);
                        else Files.copy(path, target);
                    }
                }
            }
            return preview;
        } catch (IOException exception) {
            throw new IllegalStateException("The isolated website build workspace or trusted tools are unavailable.", exception);
        } finally {
            if (work != null) deleteWorkspace(work);
        }
    }

    private static void deleteWorkspace(Path work) {
        try (var paths = Files.walk(work)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        } catch (IOException ignored) { }
    }

    private static void execute(Path work, String name, Path script, String... arguments) throws IOException {
        var command = new java.util.ArrayList<>(List.of("node", script.toAbsolutePath().toString()));
        command.addAll(List.of(arguments));
        Path log = work.resolve(name + ".log");
        var process = new ProcessBuilder(command).directory(work.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
        process.environment().clear();
        process.environment().put("PATH", "/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin");
        process.environment().put("HOME", work.toString());
        process.environment().put("TMPDIR", work.toString());
        Process child = process.start();
        try {
            if (!child.waitFor(40, TimeUnit.SECONDS)) {
                throw new IllegalStateException(name + " exceeded the isolated build deadline.");
            }
            if (child.exitValue() != 0) {
                try (var lines = Files.lines(log)) {
                    String reason = lines.filter(line -> !line.isBlank()).limit(4)
                            .map(line -> line.replace(work.toString() + "/", ""))
                            .collect(java.util.stream.Collectors.joining("; "));
                    throw new IllegalArgumentException(name + " validation failed: " + WorkflowArtifactCheckpoint.sanitizeReason(reason));
                }
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The website build was interrupted.");
        } finally {
            if (child.isAlive()) {
                child.descendants().forEach(ProcessHandle::destroyForcibly);
                child.destroyForcibly();
            }
        }
    }
}
