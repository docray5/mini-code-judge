package com.bilicki.codejudge.submission.problem;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TestCaseRepository extends JpaRepository<TestCase, UUID> {
    List<TestCase> findByProblemIdAndIsSampleTrueOrderByOrderIndexAsc(UUID problemId);
    List<TestCase> findByProblemIdOrderByOrderIndexAsc(UUID problemId);
}
