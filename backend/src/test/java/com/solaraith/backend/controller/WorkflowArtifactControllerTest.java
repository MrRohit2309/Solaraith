package com.solaraith.backend.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.solaraith.backend.entity.Project;
import com.solaraith.backend.entity.WorkflowMode;
import com.solaraith.backend.entity.WorkflowRun;
import com.solaraith.backend.entity.WorkflowStatus;
import com.solaraith.backend.service.WebsitePreview;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.ProjectRepository;
import com.solaraith.backend.repository.WorkflowRunRepository;
import com.solaraith.backend.security.UserPrincipal;
import com.solaraith.backend.service.WorkflowArtifactService;
import com.solaraith.backend.service.WorkflowServiceImpl;
import org.junit.jupiter.api.Test;

class WorkflowArtifactControllerTest {
    @Test
    void crossAccountRequestsCannotBrowseOrDownloadArtifacts() {
        var projectId = UUID.randomUUID();
        var runId = UUID.randomUUID();
        var visitorId = UUID.randomUUID();
        var visitor = new UserPrincipal(visitorId, "visitor", "visitor@example.test", "unused", List.of());
        var projects = mock(ProjectRepository.class);
        var runs = mock(WorkflowRunRepository.class);
        var artifacts = mock(WorkflowArtifactService.class);
        when(projects.findByIdAndUserId(projectId, visitorId)).thenReturn(Optional.empty());
        var workflow = new WorkflowServiceImpl(runs, null, projects, null, null, artifacts);
        var controller = new WorkflowArtifactController(workflow, artifacts);

        assertThrows(ResourceNotFoundException.class, () -> controller.list(projectId, runId, visitor));
        assertThrows(ResourceNotFoundException.class, () -> controller.download(projectId, runId, visitor));

        assertThrows(ResourceNotFoundException.class, () -> controller.preview(projectId, runId, visitor));

        verifyNoInteractions(runs, artifacts);
    }
    @Test
    void previewRequiresCompletedWebsiteWorkflowAndMatchingOwnedProject() throws Exception {
        var owner = new UserPrincipal(UUID.randomUUID(), "owner", "owner@example.test", "unused", List.of());
        var project = new Project();
        project.setId(UUID.randomUUID());
        var another = new Project();
        another.setId(UUID.randomUUID());
        var website = new WorkflowRun(project, WorkflowMode.FRONTEND_FIRST);
        website.setId(UUID.randomUUID());
        var fullStack = new WorkflowRun(project);
        fullStack.setId(UUID.randomUUID());
        fullStack.setStatus(WorkflowStatus.COMPLETED);

        var projects = mock(ProjectRepository.class);
        var runs = mock(WorkflowRunRepository.class);
        var artifacts = mock(WorkflowArtifactService.class);
        when(projects.findByIdAndUserId(project.getId(), owner.getId())).thenReturn(Optional.of(project));
        when(projects.findByIdAndUserId(another.getId(), owner.getId())).thenReturn(Optional.of(another));
        when(runs.findById(website.getId())).thenReturn(Optional.of(website));
        when(runs.findById(fullStack.getId())).thenReturn(Optional.of(fullStack));
        var controller = new WorkflowArtifactController(
                new WorkflowServiceImpl(runs, null, projects, null, null, artifacts), artifacts);

        assertThrows(ResourceNotFoundException.class, () -> controller.preview(project.getId(), website.getId(), owner));
        assertThrows(ResourceNotFoundException.class, () -> controller.preview(project.getId(), fullStack.getId(), owner));
        website.setStatus(WorkflowStatus.COMPLETED);
        assertThrows(ResourceNotFoundException.class, () -> controller.preview(another.getId(), website.getId(), owner));
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/projects/{project}/workflows/{workflow}/artifacts/website-preview/assets/app.js",
                        project.getId(), website.getId()))
                .andExpect(status().isNotFound());
        verifyNoInteractions(artifacts);

        when(artifacts.websitePreview(project.getId(), website.getId()))
                .thenThrow(new ResourceNotFoundException("Missing preview"));
        assertThrows(ResourceNotFoundException.class, () -> controller.preview(project.getId(), website.getId(), owner));
        var bundle = new WebsitePreview("YWJj", "eHl6");
        org.mockito.Mockito.doReturn(bundle).when(artifacts).websitePreview(project.getId(), website.getId());
        var response = controller.preview(project.getId(), website.getId(), owner);
        assertEquals(bundle, response.getBody());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals("application/json", response.getHeaders().getContentType().toString());
        assertEquals("nosniff", response.getHeaders().getFirst("X-Content-Type-Options"));
    }
}
