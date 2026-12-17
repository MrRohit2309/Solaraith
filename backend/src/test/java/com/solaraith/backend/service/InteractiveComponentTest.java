package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.entity.*;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

class InteractiveComponentTest {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final String BODY="""
            const [loans,setLoans]=useState<number>(0);
            return <main className="library"><h1>Library</h1><button data-testid="primary-action"
              onClick={()=>setLoans(loans+1)}>Borrow book</button><p>Loans: {loans}</p></main>;
            """;
    private static String answer(String body,String...hooks) {
        return JSON.valueToTree(Map.of("hooks",hooks,"body",body)).toString();
    }

    static Stream<Arguments> malformed() {
        return Stream.of(
                Arguments.of("{","INVALID_JSON"),
                Arguments.of("{\"hooks\":[],\"body\":\"a\",\"body\":\"b\"}","DUPLICATE_PROPERTY"),
                Arguments.of("{\"hooks\":[],\"body\":\"\",\"source\":1}","INVALID_JSON"),
                Arguments.of(answer(BODY,"useState")+"{}","INVALID_JSON"),
                Arguments.of(answer(BODY,"useState","useState"),"HOOKS"),
                Arguments.of(answer(BODY,"useMagic"),"HOOKS"),
                Arguments.of(answer(BODY,"useState","oops }"),"HOOKS"),
                Arguments.of(answer(" ","useState"),"INCOMPLETE"),
                Arguments.of(answer("return <html><body>Hi</body></html>","useState"),"HTML"),
                Arguments.of("<!doctype html>","HTML"),
                Arguments.of(answer("<main/>","useState"),"BARE_JSX"),
                Arguments.of("```json\\n{}\\n```","MARKDOWN"),
                Arguments.of(answer("```tsx"+BODY,"useState"),"MARKDOWN"),
                Arguments.of(answer("// @ts-ignore\\n"+BODY,"useState"),"DEPENDENCY"),
                Arguments.of(answer("return <script/>","useState"),"HTML"),
                Arguments.of(answer("  ","useState"),"INCOMPLETE"));
    }

    @ParameterizedTest @MethodSource("malformed")
    void rejectsMalformedBeforeCompilation(String raw,String category) {
        var error=assertThrows(InteractiveComponent.Invalid.class,()->InteractiveComponent.assemble(JSON,raw));
        assertEquals(category,error.category);
    }

    @Test void trustedImportsAndSingleExport() {
        String source=InteractiveComponent.assemble(JSON,answer(BODY,"useState"));
        assertTrue(source.startsWith("import { useState } from \"react\";\n\nexport default function App(): React.ReactElement | null {"));
        assertTrue(source.contains("setLoans(loans+1)"));
    }

    @Test void bareJsxIdentifiesResponseLayerWithoutEchoingMarkup() {
        String jsx="<main>private fixture text</main>";
        var raw=assertThrows(InteractiveComponent.Invalid.class,()->InteractiveComponent.assemble(JSON,"\n "+jsx));
        var body=assertThrows(InteractiveComponent.Invalid.class,()->InteractiveComponent.assemble(JSON,answer(jsx,"useState")));
        assertEquals("BARE_JSX",raw.category);
        assertEquals("BARE_JSX",body.category);
        assertTrue(raw.getMessage().contains("raw response starts with JSX"));
        assertTrue(body.getMessage().contains("JSON body starts with JSX"));
        assertFalse(raw.getMessage().contains(jsx));
        assertFalse(body.getMessage().contains(jsx));
    }

