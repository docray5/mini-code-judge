package com.bilicki.codejudge.submission.auth;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "test-secret-key-that-is-at-least-32-bytes-long!";
    private static final String OTHER_SECRET = "another-secret-key-that-is-also-32-bytes-long!!";

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        var properties = new JwtProperties(SECRET, Duration.ofHours(1));
        jwtService = new JwtService(properties);
    }

    @Test
    void generateAndParseToken_validUser_roundTripsClaims() {
        UUID userId = UUID.randomUUID();
        User user = createUser(userId, "alice", Role.USER);

        String token = jwtService.generateToken(user);
        AuthenticatedUser parsed = jwtService.parseToken(token);

        assertThat(parsed.userId()).isEqualTo(userId);
        assertThat(parsed.username()).isEqualTo("alice");
        assertThat(parsed.role()).isEqualTo(Role.USER);
    }

    @Test
    void generateAndParseToken_adminUser_preservesAdminRole() {
        UUID adminId = UUID.randomUUID();
        User admin = createUser(adminId, "admin", Role.ADMIN);

        String token = jwtService.generateToken(admin);
        AuthenticatedUser parsed = jwtService.parseToken(token);

        assertThat(parsed.userId()).isEqualTo(adminId);
        assertThat(parsed.role()).isEqualTo(Role.ADMIN);
    }

    @Test
    void parseToken_expiredToken_throwsExpiredJwtException() {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Instant past = Instant.now().minusSeconds(60);

        String expiredToken = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("username", "alice")
                .claim("role", Role.USER.name())
                .issuedAt(Date.from(past.minusSeconds(3600)))
                .expiration(Date.from(past))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        assertThatThrownBy(() -> jwtService.parseToken(expiredToken))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void parseToken_tamperedSignature_throwsSignatureException() {
        User user = createUser(UUID.randomUUID(), "alice", Role.USER);
        String token = jwtService.generateToken(user);

        String[] parts = token.split("\\.");
        char flipped = parts[2].charAt(0) == 'a' ? 'b' : 'a';
        String tamperedToken = parts[0] + "." + parts[1] + "." + flipped + parts[2].substring(1);

        assertThatThrownBy(() -> jwtService.parseToken(tamperedToken))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    void parseToken_signedWithDifferentSecret_throwsSignatureException() {
        JwtService otherService = new JwtService(new JwtProperties(OTHER_SECRET, Duration.ofHours(1)));
        User user = createUser(UUID.randomUUID(), "alice", Role.USER);
        String tokenFromOtherKey = otherService.generateToken(user);

        assertThatThrownBy(() -> jwtService.parseToken(tokenFromOtherKey))
                .isInstanceOf(SignatureException.class);
    }

    @Test
    void parseToken_malformedToken_throwsJwtException() {
        assertThatThrownBy(() -> jwtService.parseToken("not.a.jwt"))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void jwtProperties_shortOrNullSecret_throwsIllegalStateException() {
        assertThatThrownBy(() -> new JwtProperties("too-short", Duration.ofHours(1)))
                .isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> new JwtProperties(null, Duration.ofHours(1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void jwtProperties_nonPositiveExpiration_throwsIllegalStateException() {
        assertThatThrownBy(() -> new JwtProperties(SECRET, Duration.ZERO))
                .isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> new JwtProperties(SECRET, Duration.ofSeconds(-5)))
                .isInstanceOf(IllegalStateException.class);
    }

    private static User createUser(UUID id, String username, Role role) {
        User user = new User(username, "hashed-password", role);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
