package com.bilicki.codejudge.submission.problem;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Table(name = "test_cases")
@NoArgsConstructor
@Entity
@Getter
public class TestCase {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @JoinColumn(name = "problem_id", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Problem problem;

    @Column(nullable = false)
    private String input;

    @Column(name = "expected_output", nullable = false)
    private String expectedOutput;

    @Column(name = "is_sample", nullable = false)
    private boolean isSample;

    @Column(name = "order_index", nullable = false)
    private int orderIndex;

    public TestCase(Problem problem, String input, String expectedOutput, boolean isSample, int orderIndex) {
        this.problem = problem;
        this.input = input;
        this.expectedOutput = expectedOutput;
        this.isSample = isSample;
        this.orderIndex = orderIndex;
    }
}
