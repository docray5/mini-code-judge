package com.bilicki.codejudge.submission.problem;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Table(name = "problems")
@NoArgsConstructor
@Entity
@Getter
public class Problem {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false)
    private String statement;

    @Column(name = "time_limit_ms", nullable = false)
    private int timeLimitMs;

    @Column(name = "created_at", updatable = false, nullable = false)
    private Instant createdAt = Instant.now();

    public Problem(String title, String statement, int timeLimitMs) {
        this.title = title;
        this.statement = statement;
        this.timeLimitMs = timeLimitMs;
    }
}
