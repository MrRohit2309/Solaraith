package com.solaraith.backend.controller;

import com.fasterxml.jackson.databind.*;
import com.solaraith.backend.repository.ApplicationBuildRepository;
import com.solaraith.backend.security.UserPrincipal;
import com.solaraith.backend.service.StudioService;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.*;

@RestController
@RequestMapping("/projects/{project}/builds")
public class StudioController {
    private final StudioService studio;
    private final ObjectMapper mapper;
    public StudioController(StudioService studio,ObjectMapper mapper) {this.studio=studio;this.mapper=mapper;}

    @GetMapping
    public List<ApplicationBuildRepository.Info> list(@PathVariable UUID project,@AuthenticationPrincipal UserPrincipal user) {
        return studio.history(project,user.getId());
    }
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public StudioService.Submission submit(@PathVariable UUID project,@RequestBody StudioService.Request request,
                                           @AuthenticationPrincipal UserPrincipal user) {
        return studio.submitWithStatus(project,user.getId(),request);
    }
    @PostMapping("/{id}/authorize")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public StudioService.Submission authorizeAndStart(@PathVariable UUID project,@PathVariable UUID id,
            @RequestBody StudioService.RemoteAuthorization authorization,
            @AuthenticationPrincipal UserPrincipal user) {
        return studio.authorizeAndStart(project,id,user.getId(),authorization);
    }
    @PostMapping("/{id}/cancel")
    public Map<String,UUID> cancel(@PathVariable UUID project,@PathVariable UUID id,@AuthenticationPrincipal UserPrincipal user) {
        studio.cancel(project,id,user.getId());
        return Map.of("id",id);
    }
    @PostMapping("/{id}/resume-frontend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public StudioService.Submission resumeFrontend(@PathVariable UUID project,@PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal user) {
        return studio.prepareFrontendRecovery(project,id,user.getId());
    }
    @GetMapping("/{id}/source")
    public JsonNode source(@PathVariable UUID project,@PathVariable UUID id,@AuthenticationPrincipal UserPrincipal user) throws IOException {
        return mapper.readTree(studio.get(project,id,user.getId()).files);
    }
    @GetMapping("/{id}/preview")
    public JsonNode preview(@PathVariable UUID project,@PathVariable UUID id,@AuthenticationPrincipal UserPrincipal user) throws IOException {
        return mapper.readTree(studio.get(project,id,user.getId()).preview);
    }
    @GetMapping("/{id}/zip")
    public ResponseEntity<byte[]> download(@PathVariable UUID project,@PathVariable UUID id,@AuthenticationPrincipal UserPrincipal user) {
        var version=studio.get(project,id,user.getId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType("application/zip"))
            .header("Content-Disposition","attachment; filename=application-v1."+(version.number-1)+".zip").body(version.archive);
    }
}
