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

    @Test void directCompilationAcceptsOnlyTheApprovedSpecificationAndNoPlannerInput() throws Exception {
        var root=Path.of("").toAbsolutePath();
        if(!Files.isRegularFile(root.resolve("backend/studio/build.mjs"))) root=root.getParent();
        var json=new ObjectMapper();
        var compiler=new StudioCompiler(json,root.toString());
        var key=UUID.randomUUID().toString();
        var requirements=compiler.plan(json.createObjectNode().put("key",key).put("name","Records")
                .put("reviewStage","REQUIREMENT").put("prompt","Track samples with name, quantity and status."));
        var design=json.createObjectNode().put("reviewStage","ARCHITECTURE").put("feedback","Add an Owner field");
        design.set("approved",requirements);
        var spec=compiler.plan(design).required("specification");
        var direct=json.createObjectNode().put("key",key);
        direct.set("approvedSpecification",spec);
        var result=compiler.compile(direct,(stage,log)->{});
        assertEquals(spec,result.spec());
        var model=json.readTree(result.files().required("src/model.json").asText());
        assertEquals(spec.required("collections"),model.required("collections"));
        assertEquals("Owner",model.at("/collections/0/fields/3").asText());
        direct.put("prompt","Build a store instead.");
        assertThrows(IllegalArgumentException.class,()->compiler.compile(direct,(stage,log)->{}));
        direct.remove("prompt");
        ((ObjectNode)spec.at("/sage/entities/0/fields/0")).put("name","Changed");
        assertThrows(IllegalArgumentException.class,()->compiler.compile(direct,(stage,log)->{}));
    }

    @Test void registryCompilerChecksTheApprovedProjectionAndRestoresItsArchive() throws Exception {
        var root=Path.of("").toAbsolutePath();
        if(!Files.isRegularFile(root.resolve("backend/studio/build.mjs"))) root=root.getParent();
        var json=new ObjectMapper();
        var compiler=new StudioCompiler(json,root.toString());
        var key=UUID.randomUUID().toString();
        var draft=compiler.plan(json.createObjectNode().put("key",key).put("name","Typed tasks")
                .put("reviewStage","REQUIREMENT").put("prompt","Preset: tasks"));
        var design=json.createObjectNode().put("reviewStage","ARCHITECTURE").put("feedback","Search by Owner");
        design.set("approved",draft);
        var spec=compiler.plan(design).required("specification");
        assertEquals(1,spec.at("/sage/registryVersion").asInt());
        assertEquals("choice",spec.at("/sage/entities/0/fields/2/constraints/type").asText());
        assertEquals("records-0-f5",spec.at("/sage/entities/0/search/0").asText());
        var input=json.createObjectNode().put("key",key);
        input.set("approvedSpecification",spec);
        var approved=compiler.compile(input,(step,log)->{});
        assertEquals(spec,approved.spec());
        var model=json.readTree(approved.files().required("src/model.json").asText());
        assertEquals(spec.required("sage"),model.required("sage"));
        var restore=json.createObjectNode().put("key",key).put("restore",true);
        restore.set("previous",spec);
        restore.set("base",approved.files());
        var restored=compiler.compile(restore,(step,log)->{});
        assertEquals(approved.files(),restored.files());
        assertArrayEquals(approved.zip(),restored.zip());
        ((ObjectNode)spec.at("/sage/entities/0/fields/2/constraints")).put("type","text");
        assertThrows(IllegalArgumentException.class,()->compiler.compile(input,(step,log)->{}));
        assertThrows(IllegalArgumentException.class,()->compiler.compile(restore,(step,log)->{}));
    }

    @Test void semanticInventoryCannotDowngradeItsGeneratorOrRestoreWithOldValidator() throws Exception {
        var root=Path.of("").toAbsolutePath();
        if(!Files.isRegularFile(root.resolve("backend/studio/build.mjs"))) root=root.getParent();
        var json=new ObjectMapper();
        var compiler=new StudioCompiler(json,root.toString());
        var key=UUID.randomUUID().toString();
        var draft=compiler.plan(json.createObjectNode().put("key",key).put("name","Inventory fixture")
                .put("reviewStage","REQUIREMENT").put("prompt","Preset: inventory"));
        var design=json.createObjectNode().put("reviewStage","ARCHITECTURE");
        design.set("approved",draft);
        var spec=compiler.plan(design).required("specification");
        assertEquals("studio-templates/3",spec.at("/sage/generatorVersion").asText());
        var input=json.createObjectNode().put("key",key);
        input.set("approvedSpecification",spec);
        var built=compiler.compile(input,(step,log)->{});
        var restore=json.createObjectNode().put("key",key).put("restore",true);
        restore.set("previous",spec);
        ObjectNode files=built.files().deepCopy();
        restore.set("base",files);
        var restored=compiler.compile(restore,(step,log)->{});
        assertEquals(built.files(),restored.files());
        assertArrayEquals(built.zip(),restored.zip());
        files.put("src/fields.ts",Files.readString(root.resolve("backend/studio/templates/fields.ts")));
        assertThrows(IllegalArgumentException.class,()->compiler.compile(restore,(step,log)->{}));
        ((ObjectNode)spec.required("sage")).put("generatorVersion","studio-templates/2");
        assertThrows(IllegalArgumentException.class,()->compiler.compile(input,(step,log)->{}));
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
