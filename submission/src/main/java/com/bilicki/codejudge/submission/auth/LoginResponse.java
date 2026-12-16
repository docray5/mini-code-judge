package com.bilicki.codejudge.submission.auth;

public record LoginResponse (
        String accessToken,
        long expiresIn
) { }
