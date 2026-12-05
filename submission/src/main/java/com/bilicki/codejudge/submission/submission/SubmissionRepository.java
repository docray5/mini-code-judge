package com.bilicki.codejudge.submission.submission;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SubmissionRepository extends JpaRepository<Submission, UUID> {

    List<Submission> findAllByOrderByCreatedAtDesc();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Submission s
            SET s.status = SubmissionStatus.COMPLETED,
                s.verdict = :verdict,
                s.passedTests = :passedTests,
                s.totalTests = :totalTests,
                s.maxTestDurationMs = :maxTestDurationMs,
                s.errorMessage = :errorMessage,
                s.updatedAt = :updatedAt
            WHERE s.id = :id AND s.status = SubmissionStatus.QUEUED
            """)
    int completeIfQueued(
            @Param("id") UUID id,
            @Param("verdict") Verdict verdict,
            @Param("passedTests") Integer passedTests,
            @Param("totalTests") Integer totalTests,
            @Param("maxTestDurationMs") Long maxTestDurationMs,
            @Param("errorMessage") String errorMessage,
            @Param("updatedAt") Instant updatedAt
    );
}
