package com.bilicki.codejudge.submission.auth;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("jwt")
public record JwtProperties(@NotNull String secret, @Positive @NotNull Duration expiration) {
}
