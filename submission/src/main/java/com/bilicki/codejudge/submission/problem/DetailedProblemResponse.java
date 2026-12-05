package com.bilicki.codejudge.submission.problem;

import java.util.List;
import java.util.UUID;

public record DetailedProblemResponse(
        UUID problemId,
        String title,
        String statement,
        int timeLimitMs,
        List<TestCaseResponse> sampleTests
) {
}
