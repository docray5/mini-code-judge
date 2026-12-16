package com.bilicki.codejudge.submission.submission;

import com.bilicki.codejudge.submission.auth.Role;
import com.bilicki.codejudge.submission.auth.User;
import com.bilicki.codejudge.submission.auth.UserRepository;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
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

    @Autowired
    private UserRepository userRepository;

    @MockitoSpyBean
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private AmqpAdmin amqpAdmin;

    @Value("${judge.queues.requests}")
    private String requestsQueue;

    @Value("${judge.queues.results}")
    private String resultsQueue;

    private User testUser;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(new User("user", "hashed-password", Role.USER));
        reset(rabbitTemplate);
        amqpAdmin.purgeQueue(requestsQueue, false);
        amqpAdmin.purgeQueue(resultsQueue, false);
    }

    @AfterEach
    void tearDown() {
        submissionRepository.deleteAll();
        userRepository.deleteAll();
        testCaseRepository.deleteAll();
        problemRepository.deleteAll();
        amqpAdmin.purgeQueue(requestsQueue, false);
        amqpAdmin.purgeQueue(resultsQueue, false);
    }

    @Test
    void createSubmission_persistsQueuedSubmissionAndPublishesOrderedTestsToRabbitMq() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));

        TestCase second = new TestCase(problem, "10 20", "30", false, 2);
        TestCase first = new TestCase(problem, "1 2", "3", true, 1);
        testCaseRepository.saveAll(List.of(second, first));

        String code = "class Main { public static void main(String[] args) {} }";
        SubmissionResponse response = submissionService.createSubmission(testUser.getId(), problem.getId(), new SubmissionRequest(code));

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
                testUser.getId(),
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
                testUser.getId(),
                missingProblemId,
                new SubmissionRequest("class Main {}")
        )).isInstanceOf(ResourceNotFoundException.class);

        assertThat(submissionRepository.count()).isZero();
        assertThat(rabbitTemplate.receive(requestsQueue, 500)).isNull();
    }

    @Test
    void getSubmission_and_getAllSubmissions_returnPersistedSubmissionsNewestFirst() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        testCaseRepository.save(new TestCase(problem, "1 2", "3", false, 1));

        SubmissionResponse first = submissionService.createSubmission(testUser.getId(), problem.getId(), new SubmissionRequest("class Main { /* 1 */ }"));

        submissionService.processJudgeResult(new JudgeResult(first.submissionId(), Verdict.ACCEPTED, 1, 1, 100, ""));

        SubmissionResponse second = submissionService.createSubmission(testUser.getId(), problem.getId(), new SubmissionRequest("class Main { /* 2 */ }"));

        SubmissionResponse fetched = submissionService.getSubmission(first.submissionId(), testUser.getId());
        assertThat(fetched.submissionId()).isEqualTo(first.submissionId());
        assertThat(fetched.problemId()).isEqualTo(problem.getId());
        assertThat(fetched.status()).isEqualTo(SubmissionStatus.COMPLETED);

        List<SubmissionResponse> all = submissionService.getAllSubmissions(testUser.getId());
        assertThat(all)
                .extracting(SubmissionResponse::submissionId)
                .containsExactly(second.submissionId(), first.submissionId());

        UUID missingId = UUID.randomUUID();
        assertThatThrownBy(() -> submissionService.getSubmission(missingId, testUser.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void judgeResultListener_whenResultArrives_updatesQueuedSubmissionToCompleted() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        testCaseRepository.save(new TestCase(problem, "1 2", "3", false, 1));

        SubmissionResponse created = submissionService.createSubmission(testUser.getId(), problem.getId(), new SubmissionRequest("class Main {}"));

        JudgeResult result = new JudgeResult(
                created.submissionId(),
                Verdict.ACCEPTED,
                3,
                3,
                42L,
                null
        );

        rabbitTemplate.convertAndSend(resultsQueue, result);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Submission updated = submissionRepository.findById(created.submissionId()).orElseThrow();
            assertThat(updated.getStatus()).isEqualTo(SubmissionStatus.COMPLETED);
            assertThat(updated.getVerdict()).isEqualTo(Verdict.ACCEPTED);
            assertThat(updated.getPassedTests()).isEqualTo(3);
            assertThat(updated.getTotalTests()).isEqualTo(3);
            assertThat(updated.getMaxTestDurationMs()).isEqualTo(42L);
            assertThat(updated.getErrorMessage()).isNull();
            assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(updated.getCreatedAt());
        });
    }

    @Test
    void judgeResultListener_whenDuplicateResultArrives_preservesOriginalVerdict() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        testCaseRepository.save(new TestCase(problem, "1 2", "3", false, 1));

        User secondUser = userRepository.save(new User("user2", "hashed-password", Role.USER));

        SubmissionResponse target = submissionService.createSubmission(testUser.getId(), problem.getId(), new SubmissionRequest("class Main {}"));
        SubmissionResponse sentinel = submissionService.createSubmission(secondUser.getId(), problem.getId(), new SubmissionRequest("class Main {}"));

        rabbitTemplate.convertAndSend(resultsQueue, new JudgeResult(
                target.submissionId(), Verdict.ACCEPTED, 3, 3, 25L, null
        ));

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Submission updated = submissionRepository.findById(target.submissionId()).orElseThrow();
            assertThat(updated.getStatus()).isEqualTo(SubmissionStatus.COMPLETED);
            assertThat(updated.getVerdict()).isEqualTo(Verdict.ACCEPTED);
        });

        rabbitTemplate.convertAndSend(resultsQueue, new JudgeResult(
                target.submissionId(), Verdict.WRONG_ANSWER, 0, 3, 100L, "Duplicate should be ignored"
        ));
        rabbitTemplate.convertAndSend(resultsQueue, new JudgeResult(
                sentinel.submissionId(), Verdict.ACCEPTED, 1, 1, 10L, null
        ));

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Submission sentinelUpdated = submissionRepository.findById(sentinel.submissionId()).orElseThrow();
            assertThat(sentinelUpdated.getStatus()).isEqualTo(SubmissionStatus.COMPLETED);
        });

        Submission targetAfterDuplicate = submissionRepository.findById(target.submissionId()).orElseThrow();
        assertThat(targetAfterDuplicate.getStatus()).isEqualTo(SubmissionStatus.COMPLETED);
        assertThat(targetAfterDuplicate.getVerdict()).isEqualTo(Verdict.ACCEPTED);
        assertThat(targetAfterDuplicate.getPassedTests()).isEqualTo(3);
        assertThat(targetAfterDuplicate.getMaxTestDurationMs()).isEqualTo(25L);
        assertThat(targetAfterDuplicate.getErrorMessage()).isNull();
    }

    @Test
    void judgeResultListener_whenUnknownSubmissionIdArrives_ignoresSafely() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        testCaseRepository.save(new TestCase(problem, "1 2", "3", false, 1));

        SubmissionResponse sentinel = submissionService.createSubmission(testUser.getId(), problem.getId(), new SubmissionRequest("class Main {}"));

        rabbitTemplate.convertAndSend(resultsQueue, new JudgeResult(
                UUID.randomUUID(), Verdict.RUNTIME_ERROR, 0, 1, 5L, "Orphan result"
        ));
        rabbitTemplate.convertAndSend(resultsQueue, new JudgeResult(
                sentinel.submissionId(), Verdict.ACCEPTED, 1, 1, 12L, null
        ));

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Submission sentinelUpdated = submissionRepository.findById(sentinel.submissionId()).orElseThrow();
            assertThat(sentinelUpdated.getStatus()).isEqualTo(SubmissionStatus.COMPLETED);
            assertThat(sentinelUpdated.getVerdict()).isEqualTo(Verdict.ACCEPTED);
        });

        assertThat(submissionRepository.count()).isEqualTo(1);
    }

    @Test
    void getSubmission_and_getAllSubmissions_areScopedToOwner() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        testCaseRepository.save(new TestCase(problem, "1 2", "3", false, 1));
        User otherUser = userRepository.save(new User("other", "hashed-password", Role.USER));

        SubmissionResponse created = submissionService.createSubmission(
                testUser.getId(), problem.getId(), new SubmissionRequest("class Main {}")
        );

        assertThatThrownBy(() -> submissionService.getSubmission(created.submissionId(), otherUser.getId()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(submissionService.getAllSubmissions(otherUser.getId())).isEmpty();
    }

    @Test
    void createSubmission_whenUserAlreadyHasQueuedSubmission_throwsDataIntegrityViolationAndDoesNotPublish() {
        Problem problem = problemRepository.save(new Problem("A + B", "Add two integers", 1500));
        testCaseRepository.save(new TestCase(problem, "1 2", "3", false, 1));

        SubmissionResponse first = submissionService.createSubmission(
                testUser.getId(), problem.getId(), new SubmissionRequest("class Main { /* 1 */ }")
        );
        assertThat(rabbitTemplate.receive(requestsQueue, 2_000)).isNotNull();

        assertThatThrownBy(() -> submissionService.createSubmission(
                testUser.getId(), problem.getId(), new SubmissionRequest("class Main { /* 2 */ }")
        )).isInstanceOf(DataIntegrityViolationException.class);

        assertThat(submissionRepository.count()).isEqualTo(1);
        assertThat(rabbitTemplate.receive(requestsQueue, 300)).isNull();

        submissionService.processJudgeResult(new JudgeResult(first.submissionId(), Verdict.ACCEPTED, 1, 1, 20L, null));

        SubmissionResponse second = submissionService.createSubmission(
                testUser.getId(), problem.getId(), new SubmissionRequest("class Main { /* 3 */ }")
        );
        assertThat(second.status()).isEqualTo(SubmissionStatus.QUEUED);
        assertThat(rabbitTemplate.receive(requestsQueue, 2_000)).isNotNull();
    }

}
