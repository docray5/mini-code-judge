package com.bilicki.codejudge.submission.problem;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface ProblemMapper {
    @Mapping(target = "problemId", source = "id")
    ProblemResponse toProblemResponse(Problem problem);

    @Mapping(target = "problemId", source = "problem.id")
    @Mapping(target = "sampleTests", source = "testCases")
    DetailedProblemResponse toDetailedProblemResponse(Problem problem, List<TestCase> testCases);

    @Mapping(target = "testCaseId", source = "id")
    TestCaseResponse toTestCaseResponse(TestCase testCase);
}
