package com.bilicki.codejudge.submission.submission;

import com.bilicki.codejudge.submission.auth.*;
import com.bilicki.codejudge.submission.common.BadRequestException;
import com.bilicki.codejudge.submission.common.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SubmissionController.class)
@Import({SecurityConfig.class, ProblemDetailSecurityHandler.class})
class SubmissionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SubmissionService submissionService;

    @MockitoBean
    private JwtService jwtService;

    private static RequestPostProcessor asUser(UUID userId) {
        AuthenticatedUser principal = new AuthenticatedUser(userId, "user", Role.USER);
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        return authentication(auth);
    }

    @Test
    void createSubmission_validRequest_returnsCreated() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID problemId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-27T12:00:00Z");
        String code = "class Main { public static void main(String[] args) {} }";

        SubmissionResponse response = new SubmissionResponse(
                submissionId,
                problemId,
                SubmissionStatus.QUEUED,
                null,
                null,
                null,
                null,
                null,
                now,
                now
        );

        when(submissionService.createSubmission(userId, problemId, new SubmissionRequest(code)))
                .thenReturn(response);

        mockMvc.perform(post("/api/v1/problems/{id}/submissions", problemId)
                        .with(asUser(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "%s"
                                }
                                """.formatted(code)))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.submissionId").value(submissionId.toString()))
                .andExpect(jsonPath("$.problemId").value(problemId.toString()))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.verdict").value(nullValue()));

        verify(submissionService).createSubmission(userId, problemId, new SubmissionRequest(code));
    }

    @Test
    void createSubmission_blankSourceCode_returnsBadRequest() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID problemId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/problems/{id}/submissions", problemId)
                        .with(asUser(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "   "
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errors.sourceCode", hasItem("Source code must not be blank")));

        verifyNoInteractions(submissionService);
    }

    @Test
    void createSubmission_oversizedSourceCode_returnsBadRequest() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID problemId = UUID.randomUUID();

        when(submissionService.createSubmission(userId, problemId, new SubmissionRequest("too-big")))
                .thenThrow(new BadRequestException("Source code exceeds maximum size of 20 KB"));

        mockMvc.perform(post("/api/v1/problems/{id}/submissions", problemId)
                        .with(asUser(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "too-big"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Source code exceeds maximum size of 20 KB"));
    }

    @Test
    void createSubmission_problemNotFound_returnsNotFound() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID missingProblemId = UUID.randomUUID();
        when(submissionService.createSubmission(userId, missingProblemId, new SubmissionRequest("class Main {}")))
                .thenThrow(new ResourceNotFoundException("Problem", missingProblemId));

        mockMvc.perform(post("/api/v1/problems/{id}/submissions", missingProblemId)
                        .with(asUser(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "class Main {}"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Resource Not Found"))
                .andExpect(jsonPath("$.detail").value(containsString(missingProblemId.toString())));
    }

    @Test
    void createSubmission_invalidProblemUuid_returnsBadRequest() throws Exception {
        UUID userId = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/problems/not-a-uuid/submissions")
                        .with(asUser(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceCode": "class Main {}"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value(containsString("not-a-uuid")));

        verifyNoInteractions(submissionService);
    }

    @Test
    void getSubmission_found_returnsOk() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        UUID problemId = UUID.randomUUID();
        Instant created = Instant.parse("2026-11-27T12:00:00Z");
        Instant updated = Instant.parse("2026-11-27T12:00:02Z");

        SubmissionResponse response = new SubmissionResponse(
                submissionId,
                problemId,
                SubmissionStatus.COMPLETED,
                Verdict.ACCEPTED,
                3,
                3,
                42L,
                null,
                created,
                updated
        );

        when(submissionService.getSubmission(submissionId, userId)).thenReturn(response);

        mockMvc.perform(get("/api/v1/submissions/{id}", submissionId).with(asUser(userId)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.submissionId").value(submissionId.toString()))
                .andExpect(jsonPath("$.problemId").value(problemId.toString()))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.verdict").value("ACCEPTED"))
                .andExpect(jsonPath("$.passedTests").value(3))
                .andExpect(jsonPath("$.totalTests").value(3))
                .andExpect(jsonPath("$.maxTestDurationMs").value(42))
                .andExpect(jsonPath("$.errorMessage").value(nullValue()));
    }

    @Test
    void getSubmission_notFound_returnsNotFound() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        when(submissionService.getSubmission(missingId, userId))
                .thenThrow(new ResourceNotFoundException("Submission", missingId));

        mockMvc.perform(get("/api/v1/submissions/{id}", missingId).with(asUser(userId)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Resource Not Found"))
                .andExpect(jsonPath("$.detail").value(containsString(missingId.toString())));
    }

    @Test
    void getSubmission_invalidUuid_returnsBadRequest() throws Exception {
        UUID userId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/submissions/not-a-uuid").with(asUser(userId)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value(containsString("not-a-uuid")));

        verifyNoInteractions(submissionService);
    }

    @Test
    void getAllSubmissions_returnsOkList() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID problemId = UUID.randomUUID();
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-27T12:00:00Z");

        List<SubmissionResponse> responses = List.of(
                new SubmissionResponse(firstId, problemId, SubmissionStatus.COMPLETED, Verdict.ACCEPTED, 2, 2, 15L, null, now, now),
                new SubmissionResponse(secondId, problemId, SubmissionStatus.QUEUED, null, null, null, null, null, now.minusSeconds(10), now.minusSeconds(10))
        );

        when(submissionService.getAllSubmissions(userId)).thenReturn(responses);

        mockMvc.perform(get("/api/v1/submissions").with(asUser(userId)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].submissionId").value(firstId.toString()))
                .andExpect(jsonPath("$[0].verdict").value("ACCEPTED"))
                .andExpect(jsonPath("$[1].submissionId").value(secondId.toString()))
                .andExpect(jsonPath("$[1].status").value("QUEUED"));
    }

    @Test
    void getSubmission_unauthenticated_returnsUnauthorizedProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/submissions/{id}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Unauthorized"));
    }
}