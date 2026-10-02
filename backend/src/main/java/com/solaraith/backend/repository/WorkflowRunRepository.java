package com.solaraith.backend.repository;

import com.solaraith.backend.entity.WorkflowRun;
import com.solaraith.backend.entity.WorkflowStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface WorkflowRunRepository extends JpaRepository<WorkflowRun, UUID> {
    List<WorkflowRun> findByProjectId(UUID projectId);
    List<WorkflowRun> findByProjectIdAndStatus(UUID projectId, WorkflowStatus status);
}
