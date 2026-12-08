package com.bilicki.codejudge.submission.auth;

import java.util.UUID;

public record AuthenticatedUser(UUID userId, String username, Role role) { }
