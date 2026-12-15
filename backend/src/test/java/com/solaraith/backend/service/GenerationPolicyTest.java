package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class GenerationPolicyTest {
    private final UUID project = UUID.randomUUID(), run = UUID.randomUUID();
    private final MockEnvironment env = new MockEnvironment();
    private final RemoteGenerationLimits limits = new RemoteGenerationLimits(env);
    private final GenerationProvider local = mock(GenerationProvider.class);
    private final GenerationProvider remote = mock(GenerationProvider.class);
    private final AiService ai = new AiService(local, remote, "local-fixture", env, limits);

    private AiService.ArtifactResult plan() {
        return ai.generateArtifact("Interpret these fields", Map.of(), "studio/spec.json", GenerationCapability.WEBSITE);
    }

    private void configureRemote() {
        env.setProperty("app.generation.remote.enabled","true");
        env.setProperty("app.generation.remote.allowed-workflows",project+"/"+run);
        env.setProperty("app.generation.default.provider","openai-compatible");
        env.setProperty("app.generation.remote.model","test-model");
    }

    @Test void nativeDeniesRemoteEvenWithBothAllowlistAndExplicitConsent() {
        configureRemote();
        limits.approveWorkflow(project,run);
        limits.withinWorkflow(project,run,GenerationPolicy.NATIVE,()->{
            assertThrows(AiService.GenerationFailure.class,this::plan);
            assertThrows(AiService.GenerationFailure.class,()->ai.generate("agent report"));
            assertThrows(AiService.GenerationFailure.class,limits::retainProviderFence);
        });
        verifyNoInteractions(local,remote);
    }

    @Test void nativeOnlyAllowsLocalPlanningAndNeverFallsBack() throws Exception {
        configureRemote();
        env.setProperty("app.generation.capabilities.website.provider","ollama");
        when(local.id()).thenReturn("ollama");
        when(local.generate(any())).thenThrow(new AiService.GenerationFailure("ollama","TRANSPORT","fixture"));
        limits.withinWorkflow(project,run,GenerationPolicy.NATIVE,()->{
            assertEquals("TRANSPORT",assertThrows(AiService.GenerationFailure.class,this::plan).category());
            assertThrows(AiService.GenerationFailure.class,()->ai.generate("report",GenerationCapability.WEBSITE));
        });
        verify(local,times(1)).generate(any());
        verifyNoInteractions(remote);
    }

    @Test void inheritedNativeScopeCannotBeReplacedByLegacyAuthorization() throws Exception {
        configureRemote();
        var checked = new java.util.concurrent.CompletableFuture<Void>();
        limits.withinWorkflow(project,run,GenerationPolicy.NATIVE,()->{
            Thread.startVirtualThread(()->{
                try {
                    assertThrows(AiService.GenerationFailure.class,this::plan);
                    assertThrows(AiService.GenerationFailure.class,()->
                            limits.withinWorkflow(project,run,this::plan));
                    checked.complete(null);
                } catch (Throwable failure) {
                    checked.completeExceptionally(failure);
                }
            });
            checked.orTimeout(5,java.util.concurrent.TimeUnit.SECONDS).join();
        });
        verifyNoInteractions(local,remote);
    }

    @Test void localPlanningUsesTheSelectedProviderWithoutAnyRemoteConfiguration() throws Exception {
        env.setProperty("spring.ai.ollama.base-url","http://127.0.0.1:19533");
        when(local.id()).thenReturn("ollama");
        when(local.generate(any())).thenReturn(new GenerationProvider.Response("{}","local-fixture",1,2,"stop"));
        limits.withinWorkflow(project,run,GenerationPolicy.NATIVE,()->
                assertEquals("ollama",plan().inference().provider()));
        verify(local).generate(any());
        verifyNoInteractions(remote);
    }

    @Test void nativeRejectsOffHostOllamaAndCloudModelsBeforeDispatch() {
        limits.withinWorkflow(project,run,GenerationPolicy.NATIVE,()->{
            env.setProperty("spring.ai.ollama.base-url","https://example.invalid");
            assertThrows(AiService.GenerationFailure.class,this::plan);
            env.setProperty("spring.ai.ollama.base-url","http://127.0.0.1:11434");
            env.setProperty("spring.ai.ollama.chat.base-url","http://localhost@example.invalid");
            assertThrows(AiService.GenerationFailure.class,this::plan);
            env.setProperty("spring.ai.ollama.chat.base-url","http://localhost:11434");
            env.setProperty("app.generation.default.model","example:cloud");
            assertThrows(AiService.GenerationFailure.class,this::plan);
        });
        verifyNoInteractions(local,remote);
    }

    @Test void hybridRequiresCurrentExplicitApprovalEvenForAllowlistedWorkflow() throws Exception {
        configureRemote();
        when(remote.id()).thenReturn("openai-compatible");
        when(remote.generate(any())).thenReturn(new GenerationProvider.Response("{}","test-model",1,2,"stop"));
        limits.withinWorkflow(project,run,GenerationPolicy.HYBRID,()->{
            assertEquals("CONSENT_REQUIRED",assertThrows(AiService.GenerationFailure.class,this::plan).category());
            env.setProperty("app.generation.capabilities.website.provider","ollama");
            assertEquals("CONSENT_REQUIRED",assertThrows(AiService.GenerationFailure.class,this::plan).category());
            env.setProperty("app.generation.capabilities.website.provider","openai-compatible");
            limits.approveWorkflow(project,run);
            assertEquals("openai-compatible",plan().inference().provider());
            limits.revokeWorkflow(project,run);
            assertThrows(AiService.GenerationFailure.class,this::plan);
        });
        verify(remote,times(1)).generate(any());
        verifyNoInteractions(local);
        // The legacy execution still honors the existing operator allowlist.
        limits.withinWorkflow(project,run,limits::authorize);
    }

    @Test void policySelectionKeepsOrchestratedAgentsDistinctFromOfflineRules() {
        assertEquals(GenerationPolicy.NATIVE,GenerationPolicy.studio(false,false,false));
        assertEquals(GenerationPolicy.NATIVE,GenerationPolicy.studio(false,false,true));
        assertEquals(GenerationPolicy.HYBRID,GenerationPolicy.studio(true,true,true));
        assertEquals(GenerationPolicy.ADVANCED,GenerationPolicy.studio(true,true,false));
        assertEquals(GenerationPolicy.ADVANCED,GenerationPolicy.studio(true,false,true));
    }
}
