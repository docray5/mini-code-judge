package com.bilicki.codejudge.submission;

import com.bilicki.codejudge.submission.common.BadRequestException;
import com.bilicki.codejudge.submission.common.ResourceNotFoundException;
import com.bilicki.codejudge.submission.problem.*;
import com.bilicki.codejudge.submission.submission.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class SubmissionServiceTest {

    private static final int MAX_SOURCE_CODE_BYTES = 20 * 1024;

    @Mock
    private SubmissionRepository submissionRepository;

    @Mock
    private ProblemRepository problemRepository;

    @Mock
    private TestCaseRepository testCaseRepository;

    @Spy
    private SubmissionMapper mapper = new SubmissionMapperImpl();

    @InjectMocks
    private SubmissionService submissionService;

    @Test
    void createSubmission_Success() {
        UUID problemId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        String sourceCode = "some source code";
        SubmissionRequest request = new SubmissionRequest(sourceCode);

        Problem problem = new Problem("Some title", "Some problem desc", 1000);
        ReflectionTestUtils.setField(problem, "id", problemId);
        when(problemRepository.findById(problemId)).thenReturn(Optional.of(problem));

        when(submissionRepository.save(any(Submission.class))).thenAnswer(invocation -> {
            Submission submission = invocation.getArgument(0);
            ReflectionTestUtils.setField(submission, "id", submissionId);
            return submission;
        });

        TestCase testCase = new TestCase(problem, "1 2", "3", true);
        ReflectionTestUtils.setField(testCase, "id", UUID.randomUUID());
        when(testCaseRepository.findByProblemIdOrderByOrderIndexAsc(problemId)).thenReturn(List.of(testCase));

        SubmissionResponse response = submissionService.createSubmission(problemId, request);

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

        verify(testCaseRepository).findByProblemIdOrderByOrderIndexAsc(problemId);
        verify(mapper).toSubmissionResponse(savedSubmission);
    }

    @Test
    void createSubmission_sourceCodeExceedsLimit_throwsBadRequestException() {
        UUID problemId = UUID.randomUUID();
        String oversizedSourceCode = "a".repeat(MAX_SOURCE_CODE_BYTES + 1);
        SubmissionRequest request = new SubmissionRequest(oversizedSourceCode);

        assertThatThrownBy(() -> submissionService.createSubmission(problemId, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Source code exceeds maximum size of 20 KB");

        verifyNoInteractions(problemRepository, submissionRepository, testCaseRepository, mapper);
    }

    @Test
    void createSubmission_problemNotFound_throwsResourceNotFoundException() {
        UUID problemId = UUID.randomUUID();
        SubmissionRequest request = new SubmissionRequest("print('hello')");
        when(problemRepository.findById(problemId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> submissionService.createSubmission(problemId, request))
                .isInstanceOf(ResourceNotFoundException.class);

        verifyNoInteractions(submissionRepository, testCaseRepository, mapper);
    }
}