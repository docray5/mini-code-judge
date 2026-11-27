package com.bilicki.codejudge.submission.submission;

import jakarta.validation.constraints.NotBlank;

public record SubmissionRequest(
        @NotBlank(message = "Source code must not be blank")
        String sourceCode
) { }
