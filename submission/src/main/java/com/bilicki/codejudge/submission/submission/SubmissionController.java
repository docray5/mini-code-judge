package com.bilicki.codejudge.submission.submission;

import com.bilicki.codejudge.submission.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SubmissionController {
    private final SubmissionService submissionService;

    @PostMapping("/problems/{id}/submissions")
    @ResponseStatus(HttpStatus.CREATED)
    public SubmissionResponse createSubmission(
            @PathVariable("id") UUID problemId,
            @RequestBody @Valid SubmissionRequest request,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return submissionService.createSubmission(currentUser.userId(), problemId, request);
    }

    @GetMapping("/submissions/{id}")
    public SubmissionResponse getSubmission(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser currentUser) {
        return submissionService.getSubmission(id, currentUser.userId());
    }

    @GetMapping("/submissions")
    public List<SubmissionResponse> getAllSubmissions(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return submissionService.getAllSubmissions(currentUser.userId());
    }
}
