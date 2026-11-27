package com.bilicki.codejudge.submission.submission;

import com.bilicki.codejudge.submission.common.ResourceNotFoundException;
import com.bilicki.codejudge.submission.problem.Problem;
import com.bilicki.codejudge.submission.problem.ProblemRepository;
import com.bilicki.codejudge.submission.problem.TestCase;
import com.bilicki.codejudge.submission.problem.TestCaseRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

@SpringBootTest
@Testcontainers
class SubmissionServiceIntegrationTest {
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbitMq = new RabbitMQContainer("rabbitmq:4-alpine");

    @Autowired
    private SubmissionService submissionService;

    @Autowired
    private SubmissionRepository submissionRepository;

    @Autowired
    private ProblemRepository problemRepository;

    @Autowired
    private TestCaseRepository testCaseRepository;

    @MockitoSpyBean
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Value("${judge.queues.requests}")
    private String requestsQueue;

    @BeforeEach
    void setUp() {
        reset(rabbitTemplate);
        amqpAdmin.purgeQueue(requestsQueue, false);
    }

    @AfterEach
    void tearDown() {
        submissionRepository.deleteAll();
        testCaseRepository.deleteAll();
        problemRepository.deleteAll();
        amqpAdmin.purgeQueue(requestsQueue, false);
    }

    @Test
    void createSubmission_persistsQueuedSubmissionAndPublishesOrderedTestsToRabbitMq() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));

        TestCase second = new TestCase(problem, "10 20", "30", false, 2);
        TestCase first = new TestCase(problem, "1 2", "3", true, 1);
        testCaseRepository.saveAll(List.of(second, first));

        String code = "class Main { public static void main(String[] args) {} }";
        SubmissionResponse response = submissionService.createSubmission(problem.getId(), new SubmissionRequest(code));

        assertThat(response.submissionId()).isNotNull();
        assertThat(response.problemId()).isEqualTo(problem.getId());
        assertThat(response.status()).isEqualTo(SubmissionStatus.QUEUED);
        assertThat(response.verdict()).isNull();

        Submission persisted = submissionRepository.findById(response.submissionId()).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(SubmissionStatus.QUEUED);
        assertThat(persisted.getSourceCode()).isEqualTo(code);

        JudgeRequest message = rabbitTemplate.receiveAndConvert(
                requestsQueue,
                5_000,
                ParameterizedTypeReference.forType(JudgeRequest.class)
        );

        assertThat(message).isNotNull();
        assertThat(message.submissionId()).isEqualTo(response.submissionId());
        assertThat(message.sourceCode()).isEqualTo(code);
        assertThat(message.timeLimitMs()).isEqualTo(1500);
        assertThat(message.testCases()).containsExactly(
                new TestCasePayload(first.getId(), "1 2", "3", true),
                new TestCasePayload(second.getId(), "10 20", "30", false)
        );
    }

    @Test
    void createSubmission_whenRabbitPublishFails_updatesCommittedRowToInternalError() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        testCaseRepository.save(new TestCase(problem, "1 2", "3", false, 1));

        doThrow(new AmqpConnectException(new RuntimeException("broker unreachable")))
                .when(rabbitTemplate).convertAndSend(eq(requestsQueue), any(JudgeRequest.class));

        SubmissionResponse response = submissionService.createSubmission(
                problem.getId(),
                new SubmissionRequest("class Main {}")
        );

        assertThat(response.status()).isEqualTo(SubmissionStatus.QUEUED);

        Submission updated = submissionRepository.findById(response.submissionId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(SubmissionStatus.COMPLETED);
        assertThat(updated.getVerdict()).isEqualTo(Verdict.INTERNAL_ERROR);
        assertThat(updated.getPassedTests()).isZero();
        assertThat(updated.getTotalTests()).isZero();
        assertThat(updated.getMaxTestDurationMs()).isZero();
        assertThat(updated.getErrorMessage()).isEqualTo("Failed to enqueue submission for judging");
    }

    @Test
    void createSubmission_whenProblemMissing_doesNotSaveOrPublish() {
        UUID missingProblemId = UUID.randomUUID();

        assertThatThrownBy(() -> submissionService.createSubmission(
                missingProblemId,
                new SubmissionRequest("class Main {}")
        )).isInstanceOf(ResourceNotFoundException.class);

        assertThat(submissionRepository.count()).isZero();
        assertThat(rabbitTemplate.receive(requestsQueue, 500)).isNull();
    }
}
