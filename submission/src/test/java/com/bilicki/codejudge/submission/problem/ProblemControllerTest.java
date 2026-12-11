package com.bilicki.codejudge.submission.problem;

import com.bilicki.codejudge.submission.auth.JwtService;
import com.bilicki.codejudge.submission.auth.ProblemDetailSecurityHandler;
import com.bilicki.codejudge.submission.auth.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ProblemController.class)
@Import({ProblemMapperImpl.class, SecurityConfig.class, ProblemDetailSecurityHandler.class})
class ProblemControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProblemRepository problemRepository;

    @MockitoBean
    private TestCaseRepository testCaseRepository;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void getAllProblems_Success() throws Exception {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();

        Problem problem1 = new Problem("some problem", "desc", 100);
        ReflectionTestUtils.setField(problem1, "id", id1);

        Problem problem2 = new Problem("another problem", "diff desc", 50);
        ReflectionTestUtils.setField(problem2, "id", id2);

        when(problemRepository.findAll(any(Sort.class))).thenReturn(List.of(problem1, problem2));

        mockMvc.perform(get("/api/v1/problems"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].problemId").value(id1.toString()))
                .andExpect(jsonPath("$[0].title").value("some problem"))
                .andExpect(jsonPath("$[0].timeLimitMs").value(100))
                .andExpect(jsonPath("$[1].problemId").value(id2.toString()))
                .andExpect(jsonPath("$[1].title").value("another problem"))
                .andExpect(jsonPath("$[1].timeLimitMs").value(50));
    }

    @Test
    void getProblemDetails_Success() throws Exception {
        UUID problemId = UUID.randomUUID();
        UUID tcId1 = UUID.randomUUID();
        UUID tcId2 = UUID.randomUUID();

        Problem problem = new Problem("some problem", "desc", 100);
        ReflectionTestUtils.setField(problem, "id", problemId);

        TestCase t1 = new TestCase(problem, "1 2", "3", true, 1);
        ReflectionTestUtils.setField(t1, "id", tcId1);

        TestCase t2 = new TestCase(problem, "10 20", "30", true, 2);
        ReflectionTestUtils.setField(t2, "id", tcId2);

        when(problemRepository.findById(problemId)).thenReturn(Optional.of(problem));
        when(testCaseRepository.findByProblemIdAndIsSampleTrueOrderByOrderIndexAsc(problemId))
                .thenReturn(List.of(t1, t2));

        mockMvc.perform(get("/api/v1/problems/{id}", problemId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.problemId").value(problemId.toString()))
                .andExpect(jsonPath("$.title").value("some problem"))
                .andExpect(jsonPath("$.statement").value("desc"))
                .andExpect(jsonPath("$.timeLimitMs").value(100))
                .andExpect(jsonPath("$.sampleTests", hasSize(2)))
                .andExpect(jsonPath("$.sampleTests[0].testCaseId").value(tcId1.toString()))
                .andExpect(jsonPath("$.sampleTests[0].input").value("1 2"))
                .andExpect(jsonPath("$.sampleTests[0].expectedOutput").value("3"))
                .andExpect(jsonPath("$.sampleTests[1].testCaseId").value(tcId2.toString()));
    }

    @Test
    void getProblemDetails_NotFound() throws Exception {
        UUID missingId = UUID.randomUUID();
        when(problemRepository.findById(missingId)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/problems/{id}", missingId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Resource Not Found"))
                .andExpect(jsonPath("$.detail").value(containsString(missingId.toString())));

        verifyNoInteractions(testCaseRepository);
    }

    @Test
    void getProblemDetails_InvalidUuid() throws Exception {
        mockMvc.perform(get("/api/v1/problems/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value(containsString("not-a-uuid")));

        verifyNoInteractions(problemRepository, testCaseRepository);
    }
}
