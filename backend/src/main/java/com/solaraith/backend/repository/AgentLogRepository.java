package com.solaraith.backend.repository;

import com.solaraith.backend.entity.AgentLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AgentLogRepository extends JpaRepository<AgentLog, UUID> {
    List<AgentLog> findByAgentId(UUID agentId);
    List<AgentLog> findByWorkflowTaskId(UUID workflowTaskId);
    List<AgentLog> findByWorkflowTaskIdOrderByTimestampAsc(UUID workflowTaskId);
}