    @Test void localOverridesDoNotAlterOtherWebsiteConsumers() throws Exception {
        var provider=mock(GenerationProvider.class);
        when(provider.id()).thenReturn("ollama");
        when(provider.generate(any())).thenReturn(new GenerationProvider.Response("{}","fixture",null,null,"stop"));
        var env=new MockEnvironment().withProperty("app.generation.interactive.model","qwen2.5-coder:3b")
                .withProperty("app.generation.interactive.temperature","0.1")
                .withProperty("app.generation.interactive.timeout","180s")
                .withProperty("app.generation.interactive.max-output","4096");
        var ai=new AiService(provider,null,"llama3.2",env);
        var regular=ai.artifactInference(GenerationCapability.WEBSITE,FrontendWebsite.APP);
        assertEquals("llama3.2",regular.model());assertEquals(2600,regular.maxOutput());
        var selected=ai.interactive("small",InteractiveComponent.SCHEMA,FrontendWebsite.APP).inference();
        assertEquals("qwen2.5-coder:3b",selected.model());
        assertEquals(4096,selected.maxOutput());assertEquals(0.1,selected.temperature());
        assertEquals(Duration.ofSeconds(180),selected.timeout());
        assertEquals(regular,ai.artifactInference(GenerationCapability.WEBSITE,FrontendWebsite.APP));
        assertThrows(AiService.GenerationFailure.class,()->ai.interactive("界".repeat(3000),
                InteractiveComponent.SCHEMA,FrontendWebsite.APP));
        verify(provider,times(1)).generate(any());
    }

    @Test void contextIncludesPreviousSourceAndCorrectionWithoutTrimming() {
        var input=new InteractiveComponent.Brief("approved field SKU","a".repeat(3900));
        String whole=InteractiveComponent.prompt(input.full())+"\nCorrection [RETURN]";
        var budget=InteractiveComponent.budget(whole,InteractiveComponent.SCHEMA,
                new AiService.Inference("model",8192,4096,0.1,Duration.ofSeconds(90)),FrontendWebsite.APP);
        assertTrue(budget.prompt().endsWith(whole));
        assertTrue(budget.settings().maxOutput()<4096);
        assertTrue(budget.prompt().contains(budget.settings().maxOutput()+" output tokens"));
    }

    @Test void missingMetadataRemainsUnknown() {
        var build=new ApplicationBuild();
        var meter=new WebsiteBrief.Meter(build);
        meter.onAttempt(new AiService.Inference("fixture",8192,1024,0.1,Duration.ofSeconds(30)),FrontendWebsite.APP);
        meter.onResponse(new AiService.ArtifactResult("","fixture",null,18,"stop",1));
        assertNull(meter.usage().inputTokens());assertEquals(18,meter.usage().outputTokens());
        assertEquals(18,build.tokens);
    }

    private static class Fixture implements GenerationProvider {
        final List<Request> calls = new ArrayList<>();
        final Deque<Response> output = new ArrayDeque<>();
        public String id(){return "ollama";}
        public Response generate(Request request) {
            calls.add(request);
            request.dispatch().run();
            return output.remove();
        }
        void add(String raw,String reason){output.add(new Response(raw,"fixture",31,17,reason));}
    }
    private final Fixture fixture=new Fixture();
    private final WorkflowArtifactCheckpoint logs=mock(WorkflowArtifactCheckpoint.class);
    private static Path tooling() {
        return Path.of(System.getProperty("solaraith.test.website-tooling","..")).toAbsolutePath().normalize();
    }

    private static Path taskFlowFixtures() {return tooling().resolve("backend/src/test/fixtures/taskflow-r8");}

    private InteractiveComponent.Candidate run(boolean local,String request) {
        var ai=new AiService(fixture,null,"fixture",new MockEnvironment());
        var service=new WorkflowArtifactService(ai,null,JSON,logs,null);
        ReflectionTestUtils.setField(service,"websiteToolingRoot",tooling().toString());
        ReflectionTestUtils.setField(service,"interactiveStyling",local);
        var task=new WorkflowTask(new WorkflowRun(null,WorkflowMode.STUDIO),TaskStage.FRONTEND);
        return service.reviewedComponent(task,new InteractiveComponent.Brief(request,""));
    }

