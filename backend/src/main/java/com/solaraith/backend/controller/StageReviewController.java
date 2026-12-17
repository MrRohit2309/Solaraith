package com.solaraith.backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.solaraith.backend.security.UserPrincipal;
import com.solaraith.backend.service.StageReviewService;
import com.solaraith.backend.service.StudioService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/projects/{project}/builds")
public class StageReviewController {
    private final StageReviewService reviews;
    public StageReviewController(StageReviewService reviews) {this.reviews=reviews;}
    @PostMapping("/reviews")
    public StudioService.Submission start(@PathVariable UUID project,@AuthenticationPrincipal UserPrincipal user,
                                           @RequestBody StageReviewService.Start body) {
        return reviews.start(project,user.getId(),body);
    }
    @GetMapping("/reviews/summary")
    public List<StageReviewService.Summary> summary(@PathVariable UUID project,@RequestParam UUID workflow,
                                                    @AuthenticationPrincipal UserPrincipal user) {
        return reviews.summary(project,workflow,user.getId());
    }
    @GetMapping("/{build}/review")
    public Map<String,Object> details(@PathVariable UUID project,@PathVariable UUID build,@AuthenticationPrincipal UserPrincipal user) {
        return reviews.details(project,build,user.getId());
    }
    @GetMapping("/{build}/review/revisions/{id}")
    public JsonNode revision(@PathVariable UUID project,@PathVariable UUID build,@PathVariable UUID id,
                             @AuthenticationPrincipal UserPrincipal user) {
        return reviews.candidate(project,build,user.getId(),id,null);
    }
    @GetMapping("/{build}/review/revisions/{id}/{field:source|preview}")
    public JsonNode candidate(@PathVariable UUID project,@PathVariable UUID build,@PathVariable UUID id,@PathVariable String field,
                              @AuthenticationPrincipal UserPrincipal user) {
        return reviews.candidate(project,build,user.getId(),id,field);
    }
    @GetMapping("/{build}/review/revisions/{id}/impact")
    public StageReviewService.Impact impact(@PathVariable UUID project,@PathVariable UUID build,@PathVariable UUID id,
                                           @AuthenticationPrincipal UserPrincipal user) {
        return reviews.impact(project,build,user.getId(),id);
    }
    @PostMapping("/{build}/review/recover")
    public Map<String,UUID> recover(@PathVariable UUID project,@PathVariable UUID build,
                                   @RequestBody StageReviewService.Recover request,@AuthenticationPrincipal UserPrincipal user) {
        reviews.recover(project,build,user.getId(),request);
        return Map.of("requestId",request.requestId());
    }

    @PostMapping("/{build}/review/{action:approve|changes|retry|reopen|cancel|resume|authorize}")
    public Map<String,UUID> decide(@PathVariable UUID project,@PathVariable UUID build,@PathVariable String action,
                                   @RequestBody StageReviewService.Decision decision,@AuthenticationPrincipal UserPrincipal user) {
        reviews.decide(project,build,user.getId(),action,decision);
        return Map.of("requestId",decision.requestId());
    }
}
