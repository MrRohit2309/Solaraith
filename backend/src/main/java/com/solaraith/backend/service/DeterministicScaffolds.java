package com.solaraith.backend.service;

import java.util.Optional;

final class DeterministicScaffolds {
    static final String BOOT = "backend/src/main/java/generated/app/Application.java";

    private DeterministicScaffolds() {}

    static Optional<String> artifact(String path) {
        return Optional.ofNullable(switch (path) {
            case "frontend/package.json" -> """
                    {
                      "name": "generated-application",
                      "private": true,
                      "type": "module",
                      "scripts": { "dev": "vite", "build": "vite build", "typecheck": "tsc --noEmit" },
                      "dependencies": { "react": "^19.0.0", "react-dom": "^19.0.0" },
                      "devDependencies": { "vite": "^6.0.0", "typescript": "~5.8.3", "@types/react": "^19.0.0", "@types/react-dom": "^19.0.0" }
                    }
                    """;
            case "frontend/index.html" -> """
                    <!doctype html>
                    <html lang="en">
                      <head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Application</title></head>
                      <body><div id="root"></div><script type="module" src="/src/main.tsx"></script></body>
                    </html>
                    """;
            case "frontend/src/main.tsx" -> """
                    import { createRoot } from "react-dom/client";
                    import App from "./App";
                    import "./styles.css";

                    const root = document.getElementById("root");
                    if (!root) throw new Error("Missing application mount");
                    createRoot(root).render(<App />);
                    """;
            case "frontend/tsconfig.json" -> """
                    {
                      "compilerOptions": {
                        "target": "ES2022", "lib": ["ES2022", "DOM", "DOM.Iterable"], "module": "ESNext",
                        "moduleResolution": "Bundler", "jsx": "react-jsx", "strict": true,
                        "types": ["vite/client"],
                        "noEmit": true, "isolatedModules": true
                      },
                      "include": ["src"]
                    }
                    """;
            case BOOT -> """
                    package generated.app;

                    import org.springframework.boot.SpringApplication;
                    import org.springframework.boot.autoconfigure.SpringBootApplication;

                    @SpringBootApplication
                    public class Application {
                        public static void main(String[] args) {
                            SpringApplication.run(Application.class, args);
                        }
                    }
                    """;
            case "backend/pom.xml" -> pom();
            default -> null;
        });
    }

    private static String pom() {
        var dependencies = new StringBuilder();
        for (String starter : java.util.List.of("web", "security", "validation", "jdbc", "test")) {
            dependencies.append(dependency("org.springframework.boot", "spring-boot-starter-" + starter,
                    starter.equals("test") ? "test" : null));
        }
        dependencies.append(dependency("org.postgresql", "postgresql", "runtime"));
        dependencies.append(dependency("org.flywaydb", "flyway-core", null));
        dependencies.append(dependency("org.flywaydb", "flyway-database-postgresql", null));
        return """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <parent>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-starter-parent</artifactId>
                    <version>3.4.3</version>
                    <relativePath/>
                  </parent>
                  <groupId>generated.app</groupId>
                  <artifactId>application</artifactId>
                  <version>1.0.0</version>
                  <properties><java.version>21</java.version></properties>
                  <dependencies>
                %s  </dependencies>
                  <build><plugins><plugin><groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-maven-plugin</artifactId>
                  </plugin></plugins></build>
                </project>
                """.formatted(dependencies);
    }

    private static String dependency(String group, String artifact, String scope) {
        return "    <dependency><groupId>" + group + "</groupId><artifactId>" + artifact + "</artifactId>"
                + (scope == null ? "" : "<scope>" + scope + "</scope>") + "</dependency>\n";
    }
}