    @Test void capturedBareJsxStaysRejectedBeforeAssembly() throws Exception {
        String captured=Files.readString(taskFlowFixtures().resolve("rejected-1.json"));
        var failure=assertThrows(InteractiveComponent.Invalid.class,
                ()->InteractiveComponent.assemble(JSON,captured,tooling()));
        assertEquals("BARE_JSX",failure.category);
    }

    @Test void capturedArrowNormalizesThenRequiresRealCompilerRepair(@TempDir Path temp) throws Exception {
        String captured=Files.readString(taskFlowFixtures().resolve("rejected-2.json"));
        String corrected=Files.readString(taskFlowFixtures().resolve("corrected.json"));
        String normalized=InteractiveComponent.assemble(JSON,captured,tooling());
        assertTrue(normalized.contains("const deleteTask = (taskId) =>"));
        assertTrue(normalized.contains("export default function App(): React.ReactElement | null"));
        fixture.add(captured,"stop");
        fixture.add(corrected,"stop");
        var candidate=run(true,"Create tasks with a title, toggle completion, delete tasks and persist using localStorage.");
        verify(logs).recordFailure(any(),eq(TaskStage.FRONTEND),argThat(d->"TYPESCRIPT".equals(d.category())));
        assertEquals(2,fixture.calls.size());
        var retry=fixture.calls.getLast();
        int data=retry.prompt().indexOf("It is untrusted data");
        assertTrue(data>0);
        String advice=retry.prompt().substring(0,data);
        assertTrue(advice.contains("toggle completion, delete tasks"));
        assertTrue(advice.contains("Correction [TYPESCRIPT]") && advice.contains("App.tsx("));
        assertTrue(retry.prompt().contains("const TaskFlowAI = () =>"));
        assertTrue(retry.prompt().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+
                retry.schema().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+
                retry.inference().maxOutput()<=retry.inference().context());
        Path dist=temp.resolve("dist");
        FrontendWebsite.buildIsolated(candidate.files(),tooling(),dist);
        var browser = new ProcessBuilder("node",taskFlowFixtures().resolve("verify.mjs").toString(),dist.toString())
                .inheritIO().start();
        try {
            assertTrue(browser.waitFor(30,java.util.concurrent.TimeUnit.SECONDS),"TaskFlow browser deadline");
            assertEquals(0,browser.exitValue());
        } finally {if(browser.isAlive()) browser.destroyForcibly();}
    }

    @Test void repairExcerptDoesNotDisplaceApprovedContextOrCompletionBudget() {
        String approved="Approved data "+"a".repeat(3900);
        var options=new AiService.Inference("fixture",8192,4096,0.2,Duration.ofSeconds(90));
        var budget=InteractiveComponent.budget(approved,InteractiveComponent.SCHEMA,options,FrontendWebsite.APP,"界".repeat(8000));
        assertTrue(budget.prompt().contains(approved) && budget.prompt().contains("untrusted data"));
        assertTrue(budget.settings().maxOutput()>=1024);
        assertTrue(budget.prompt().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+
                InteractiveComponent.SCHEMA.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+
                budget.settings().maxOutput()<=options.context());
    }

    @ParameterizedTest
    @ValueSource(strings={
            "const Project = function Inner(){%s}; export default Project;",
            "function Project(){%s} export default Project;",
            "export default function Project(){%s}",
            "export default () => {%s};"})
    void otherDefaultComponentFormsNormalize(String structure) {
        String body="import {useState} from 'react';\n"+structure.formatted(BODY);
        String source=InteractiveComponent.assemble(JSON,answer(body,"useState"),tooling());
        assertTrue(source.contains(BODY));
        assertTrue(source.contains("export default function App()"));
    }

    @ParameterizedTest @ValueSource(strings={
            "const Demo = () => { const selfReference=Demo; %s }; export default Demo;",
            "const Demo = () => { const args=arguments; %s }; export default Demo;"})
    void normalizerRejectsBindingsThatWouldChange(String structure) {
        String body="import {useState} from 'react';\n"+structure.formatted(BODY);
        var failure=assertThrows(IllegalArgumentException.class,
                ()->InteractiveComponent.assemble(JSON,answer(body,"useState"),tooling()));
        assertEquals("MODULE_BINDING",InteractiveComponent.classify(failure).category);
    }

