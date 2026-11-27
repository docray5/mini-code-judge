package com.bilicki.codejudge.submission.submission;

import java.util.List;
import java.util.UUID;

public record JudgeRequest (
        UUID submissionId,
        String sourceCode,
        int timeLimitMs,
        List<TestCasePayload> testCases
) { }
