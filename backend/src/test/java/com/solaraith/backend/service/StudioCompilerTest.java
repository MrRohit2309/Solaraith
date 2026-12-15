package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StudioCompilerTest {
    @Test void versionedEditCanRestoreOriginalUnversionedFilesAndArchive() throws Exception {
        var root=Path.of("").toAbsolutePath();
        if(!Files.isRegularFile(root.resolve("backend/studio/build.mjs"))) root=root.getParent();
        var json=new ObjectMapper();
        var compiler=new StudioCompiler(json,root.toString());
        var input=json.createObjectNode().put("name","Test inventory")
                .put("key",UUID.randomUUID().toString()).put("prompt","Track tools with name and quantity.");
        var original=compiler.compile(input,(stage,log)->{});
        ObjectNode legacy=original.spec().deepCopy();
        legacy.remove("sage");
        input.set("previous",legacy);
        input.set("base",original.files());
        input.set("current",original.files());
        input.put("prompt","Add a green dashboard");
        var planned=compiler.plan(input);
        var edit=compiler.compile(input,(stage,log)->{});
        assertEquals(planned,edit.spec());
        assertEquals(1,edit.spec().at("/sage/specificationVersion").asInt());
        input.set("current",edit.files());
        input.put("restore",true);
        var restored=compiler.compile(input,(stage,log)->{});
        assertEquals(legacy,restored.spec());
        assertEquals(original.files(),restored.files());
        assertArrayEquals(original.zip(),restored.zip());
    }

    @Test void planOnlyEntryProducesTheSpecificationUsedByTheStudioBuild() throws Exception {
        Path current=Path.of("").toAbsolutePath().normalize();
        Path root=Files.isRegularFile(current.resolve("backend/studio/plan.mjs"))?current:current.getParent();
        assertNotNull(root);
        var compiler=new StudioCompiler(new ObjectMapper(),root.toString());
        ObjectNode input=new ObjectMapper().createObjectNode().put("name","Synthetic library")
                .put("key",UUID.randomUUID().toString()).put("prompt","Manage a campus library with loans");

        var spec=compiler.plan(input);

        assertTrue(spec.path("modules").toString().contains("loans"));
        assertTrue(spec.path("routes").isArray());
        assertTrue(spec.path("criteria").isArray()&&!spec.path("criteria").isEmpty());
    }

    @Test void restorePlanningReturnsTheValidatedSavedSpecification() throws Exception {
        Path current=Path.of("").toAbsolutePath().normalize();
        Path root=Files.isRegularFile(current.resolve("backend/studio/plan.mjs"))?current:current.getParent();
        var mapper=new ObjectMapper();
        var compiler=new StudioCompiler(mapper,root.toString());
        var key=UUID.randomUUID().toString();
        var original=mapper.createObjectNode().put("name","Synthetic library")
                .put("key",key).put("prompt","Manage a campus library with loans");
        var saved=compiler.plan(original);
        var restore=mapper.createObjectNode().put("name","Synthetic library")
                .put("key",key).put("prompt","Restore v1.0").put("restore",true);
        restore.set("previous",saved);

        assertEquals(saved,compiler.plan(restore));
    }
}