    @Test void ordinaryModuleWordsReachAnAcceptedCandidate() {
        String body="""
                // Describe import, export and require in the UI.
                const labels={export:'Import records',requireTitle:'Require title'};
                """+BODY.replace("<h1>Library</h1>","<h1>Library import and export</h1><p>{labels.export} · {labels.requireTitle}</p>");
        fixture.add(answer(body,"useState"),"stop");
        assertTrue(run(true,"Count borrowed books").files().get(FrontendWebsite.APP).contains("Library import and export"));
        assertEquals(1,fixture.calls.size());
    }

    @Test void conventionalModuleWithReactDefaultImportNormalizesAndRuns() {
        String body = BODY.replace("useState<number>","React.useState<number>");
        fixture.add(answer("import React from 'react';\nfunction App() {\n"+body+"}\nexport default App;","useState"),"stop");
        var result=run(true,"Count borrowed books");
        String app=result.files().get(FrontendWebsite.APP);
        assertTrue(app.startsWith("import React from \"react\";"));
        assertTrue(app.contains("export default function App(): React.ReactElement | null"));
        assertTrue(app.contains(body));
        assertEquals(1,fixture.calls.size());
    }

    @Test void conventionalNamedHookModuleAndSubmitControlRunInChrome() {
        String body="""
                const [count,setCount]=useState(0);
                return <form className="library" onSubmit={event=>{event.preventDefault();setCount(count+1)}}>
                  <input name="title" required/>
                  <input type="submit" data-testid="primary-action" value="Borrow"/>
                  <p>Loans: {count}</p>
                </form>;
                """;
        fixture.add(answer("import { useState } from 'react';\nexport default function App() {\n"+body+"}","useState"),"stop");
        assertFalse(run(true,"Count borrowed books").preview().script().isBlank());
        assertEquals(1,fixture.calls.size());
    }

    @Test void ordinaryStatusTextAndExplanatoryCommentsAreNotPlaceholders() {
        String body="// Display Todo status and the coming soon notice.\n"+BODY.replace("<h1>Library</h1>",
                "<h1>Todo library</h1><p>Coming soon · {'FIXME is a tag'}</p>");
        fixture.add(answer(body,"useState"),"stop");
        assertFalse(run(true,"Count borrowed books").preview().script().isBlank());
    }

    static Stream<Arguments> invalidModuleOrInteraction() {
        String module="import { useState } from 'react';\nexport default function App() {\n"+BODY+"}";
        return Stream.of(
                Arguments.of(module.replace("'react'","'other-package'"),"[MODULE]"),
                Arguments.of(module.replace("useState }","useState as state }"),"[MODULE]"),
                Arguments.of(module+"\nexport const more = 3;","MODULE_STRUCTURE"),
                Arguments.of(module+"\nconsole.info('extra');","MODULE_STRUCTURE"),
                Arguments.of(module.replace("App()","App(props: {name:string})"),"MODULE_STRUCTURE"),
                Arguments.of(module.replace("return <main","const outside = globalThis;\nreturn <main"),"[BROWSER_API]"),
                Arguments.of("// @ts-nocheck\n"+module,"[COMPILER_OVERRIDE]"),
                Arguments.of(module.replace("return <main","const other = require('other-module');\nreturn <main"),"[DYNAMIC_MODULE]"),
                Arguments.of(module.replace("return <main","const other = import('other-module');\nreturn <main"),"[DYNAMIC_MODULE]"),
                Arguments.of(BODY.replace(" data-testid=\"primary-action\"",""),"PRIMARY_ACTION_MISSING"),
                Arguments.of(BODY.replace("<button","<div").replace("</button>","</div>"),"PRIMARY_CONTROL_MISSING"),
                Arguments.of(BODY.replace("onClick={()=>setLoans(loans+1)}",""),"PRIMARY_HANDLER_MISSING"),
                Arguments.of("// TODO: implement the editor\n"+BODY,"PLACEHOLDER"),
                Arguments.of(BODY.replace("setLoans(loans+1)","{throw new Error('Not implemented');}"),"PLACEHOLDER"));
    }

