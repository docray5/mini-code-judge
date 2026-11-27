package com.bilicki.codejudge.submission.problem;

import java.util.UUID;

public record ProblemResponse(
        UUID problemId,
        String title,
        int timeLimitMs
) { }
