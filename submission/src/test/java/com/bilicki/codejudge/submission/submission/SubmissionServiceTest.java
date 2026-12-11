package com.bilicki.codejudge.submission.submission;

import com.bilicki.codejudge.submission.common.BadRequestException;
import com.bilicki.codejudge.submission.common.ResourceNotFoundException;
import com.bilicki.codejudge.submission.problem.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SubmissionServiceTest {

    private static final int MAX_SOURCE_CODE_BYTES = 20 * 1024;
    private static final String REQUESTS_QUEUE = "judge.requests";

    @Mock
    private SubmissionRepository submissionRepository;

    @Mock
    private ProblemRepository problemRepository;

    @Mock
    private TestCaseRepository testCaseRepository;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Spy
    private SubmissionMapper mapper = new SubmissionMapperImpl();

    private SubmissionService submissionService;

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.initSynchronization();
        submissionService = new SubmissionService(
                submissionRepository,
                problemRepository,
                testCaseRepository,
                mapper,
                REQUESTS_QUEUE,
                rabbitTemplate,
                transactionManager
        );
    }

    @AfterEach
    void cleanUp() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void createSubmission_Success() {
        UUID problemId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        UUID testCaseId = UUID.randomUUID();
        String sourceCode = "some source code";

        Problem problem = new Problem("some title", "some desc", 1000);
        ReflectionTestUtils.setField(problem, "id", problemId);
        when(problemRepository.findById(problemId)).thenReturn(Optional.of(problem));

        when(submissionRepository.save(any(Submission.class))).thenAnswer(invocation -> {
            Submission submission = invocation.getArgument(0);
            ReflectionTestUtils.setField(submission, "id", submissionId);
            return submission;
        });

        TestCase testCase = new TestCase(problem, "1 2", "3", false, 1);
        ReflectionTestUtils.setField(testCase, "id", testCaseId);
        when(testCaseRepository.findByProblemIdOrderByOrderIndexAsc(problemId)).thenReturn(List.of(testCase));

        SubmissionResponse response = submissionService.createSubmission(userId, problemId, new SubmissionRequest(sourceCode));

        verifyNoInteractions(rabbitTemplate);

        ArgumentCaptor<Submission> submissionCaptor = ArgumentCaptor.forClass(Submission.class);
        verify(submissionRepository).save(submissionCaptor.capture());
        Submission savedSubmission = submissionCaptor.getValue();

        assertThat(savedSubmission.getProblem()).isSameAs(problem);
        assertThat(savedSubmission.getSourceCode()).isEqualTo(sourceCode);
        assertThat(savedSubmission.getStatus()).isEqualTo(SubmissionStatus.QUEUED);

        assertThat(response.submissionId()).isEqualTo(submissionId);
        assertThat(response.problemId()).isEqualTo(problemId);
        assertThat(response.status()).isEqualTo(SubmissionStatus.QUEUED);
        assertThat(response.verdict()).isNull();
        assertThat(response.passedTests()).isNull();
        assertThat(response.totalTests()).isNull();
        assertThat(response.maxTestDurationMs()).isNull();
        assertThat(response.errorMessage()).isNull();
        assertThat(response.createdAt()).isEqualTo(savedSubmission.getCreatedAt());
        assertThat(response.updatedAt()).isEqualTo(savedSubmission.getUpdatedAt());

        triggerAfterCommit();

        ArgumentCaptor<JudgeRequest> requestCaptor = ArgumentCaptor.forClass(JudgeRequest.class);
        verify(rabbitTemplate).convertAndSend(eq(REQUESTS_QUEUE), requestCaptor.capture());

        JudgeRequest published = requestCaptor.getValue();
        assertThat(published.submissionId()).isEqualTo(submissionId);
        assertThat(published.sourceCode()).isEqualTo(sourceCode);
        assertThat(published.timeLimitMs()).isEqualTo(1000);
        assertThat(published.testCases()).containsExactly(
                new TestCasePayload(testCaseId, "1 2", "3", false)
        );
    }

    @Test
    void createSubmission_whenPublishFails_marksSubmissionInternalErrorInNewTransaction() {
        UUID problemId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        Problem problem = new Problem("some title", "some desc", 1000);
        ReflectionTestUtils.setField(problem, "id", problemId);
        when(problemRepository.findById(problemId)).thenReturn(Optional.of(problem));
        when(testCaseRepository.findByProblemIdOrderByOrderIndexAsc(problemId)).thenReturn(List.of());
        when(submissionRepository.save(any(Submission.class))).thenAnswer(invocation -> {
            Submission submission = invocation.getArgument(0);
            ReflectionTestUtils.setField(submission, "id", submissionId);
            return submission;
        });

        doThrow(new AmqpException("RabbitMQ down"))
                .when(rabbitTemplate).convertAndSend(eq(REQUESTS_QUEUE), any(JudgeRequest.class));

        TransactionStatus txStatus = mock(TransactionStatus.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(txStatus);

        submissionService.createSubmission(userId, problemId, new SubmissionRequest("class Main {}"));
        triggerAfterCommit();

        ArgumentCaptor<TransactionDefinition> txDefCaptor = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(txDefCaptor.capture());
        assertThat(txDefCaptor.getValue().getPropagationBehavior())
                .isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        verify(transactionManager).commit(txStatus);

        verify(submissionRepository).completeIfQueued(
                eq(submissionId),
                eq(Verdict.INTERNAL_ERROR),
                eq(0),
                eq(0),
                eq(0L),
                eq("Failed to enqueue submission for judging"),
                any(Instant.class)
        );
    }

    @Test
    void createSubmission_sourceCodeAtExactLimit_succeeds() {
        UUID problemId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Problem problem = new Problem("some title", "some desc", 1000);
        ReflectionTestUtils.setField(problem, "id", problemId);

        when(problemRepository.findById(problemId)).thenReturn(Optional.of(problem));
        when(testCaseRepository.findByProblemIdOrderByOrderIndexAsc(problemId)).thenReturn(List.of());
        when(submissionRepository.save(any(Submission.class))).thenAnswer(inv -> {
            Submission s = inv.getArgument(0);
            ReflectionTestUtils.setField(s, "id", UUID.randomUUID());
            return s;
        });

        String exactLimitCode = "a".repeat(MAX_SOURCE_CODE_BYTES);
        SubmissionResponse response = submissionService.createSubmission(userId, problemId, new SubmissionRequest(exactLimitCode));

        assertThat(response.status()).isEqualTo(SubmissionStatus.QUEUED);
    }

    @Test
    void createSubmission_sourceCodeExceedsLimitByUtf8Bytes_throwsBadRequestException() {
        UUID userId = UUID.randomUUID();
        UUID problemId = UUID.randomUUID();
        // ą is 2 bytes in UTF-8
        String oversizedUtf8Code = "ą".repeat((MAX_SOURCE_CODE_BYTES / 2) + 1);

        assertThatThrownBy(() -> submissionService.createSubmission(userId, problemId, new SubmissionRequest(oversizedUtf8Code)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Source code exceeds maximum size of 20 KB");

        verifyNoInteractions(problemRepository, submissionRepository, testCaseRepository, rabbitTemplate, mapper);
    }

    @Test
    void createSubmission_problemNotFound_throwsResourceNotFoundException() {
        UUID userId = UUID.randomUUID();
        UUID problemId = UUID.randomUUID();
        when(problemRepository.findById(problemId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> submissionService.createSubmission(userId, problemId, new SubmissionRequest("class Main {}")))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(submissionRepository, testCaseRepository, rabbitTemplate, mapper);
    }

    private void triggerAfterCommit() {
        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.forEach(TransactionSynchronization::afterCommit);
    }
}