package com.bilicki.codejudge.submission.submission;

import com.bilicki.codejudge.submission.common.BadRequestException;
import com.bilicki.codejudge.submission.common.ResourceNotFoundException;
import com.bilicki.codejudge.submission.problem.Problem;
import com.bilicki.codejudge.submission.problem.ProblemRepository;
import com.bilicki.codejudge.submission.problem.TestCase;
import com.bilicki.codejudge.submission.problem.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubmissionService {
    /** Not configurable on purpose, due to worker implementation, refer to Readme for more info */
    private static final int MAX_SOURCE_CODE_BYTES = 20 * 1024;

    private final SubmissionRepository submissionRepository;
    private final ProblemRepository problemRepository;
    private final TestCaseRepository testCaseRepository;
    private final SubmissionMapper mapper;

    @Transactional
    public SubmissionResponse createSubmission(UUID problemId, SubmissionRequest submissionRequest) {
        if (submissionRequest.sourceCode().getBytes(StandardCharsets.UTF_8).length > MAX_SOURCE_CODE_BYTES) {
            throw new BadRequestException("Source code exceeds maximum size of 20 KB");
        }

        Problem problem = problemRepository.findById(problemId).orElseThrow(() -> new ResourceNotFoundException("Problem", problemId));

        Submission savedSubmission = submissionRepository.save(new Submission(problem, submissionRequest.sourceCode()));

        List<TestCase> testCases = testCaseRepository.findByProblemIdOrderByOrderIndexAsc(problemId);

        // TODO add test case order index to payload here and in worker
        List<TestCasePayload> payloads = testCases.stream()
                .map(tc -> new TestCasePayload(
                        tc.getId(),
                        tc.getInput(),
                        tc.getExpectedOutput(),
                        tc.isSample()
                ))
                .toList();

        // TODO send the request
        JudgeRequest judgeRequest = new JudgeRequest(
                savedSubmission.getId(), submissionRequest.sourceCode(), problem.getTimeLimitMs(), payloads);

        return mapper.toSubmissionResponse(savedSubmission);
    }
}
