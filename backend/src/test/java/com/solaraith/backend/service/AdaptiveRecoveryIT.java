package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Explicit offline replay of an approved local capture, without a provider or a database. */
class AdaptiveRecoveryIT {
    @Test void compileCheckpointRunsBeforeBrowserRejection() throws Exception {
        Path root=Path.of(System.getProperty("solaraith.test.website-tooling")).toRealPath();
        var files=new LinkedHashMap<>(FrontendWebsite.scaffolds());
        files.put(FrontendWebsite.APP,"""
                export default function App() {
                    return <main className="app"><h1>Valid compiled source</h1></main>;
                }
                """);
        files.put(FrontendWebsite.STYLE,".app { padding: 1rem }");
        var compiled=new java.util.concurrent.atomic.AtomicInteger();
        var rejected=assertThrows(IllegalArgumentException.class,()->FrontendWebsite.adaptive(files,root,
                "{\"criteria\":\"A visible action\",\"aisSemantic\":true,\"preparePrimary\":true}",compiled::incrementAndGet));
        assertEquals(1,compiled.get());
        assertTrue(rejected.getMessage().contains("Failed primary action resolution."));
    }

    @Test void recoveredTaskFlowPassesBrowserAndArchiveVerification() throws Exception {
        Path root=Path.of(System.getProperty("solaraith.test.website-tooling")).toRealPath();
        Path output=Path.of(System.getProperty("ais.recovery.output")).toRealPath();
        assertTrue(output.toString().matches("/private/tmp/solaraith-review\\.[A-Za-z0-9]+/ais-offline-recovery\\.[A-Za-z0-9]+"));
        var json=new ObjectMapper();
        String criteria=json.createObjectNode().put("criteria","Browser task CRUD").put("aisSemantic",true)
                .put("preparePrimary",true).put("searchRequired",false).toString();
        var validation=new WorkflowArtifactService(null,null,json,null,null);
        for(String variant:java.util.List.of("original","repaired")) {
            Path path=variant.equals("original")?Path.of(System.getProperty("ais.recovery.capture"))
                    :output.resolve("App.repaired.tsx");
            String app=AdaptiveStudio.unfence(Files.readString(path));
            validation.validateAdaptiveApp(app);
            var files=new LinkedHashMap<>(FrontendWebsite.scaffolds());
            files.put(FrontendWebsite.APP,app);
            files.put(FrontendWebsite.STYLE,LocalWebsiteStyles.render(app,"Responsive browser task manager"));
            var preview=FrontendWebsite.adaptive(files,root,criteria);
            Path dist=output.resolve("dist-"+variant);
            assertEquals(preview,FrontendWebsite.buildIsolated(files,root,dist));
            Path browserLog=output.resolve("browser-"+variant+".log");
            Process browser=new ProcessBuilder("node",root.resolve("backend/src/test/fixtures/ais/recovered-browser.mjs").toString(),
                    dist.toString(),variant).redirectErrorStream(true).redirectOutput(browserLog.toFile()).start();
            try {
                assertTrue(browser.waitFor(40,TimeUnit.SECONDS),"Recovery browser deadline exceeded");
                assertEquals(0,browser.exitValue(),variant+" browser verification. See "+browserLog);
            } finally {
                if(browser.isAlive()) browser.destroyForcibly();
            }
            if(variant.equals("repaired")) {
                var source=json.createObjectNode();
                files.forEach((key,value)->source.put(key.substring("frontend/".length()),value));
                source.put("README.md","# Recovered Task Manager\n\nRun npm install and npm run dev. "
                        +"Recovered from the local AI capture with a targeted edit repair and local styles. "
                        +"This is an offline export outside the AIS approval workflow.\n");
                Files.write(output.resolve("AIS-TaskFlow-recovered.zip"),StudioCompiler.archive(source),StandardOpenOption.CREATE_NEW);
            }
        }
    }
}
