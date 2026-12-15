package com.solaraith.backend.service;

import static com.solaraith.backend.service.AgentArtifact.*;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.entity.TaskStatus;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Private, synchronous store. No web controller, filesystem writes or delivery repository. */
@Service
class AgentArtifactStore {
    record Scope(UUID owner, UUID project, UUID build, UUID workflow) {}
    private static final String SCOPE = """
            FROM application_builds b JOIN projects p ON p.id=b.project_id
            JOIN workflow_runs w ON w.id=b.workflow_run_id AND w.project_id=p.id
            JOIN workflow_tasks t ON t.workflow_run_id=w.id
            WHERE p.user_id=? AND p.id=? AND b.id=? AND w.id=? AND p.studio AND w.mode='STUDIO'
            """;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    AgentArtifactStore(JdbcTemplate db, ObjectMapper mapper) {
        this.db = db;
        this.json = mapper.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }

    @Transactional
    public Ref append(Scope s, UUID task, Entry entry) {
        return append(s, task, entry, null);
    }

    @Transactional
    public Ref append(Scope s, UUID task, Entry entry, UUID revision) {
        var type = entry.type();
        var ids = db.queryForList("SELECT t.id " + SCOPE + """
                AND t.id=? AND t.stage=? AND t.status=? AND w.status='RUNNING'
                AND b.finished IS NULL AND b.release_number IS NULL AND b.status='RUNNING'
                FOR UPDATE OF w,b,t
                """, UUID.class, s.owner(), s.project(), s.build(), s.workflow(), task, type.producer.name(),
                entry.validation()==Validation.DEFERRED?TaskStatus.DEFERRED.name():TaskStatus.RUNNING.name());
        if (ids.size() != 1) throw missing();
        verifyInputs(s, entry, new HashMap<>());
        var content = encode(entry.output());
        var ref = new Ref(UUID.randomUUID(), type, sha256(content));
        String revisionColumn = revision == null ? "" : ",stage_revision_id";
        String revisionValue = revision == null ? "" : ",?";
        String insert = """
                INSERT INTO workflow_agent_artifacts
                (id,build_id,workflow_run_id,task_id,producing_agent,artifact_type,schema_version,
                 inputs,output_content,output_sha256,generation_method,validation_result,
                 started_at,finished_at,diagnostic,ai_usage%s)
                VALUES (?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,?,?,?::jsonb%s)
                """.formatted(revisionColumn, revisionValue);
        var args = new ArrayList<Object>(Arrays.asList(ref.id(), s.build(), s.workflow(), task, type.producer.name(), type.file, VERSION,
                encode(entry.inputs()), content, ref.sha256(), entry.method().name(), entry.validation().name(),
                Timestamp.from(entry.started()), Timestamp.from(entry.finished()),
                entry.diagnostic() == null ? null : entry.diagnostic().name(),
                entry.usage() == null ? null : encode(entry.usage())));
        if (revision != null) args.add(revision);
        db.update(insert,args.toArray());
        return ref;
    }

    @Transactional(readOnly = true)
    public Entry read(Scope scope, Ref ref) {
        return load(scope, ref, new HashMap<>());
    }

    @Transactional(readOnly = true)
    public Ref find(Scope scope, Type type) {
        var rows=db.query("SELECT id,output_sha256 FROM workflow_agent_artifacts WHERE build_id=? AND workflow_run_id=? AND artifact_type=?",
                (rs,n)->new Ref(rs.getObject("id",UUID.class),type,rs.getString("output_sha256")),
                scope.build(),scope.workflow(),type.file);
        if(rows.size()!=1) throw missing();
        read(scope,rows.getFirst());
        return rows.getFirst();
    }

    @Transactional(readOnly = true)
    public Set<Type> existingTypes(Scope scope) {
        var files = db.queryForList("SELECT a.artifact_type FROM workflow_agent_artifacts a WHERE a.task_id IN (SELECT t.id "
                + SCOPE + ") AND a.build_id=? AND a.workflow_run_id=?",
                String.class, scope.owner(), scope.project(), scope.build(), scope.workflow(),
                scope.build(), scope.workflow());
        var found = EnumSet.noneOf(Type.class);
        for (String file : files) {
            Type matched = Arrays.stream(Type.values()).filter(type -> type.file.equals(file))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("Invalid internal artifact."));
            found.add(matched);
        }
        return Set.copyOf(found);
    }

    private Entry load(Scope s, Ref ref, Map<Ref,Entry> verified) {
        if (verified.containsKey(ref)) return verified.get(ref);
        var rows = db.query("SELECT a.* FROM workflow_agent_artifacts a WHERE a.task_id IN (SELECT t.id "
                + SCOPE + " AND t.stage=?) AND a.build_id=? AND a.workflow_run_id=? AND a.id=? AND a.artifact_type=?",
                (rs, n) -> {
                    String output = rs.getString("output_content");
                    check(rs.getInt("schema_version") == VERSION && ref.sha256().equals(rs.getString("output_sha256"))
                            && ref.sha256().equals(sha256(output)));
                    String code = rs.getString("diagnostic");
                    String usage = rs.getString("ai_usage");
                    return new Entry(ref.type(), List.of(decode(rs.getString("inputs"), Ref[].class)),
                            decode(output, ref.type().payload), Method.valueOf(rs.getString("generation_method")),
                            Validation.valueOf(rs.getString("validation_result")),
                            rs.getTimestamp("started_at").toInstant(), rs.getTimestamp("finished_at").toInstant(),
                            code == null ? null : Diagnostic.valueOf(code), usage == null ? null : decode(usage, Usage.class));
                }, s.owner(), s.project(), s.build(), s.workflow(), ref.type().producer.name(),
                s.build(), s.workflow(), ref.id(), ref.type().file);
        if (rows.size() != 1) throw missing();
        var entry = rows.getFirst();
        verifyInputs(s, entry, verified);
        verified.put(ref, entry);
        return entry;
    }

    private void verifyInputs(Scope s, Entry entry, Map<Ref,Entry> verified) {
        // The contract graph is acyclic. A failed or stale ancestor invalidates the handoff.
        for (Ref ref : entry.inputs()) {
            Entry upstream = load(s, ref, verified);
            check(upstream.validation() != Validation.FAILED);
            if (upstream.output() instanceof Plan plan &&
                    (entry.type() == Type.BACKEND || entry.type() == Type.DATABASE)) {
                check(plan.deferred().contains(entry.type().producer) == (entry.validation() == Validation.DEFERRED));
            }
        }
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalArgumentException("Invalid internal artifact."); }
    }
    private <T> T decode(String value, Class<T> type) {
        try { return json.readValue(value, type); }
        catch (JsonProcessingException e) { throw new IllegalArgumentException("Invalid internal artifact."); }
    }
    static String sha256(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }
    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Agent artifact or active task unavailable.");
    }
}
