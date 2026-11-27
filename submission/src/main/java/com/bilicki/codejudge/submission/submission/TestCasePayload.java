package com.bilicki.codejudge.submission.submission;

import java.util.UUID;

public record TestCasePayload (
        UUID id,
        String input,
        String expectedOutput,
        boolean isSample
) { }
