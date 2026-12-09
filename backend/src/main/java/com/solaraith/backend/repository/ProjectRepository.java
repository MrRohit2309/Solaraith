package com.solaraith.backend.repository;

import com.solaraith.backend.entity.Project;
import com.solaraith.backend.entity.ProjectStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProjectRepository extends JpaRepository<Project, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from Project p where p.id = :id and p.user.id = :userId")
    Optional<Project> lockOwned(UUID id, UUID userId);
    List<Project> findByUserId(UUID userId);
    List<Project> findByStatus(ProjectStatus status);
    Optional<Project> findByIdAndUserId(UUID id, UUID userId);
    long deleteByIdAndUserId(UUID id, UUID userId);
}
