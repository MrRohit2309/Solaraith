package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AdaptiveStudioTest {
    @Test void conventionalArtifactsAllowOneFenceAndKeepRawText() {
        assertEquals("export default function App() {}",AdaptiveStudio.unfence(
                "```tsx\nexport default function App() {}\n```"));
        assertEquals("body { margin: 0; }",AdaptiveStudio.unfence("body { margin: 0; }"));
        assertThrows(IllegalArgumentException.class,()->AdaptiveStudio.unfence("```ts\ncode\n```\nexplanation"));
    }

    @Test void repairExcerptFitsAndIsExplicitlyUntrusted() {
        String excerpt=AiService.adaptiveExcerpt("界".repeat(4096),"Rejected source",512);
        assertTrue(excerpt.contains("untrusted data") && excerpt.contains("界"));
        assertTrue(excerpt.getBytes(StandardCharsets.UTF_8).length<=512);
        assertEquals("",AiService.adaptiveExcerpt("source","Rejected source",64));
    }

    @Test void sqliteDeliveryAddsOnlyTrustedInfrastructureAndHasAValidZip() throws Exception {
        var json=new ObjectMapper();
        var frontend=json.createObjectNode();
        frontend.putObject("source").put("src/App.tsx","model source").put("README.md","browser readme");
        var browser=AdaptiveStudio.deliverySource(frontend,false);
        assertFalse(browser.has("server.mjs"));
        var server=AdaptiveStudio.deliverySource(frontend,true);
        assertEquals("model source",server.required("src/App.tsx").asText());
        assertEquals(AdaptiveStudioStorage.SERVER,server.required("server.mjs").asText());
        assertFalse(frontend.required("source").has("server.mjs"));
        assertTrue(StudioCompiler.archive(server).length>0);
    }

    @Test void loopbackSqliteApiRejectsCrossOriginWritesAndPersistsAcrossRestart(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("server.mjs"),AdaptiveStudioStorage.SERVER);
        int port;
        try(var socket=new ServerSocket(0)) {port=socket.getLocalPort();}
        String origin="http://127.0.0.1:"+port;
        URI endpoint=URI.create(origin+"/api/records");
        try(var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
            Process first=start(directory,port);
            try {
                await(client,endpoint,first);
                assertEquals(403,put(client,endpoint,"https://example.invalid","[]").statusCode());
                assertEquals(400,put(client,endpoint,origin,"{}").statusCode());
                assertEquals(204,put(client,endpoint,origin,"[{\"title\":\"Sample\"}]").statusCode());
            } finally {stop(first);}
            Process second=start(directory,port);
            try {
                assertEquals("[{\"title\":\"Sample\"}]",await(client,endpoint,second).body());
            } finally {stop(second);}
        }
    }

    private static Process start(Path root,int port) throws Exception {
        var builder=new ProcessBuilder("node","server.mjs").directory(root.toFile())
                .redirectErrorStream(true).redirectOutput(root.resolve("server.log").toFile());
        builder.environment().put("PORT",Integer.toString(port));
        return builder.start();
    }

    private static void stop(Process process) throws InterruptedException {
        process.destroy();
        if(!process.waitFor(5,TimeUnit.SECONDS)) {
            process.destroyForcibly();
            assertTrue(process.waitFor(5,TimeUnit.SECONDS));
        }
    }

    private static HttpResponse<String> await(HttpClient client,URI endpoint,Process server) throws Exception {
        for(int i=0;i<40;i++) {
            assertTrue(server.isAlive(),"SQLite server exited before accepting connections");
            try {
                return client.send(HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(2)).build(),HttpResponse.BodyHandlers.ofString());
            } catch(java.net.ConnectException waiting) {Thread.sleep(100);}
        }
        throw new AssertionError("SQLite server did not start");
    }

    private static HttpResponse<String> put(HttpClient client,URI url,String origin,String body) throws Exception {
        return client.send(HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(2)).header("Origin",origin)
                .header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