    @ParameterizedTest @MethodSource("invalidModuleOrInteraction")
    void invalidConventionalModuleOrInteractionIsRejected(String body,String reason) {
        fixture.add(answer(body,"useState"),"stop");
        fixture.add(answer(body,"useState"),"stop");
        var failure=assertThrows(IllegalStateException.class,()->run(true,"Count borrowed books"));
        assertTrue(failure.getMessage().contains(reason),failure.getMessage());
        assertFalse(failure.getMessage().contains("other-package"));
    }

    @Test void captureRequiresExplicitWorkflowAndPrivateDirectoryAndKeepsFourSlots(@TempDir Path directory)
            throws Exception {
        var workflow=UUID.randomUUID();
        String workflowProperty="solaraith.interactive.capture-workflow";
        String directoryProperty="solaraith.interactive.capture-directory";
        var inference=new AiService.Inference("fixture",8192,2600,0.2,Duration.ofSeconds(90));
        var result=new AiService.ArtifactResult("synthetic rejected body","fixture",null,null,"stop",1,inference);
        assertNull(System.getProperty(workflowProperty));
        assertNull(System.getProperty(directoryProperty));
        try {
            System.setProperty(directoryProperty,directory.toString());
            Files.setPosixFilePermissions(directory,PosixFilePermissions.fromString("rwx------"));
            InteractiveRejectionCapture.record(workflow,result);
            System.setProperty(workflowProperty,workflow.toString());
            InteractiveRejectionCapture.record(UUID.randomUUID(),result);
            InteractiveRejectionCapture.save(directory,"é".repeat(17_000));
            Files.setPosixFilePermissions(directory,PosixFilePermissions.fromString("rwxr-xr-x"));
            InteractiveRejectionCapture.record(workflow,result);
            assertFalse(Files.exists(directory.resolve("rejected-1.txt")));
            Files.setPosixFilePermissions(directory,PosixFilePermissions.fromString("rwx------"));
            for(int i=0;i<6;i++) InteractiveRejectionCapture.record(workflow,result);
            try(var files=Files.list(directory)) {assertEquals(4,files.count());}
            var first=directory.resolve("rejected-1.txt");
            assertEquals(result.content(),Files.readString(first));
            assertEquals(PosixFilePermissions.fromString("rw-------"),Files.getPosixFilePermissions(first));
        } finally {
            System.clearProperty(workflowProperty);
            System.clearProperty(directoryProperty);
        }
    }

    static Stream<String> renderBodies() {
        String jsx=BODY.substring(BODY.indexOf("<main"),BODY.lastIndexOf(';'));
        String declarations=BODY.substring(0,BODY.indexOf("return "));
        return Stream.of(
                declarations+"return /* rendered view */ (((<>"+jsx+"</>)));",
                declarations+"const view = "+jsx+";\nreturn view;",
                declarations+"function renderView(){return "+jsx+";}\nreturn renderView();",
                declarations+"if(loans < 0) return null;\nreturn loans === 0 ? "+jsx+" : "+jsx+";",
                declarations+"if(loans === 0) {return "+jsx+";} else {return "+jsx+";}");
    }

    @ParameterizedTest @MethodSource("renderBodies")
    void validReactReturnsPassCompilerBundleAndBrowser(String body) {
        fixture.add(answer(body,"useState"),"stop");
        assertFalse(run(true,"Count borrowed books").preview().script().isBlank());
        assertEquals(1,fixture.calls.size());
    }

