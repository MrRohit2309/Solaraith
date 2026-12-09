package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StudioCompilerTest {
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
