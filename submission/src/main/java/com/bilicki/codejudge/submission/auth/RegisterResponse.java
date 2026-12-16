package com.bilicki.codejudge.submission.auth;

import java.util.UUID;

public record RegisterResponse(
        UUID userId,
        String username
) { }