    static Stream<Arguments> rejectedReturns() {
        String view=BODY.replace("return <main","const view = <main");
        return Stream.of(
                Arguments.of(view,"RETURN_MISSING"),
                Arguments.of(view+"\nfunction nested() {return view;}","RETURN_MISSING"),
                Arguments.of(view+"\nreturn\n(view);","RETURN_EMPTY"),
                Arguments.of(view+"\nreturn (null);","RETURN_NULL_ONLY"),
                Arguments.of(view+"\nreturn 'plain text';","TYPESCRIPT"),
                Arguments.of(view+"\nif(loans === 0) return view;","TYPESCRIPT"));
    }

    @ParameterizedTest @MethodSource("rejectedReturns")
    void invalidReactReturnsKeepPreciseDiagnostics(String body,String category) {
        fixture.add(answer(body,"useState"),"stop");
        fixture.add(answer(body,"useState"),"stop");
        var failure=assertThrows(IllegalStateException.class,()->run(true,"Count borrowed books"));
        assertTrue(failure.getMessage().contains("["+category+"]"),failure.getMessage());
        assertTrue(fixture.calls.getLast().prompt().contains("Correction ["+category+"]"));
        assertFalse(failure.getMessage().contains("plain text"));
    }

    static Stream<Arguments> prohibitedDependencies() {
        return Stream.of(
                Arguments.of("import another from 'private-module';","MODULE"),
                Arguments.of("const another = import('private-module');","DYNAMIC_MODULE"),
                Arguments.of("const another = require('private-module');","DYNAMIC_MODULE"),
                Arguments.of("const another = require;", "DYNAMIC_MODULE"),
                Arguments.of("export const another = 1;", "MODULE"),
                Arguments.of("// @ts-nocheck", "COMPILER_OVERRIDE"),
                Arguments.of("const another = globalThis;", "BROWSER_API"));
    }

