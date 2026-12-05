package com.bilicki.codejudge.submission.problem;

import java.util.UUID;

public record TestCaseResponse (
        UUID testCaseId,
        String input,
        String expectedOutput
) {
}
