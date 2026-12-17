package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Synthetic version-pinned inputs. Exercises restoration without touching the user's releases. */
class InteractiveCompatibilityTest {
    @ParameterizedTest @ValueSource(ints={1,2,3})
    void previousSourceAndZipRoundTrip(int version) throws Exception {
        var root=Path.of(System.getProperty("solaraith.test.website-tooling","..")).toAbsolutePath().normalize();
        var json=new ObjectMapper();
        var compiler=new StudioCompiler(json,root.toString());
        String key="7af1433b-7114-48af-8b36-295dc1c64035";
        String prompt=switch(version) {
            case 1 -> "Track samples with name, quantity and status.";
            case 2 -> """
                    Preset: inventory
                    Field: {"id":"records-0-f0","name":"Product name","required":true,"constraints":{"type":"text","minLength":1,"maxLength":120}}
                    Add a SKU field
                    """;
            default -> "Preset: inventory\nAdd a SKU field";
        };
        var draft=compiler.plan(json.createObjectNode().put("key",key).put("name","Synthetic records")
                .put("reviewStage","REQUIREMENT").put("prompt",prompt));
        var design=json.createObjectNode().put("reviewStage","ARCHITECTURE");
        design.set("approved",draft);
        var spec=compiler.plan(design).required("specification");
        assertEquals("studio-templates/"+version,spec.at("/sage/generatorVersion").asText());
        var input=json.createObjectNode().put("key",key);
        input.set("approvedSpecification",spec);
        var source=compiler.compile(input,(step,log)->{});
        var restore=json.createObjectNode().put("key",key).put("restore",true);
        restore.set("previous",spec);
        restore.set("base",source.files());
        var result=compiler.compile(restore,(step,log)->{});
        assertEquals(spec,result.spec());
        assertEquals(source.files(),result.files());
        assertArrayEquals(source.zip(),result.zip());
        System.out.println("Synthetic restore v"+version+" source="+AgentArtifactStore.sha256(source.files().toString())
                +" zip="+AgentArtifactStore.sha256(source.zip()));
    }
}