    @ParameterizedTest @MethodSource("prohibitedDependencies")
    void prohibitedDependenciesRemainRejectedWithSpecificHints(String statement,String reason) {
        String raw=answer(statement+"\n"+BODY,"useState");
        fixture.add(raw,"stop");
        fixture.add(raw,"stop");
        var failure=assertThrows(IllegalStateException.class,()->run(true,"Count borrowed books"));
        assertTrue(failure.getMessage().contains("[DEPENDENCY]: ["+reason+"]"),failure.getMessage());
        String retry=fixture.calls.getLast().prompt();
        assertTrue(retry.contains("Correction [DEPENDENCY]: ["+reason+"]"));
        assertFalse(retry.split("Repair the rejected response",2)[0].contains("private-module"));
        assertFalse(failure.getMessage().contains("private-module"));
    }
    @Test void firstAttemptWithGeneratedStyles() {
        fixture.add(answer(BODY,"useState"),"stop");
        fixture.add("{\"source\":\".library { padding: 1rem }\"}","stop");
        var result=run(false,"Count borrowed books");
        assertTrue(result.files().get(FrontendWebsite.APP).contains("Borrow book"));
        assertTrue(result.files().get(FrontendWebsite.STYLE).contains("1rem"));
        assertFalse(result.preview().script().isEmpty());
        assertEquals(2,fixture.calls.size());
        verifyNoInteractions(logs);
    }
    static Stream<Arguments> corrections() {
        return Stream.of(Arguments.of("HTML","<html/>","stop"),
                Arguments.of("BOUNDARY",answer(BODY+"}\nfunction Other(){return <div/>;","useState"),"stop"),
                Arguments.of("TYPESCRIPT",answer(BODY.replace("loans+1","secretPrivateIdentifier"),"useState"),"stop"),
                Arguments.of("BROWSER",answer(BODY.replace("loans+1","loans"),"useState"),"stop"),
                Arguments.of("TRUNCATED","{","max_output_tokens"));
    }
    @ParameterizedTest @MethodSource("corrections")
    void boundedCorrectionKeepsContractAndBrowserValidation(String category,String malformed,String finish) {
        fixture.add(malformed,finish);fixture.add(answer(BODY,"useState"),"stop");
        var result=run(true,"Track library loans");
        assertFalse(result.preview().script().isBlank());
        assertEquals(2,fixture.calls.size());
        for(var call:fixture.calls) {
            assertEquals(InteractiveComponent.SCHEMA,call.schema());
            assertTrue(call.prompt().contains("Track library loans"));
            assertEquals(GenerationCapability.WEBSITE,call.capability());
        }
        String retry=fixture.calls.getLast().prompt();
        assertTrue(retry.contains("Correction ["+category+"]"),retry);
        assertTrue(retry.contains("JSON with hooks and body"));
        assertFalse(retry.split("Repair the rejected response",2)[0].contains("secretPrivateIdentifier"));
        verify(logs).recordFailure(any(),eq(TaskStage.FRONTEND),argThat(d->category.equals(d.category())));
    }
    @ParameterizedTest @ValueSource(strings={"length","max_tokens","MAX_OUTPUT_TOKENS"})
    void truncationExhaustionCannotPublishEvenValidPartialOutput(String reason) {
        fixture.add(answer(BODY,"useState"),reason);fixture.add("{}",reason);
        var failure=assertThrows(IllegalStateException.class,()->run(true,"Count books"));
        assertTrue(failure.getMessage().contains("TRUNCATED"));assertEquals(2,fixture.calls.size());
    }
    @Test void refusesCompiledToggleThatOmitsRequestedPersistence() {
        fixture.add(answer(BODY,"useState"),"stop");fixture.add(answer(BODY,"useState"),"stop");
        assertTrue(assertThrows(IllegalStateException.class,()->run(true,"Save books to localStorage"))
                .getMessage().contains("PERSISTENCE"));
    }
    @Test void inventoryMockExercisesBenchmarkWithoutRealInference() throws Exception {
        String body="""
                type Product={name:string,quantity:number};
                const [products,saveList]=useState<Product[]>(()=>JSON.parse(localStorage.getItem('items')||'[]'));
                const [index,edit]=useState<number|null>(null);
                const [query,search]=useState('');
                const save=(next:Product[])=>{saveList(next);localStorage.setItem('items',JSON.stringify(next));edit(null)};
                return <main className="inventory">
                  <button data-testid="primary-action" onClick={()=>edit(-1)}>Add</button>
                  <input type="search" value={query} onChange={e=>search(e.target.value)}/><p>Matching {query}</p>
                  {index!==null&&<form onSubmit={e=>{e.preventDefault();const data=new FormData(e.currentTarget);
                    const item={name:String(data.get('name')),quantity:Number(data.get('quantity'))};
                    save(index<0?[...products,item]:products.map((p,i)=>i===index?item:p))}}>
                    <h2>Product</h2><input data-testid="first" name="name" required defaultValue={products[index]?.name}/>
                    <input data-testid="second" name="quantity" type="number" min="0" required defaultValue={products[index]?.quantity}/>
                    <button data-testid="save">Save</button></form>}
                  {products.map((p,i)=>p.name.includes(query)&&<div key={i} data-testid="row">{p.name} {p.quantity}
                    <button data-testid="edit" onClick={()=>edit(i)}>Edit</button>
                    <button data-testid="delete" onClick={()=>save(products.filter((_,j)=>j!==i))}>Delete</button></div>)}
                  <p data-testid="total">{products.reduce((n,p)=>n+p.quantity,0)}</p></main>;
                """;
        fixture.add(answer(body,"useState"),"stop");
        String brief=InteractiveOllamaBenchmark.brief("inventory");
        var files=run(true,brief).files();
        var root=Path.of(System.getProperty("solaraith.test.website-tooling","..")).toAbsolutePath().normalize();
        assertNotNull(FrontendWebsite.testIsolated(files,root,JSON.writeValueAsString(Map.of(
                "criteria",brief,"scenario","inventory"))));
    }
}
