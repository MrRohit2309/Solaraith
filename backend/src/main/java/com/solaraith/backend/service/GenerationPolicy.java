package com.solaraith.backend.service;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import org.springframework.core.env.Environment;

/** Internal execution policy, independent of workflow mode and source format. */
enum GenerationPolicy {
    NATIVE, HYBRID, ADVANCED;

    static GenerationPolicy studio(boolean linked, boolean remoteApproval, boolean assistedSpec) {
        // Unlinked Studio is the template compiler, optionally with one local planner.
        // Linked builds also execute agent reports, even for a template-based source.
        if (!linked) return NATIVE;
        return remoteApproval && assistedSpec ? HYBRID : ADVANCED;
    }

    void checkLocal(Environment env, AiService.Inference inference, String path) {
        if (this == ADVANCED) return;
        String base = env.getProperty("spring.ai.ollama.base-url", env.getProperty("OLLAMA_BASE_URL", "http://localhost:11434"));
        if (!loopback(base) || !loopback(env.getProperty("spring.ai.ollama.chat.base-url", base))
                || inference.model().toLowerCase(Locale.ROOT).contains("cloud")
                || this == NATIVE && !"studio/spec.json".equals(path)) {
            throw new AiService.GenerationFailure("ollama", "CONFIGURATION",
                    "Use a local Ollama model on loopback or disable AI-assisted planning.");
        }
    }

    private static boolean loopback(String url) {
        try {
            URI uri = URI.create(url);
            return "http".equalsIgnoreCase(uri.getScheme()) && uri.getUserInfo() == null
                    && uri.getQuery() == null && uri.getFragment() == null
                    && Set.of("", "/").contains(uri.getPath()) && uri.getHost() != null
                    && Set.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
