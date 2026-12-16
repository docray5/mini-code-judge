package com.bilicki.codejudge.submission.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Username is required")
        @Size(min = 3, max = 50, message = "Username must be between 3 and 50 characters")
        String username,

        @Size(min = 8, max = 72, message = "Password must be at least 8 characters")
        @NotBlank(message = "Password is required")
        String password
){ }
