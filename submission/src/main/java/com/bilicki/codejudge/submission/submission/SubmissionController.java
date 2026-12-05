package com.bilicki.codejudge.submission.submission;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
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
    public SubmissionResponse createSubmission(@PathVariable("id") UUID problemId, @RequestBody @Valid SubmissionRequest request) {
        return submissionService.createSubmission(problemId, request);
    }

    @GetMapping("/submissions/{id}")
    public SubmissionResponse getSubmission(@PathVariable UUID id) {
        return submissionService.getSubmission(id);
    }

    @GetMapping("/submissions")
    public List<SubmissionResponse> getAllSubmissions() {
        return submissionService.getAllSubmissions();
    }
}
