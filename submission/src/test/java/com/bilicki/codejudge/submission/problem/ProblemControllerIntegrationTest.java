package com.bilicki.codejudge.submission.problem;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class ProblemControllerIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbitMq = new RabbitMQContainer("rabbitmq:4-alpine");

    @Autowired
    private ProblemController problemController;

    @Autowired
    private ProblemRepository problemRepository;

    @Autowired
    private TestCaseRepository testCaseRepository;

    @AfterEach
    void tearDown() {
        testCaseRepository.deleteAll();
        problemRepository.deleteAll();
    }

    @Test
    void getProblemDetails_returnsOnlySampleTestsOrderedByOrderIndex() {
        Problem target = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        Problem other = problemRepository.save(new Problem("Other", "Other problem", 1000));

        TestCase sampleSecond = new TestCase(target, "10 20", "30", true, 2);
        TestCase hidden = new TestCase(target, "999 1", "1000", false, 3);
        TestCase sampleFirst = new TestCase(target, "1 2", "3", true, 1);
        TestCase otherSample = new TestCase(other, "5 5", "10", true, 1);
        testCaseRepository.saveAll(List.of(sampleSecond, hidden, sampleFirst, otherSample));

        DetailedProblemResponse response = problemController.getProblemDetails(target.getId());

        assertThat(response.problemId()).isEqualTo(target.getId());
        assertThat(response.title()).isEqualTo("A + B");
        assertThat(response.statement()).isEqualTo("Add two integers");
        assertThat(response.timeLimitMs()).isEqualTo(1500);
        assertThat(response.sampleTests()).containsExactly(
                new TestCaseResponse(sampleFirst.getId(), "1 2", "3"),
                new TestCaseResponse(sampleSecond.getId(), "10 20", "30")
        );
    }
}
