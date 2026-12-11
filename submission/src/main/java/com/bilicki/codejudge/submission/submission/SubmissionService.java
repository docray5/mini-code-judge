package com.bilicki.codejudge.submission.submission;

import com.bilicki.codejudge.submission.common.BadRequestException;
import com.bilicki.codejudge.submission.common.ResourceNotFoundException;
import com.bilicki.codejudge.submission.problem.Problem;
import com.bilicki.codejudge.submission.problem.ProblemRepository;
import com.bilicki.codejudge.submission.problem.TestCase;
import com.bilicki.codejudge.submission.problem.TestCaseRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@Slf4j
public class SubmissionService {
    /** Not configurable on purpose, due to worker implementation, refer to Readme for more info */
    private static final int MAX_SOURCE_CODE_BYTES = 20 * 1024;

    private final SubmissionRepository submissionRepository;
    private final ProblemRepository problemRepository;
    private final TestCaseRepository testCaseRepository;
    private final SubmissionMapper mapper;
    private final String requestsQueue;
    private final RabbitTemplate rabbitTemplate;
    private final TransactionTemplate transactionTemplateRequiresNewTx;

    public SubmissionService(SubmissionRepository submissionRepository, ProblemRepository problemRepository,
                             TestCaseRepository testCaseRepository, SubmissionMapper mapper,
                             @Value("${judge.queues.requests}") String requestsQueue, RabbitTemplate rabbitTemplate,
                             PlatformTransactionManager transactionManager) {
        this.submissionRepository = submissionRepository;
        this.problemRepository = problemRepository;
        this.testCaseRepository = testCaseRepository;
        this.mapper = mapper;
        this.requestsQueue = requestsQueue;
        this.rabbitTemplate = rabbitTemplate;
        this.transactionTemplateRequiresNewTx = new TransactionTemplate(transactionManager);
        this.transactionTemplateRequiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public SubmissionResponse createSubmission(UUID userId, UUID problemId, SubmissionRequest submissionRequest) {
        if (submissionRequest.sourceCode().getBytes(StandardCharsets.UTF_8).length > MAX_SOURCE_CODE_BYTES) {
            throw new BadRequestException("Source code exceeds maximum size of 20 KB");
        }

        Problem problem = problemRepository.findById(problemId).orElseThrow(() -> new ResourceNotFoundException("Problem", problemId));

        List<TestCase> testCases = testCaseRepository.findByProblemIdOrderByOrderIndexAsc(problemId);

        Submission savedSubmission = submissionRepository.save(new Submission(userId, problem, submissionRequest.sourceCode()));

        List<TestCasePayload> payloads = testCases.stream()
                .map(tc -> new TestCasePayload(
                        tc.getId(),
                        tc.getInput(),
                        tc.getExpectedOutput(),
                        tc.isSample()
                ))
                .toList();

        JudgeRequest judgeRequest = new JudgeRequest(
                savedSubmission.getId(), submissionRequest.sourceCode(), problem.getTimeLimitMs(), payloads);

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publishJudgeRequest(savedSubmission.getId(), judgeRequest);
            }
        });

        return mapper.toSubmissionResponse(savedSubmission);
    }

    @Transactional(readOnly = true)
    public SubmissionResponse getSubmission(UUID submissionId, UUID userId) {
        Submission submission = submissionRepository.findByIdAndUserId(submissionId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Submission", submissionId));
        return mapper.toSubmissionResponse(submission);
    }

    @Transactional(readOnly = true)
    public List<SubmissionResponse> getAllSubmissions(UUID userId) {
        return submissionRepository.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(mapper::toSubmissionResponse)
                .toList();
    }

    @Transactional
    public void processJudgeResult(JudgeResult judgeResult) {
        int updated = submissionRepository.completeIfQueued(
                judgeResult.submissionId(),
                judgeResult.verdict(),
                judgeResult.passedTests(),
                judgeResult.totalTests(),
                judgeResult.maxTestDurationMs(),
                judgeResult.errorMessage(),
                Instant.now()
        );

        if (updated == 0) {
            log.warn("Ignored judge result for submission {} (not found or already completed)", judgeResult.submissionId());
        }
    }

    private void publishJudgeRequest(UUID submissionId, JudgeRequest judgeRequest) {
        try {
            rabbitTemplate.convertAndSend(requestsQueue, judgeRequest);
        } catch (Exception ex) {
            log.error("Failed to publish judge request for submission {}", submissionId, ex);
            markPublishFailure(submissionId);
        }
    }

    private void markPublishFailure(UUID submissionId) {
        try {
            transactionTemplateRequiresNewTx.executeWithoutResult(status -> submissionRepository.completeIfQueued(
                    submissionId,
                    Verdict.INTERNAL_ERROR,
                    0,
                    0,
                    0L,
                    "Failed to enqueue submission for judging",
                    Instant.now()
            ));
        } catch (Exception ex) {
            log.error("Failed to mark submission {} as INTERNAL_ERROR after publish failure", submissionId, ex);
        }
    }
}
