package com.bilicki.codejudge.submission.problem;

import com.bilicki.codejudge.submission.common.ResourceNotFoundException;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class ProblemController {
    private final ProblemRepository problemRepository;
    private final ProblemMapper mapper;
    private final TestCaseRepository testCaseRepository;

    @GetMapping("/problems")
    public List<ProblemResponse> getAllProblems() {
        return problemRepository.findAll(Sort.by("createdAt")).stream().map(mapper::toProblemResponse).toList();
    }

    @GetMapping("/problems/{id}")
    public DetailedProblemResponse getProblemDetails(@PathVariable("id") UUID problemId) {
        Problem problem = problemRepository.findById(problemId).orElseThrow(() -> new ResourceNotFoundException("Problem", problemId));

        List<TestCase> sampleTests = testCaseRepository.findByProblemIdAndIsSampleTrueOrderByOrderIndexAsc(problemId);

        return mapper.toDetailedProblemResponse(problem, sampleTests);
    }
}
