package com.bilicki.codejudge.submission.submission;

import java.time.Instant;
import java.util.UUID;

public record SubmissionResponse(
        UUID submissionId,
        UUID problemId,
        SubmissionStatus status,
        Verdict verdict,
        Integer passedTests,
        Integer totalTests,
        Long maxTestDurationMs,
        String errorMessage,
        Instant createdAt,
        Instant updatedAt
) {
}
