package com.solaraith.backend.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="application_builds", uniqueConstraints=@UniqueConstraint(columnNames={"project_id","release_number"}))
public class ApplicationBuild {
    @Id public UUID id = UUID.randomUUID();
    @Version public Long revision;
    @ManyToOne(fetch=FetchType.LAZY, optional=false)
    @JoinColumn(name="project_id", nullable=false)
    @OnDelete(action=OnDeleteAction.CASCADE)
    public Project project;
    // Only future orchestration may assign this link. Existing releases stay unlinked.
    @OneToOne(fetch=FetchType.LAZY)
    @JoinColumn(name="workflow_run_id", unique=true, updatable=false)
    private WorkflowRun workflowRun;

    public WorkflowRun getWorkflowRun() { return workflowRun; }

    public void linkWorkflow(WorkflowRun run) {
        if (workflowRun != null || revision != null || !active() || number != null ||
                run == null || run.getMode() != WorkflowMode.STUDIO || project == null ||
                !project.isStudio() || project.getId() == null || run.getProject() == null ||
                !project.getId().equals(run.getProject().getId())) {
            throw new IllegalArgumentException("Expected a new Studio attempt and its own project workflow.");
        }
        workflowRun = run;
    }

    public UUID parentId;
    public UUID restoredFrom;
    @Column(name="release_number") public Integer number;
    public Instant created = Instant.now();
    public Instant finished;
    public String status = "QUEUED";
    public String generator;
    public int allowance;
    public int attempts;
    public int tokens;
    @Column(columnDefinition="text") public String prompt;
    @Column(columnDefinition="text") public String stages = "[]";
    @Column(columnDefinition="text") public String summary;
    @Column(columnDefinition="text") public String specification;
    @Column(columnDefinition="text") public String changed;
    @Column(columnDefinition="text") public String files;
    @Column(columnDefinition="text") public String preview;
    @Column(columnDefinition="bytea") public byte[] archive;

    public boolean active() { return finished == null; }
}
