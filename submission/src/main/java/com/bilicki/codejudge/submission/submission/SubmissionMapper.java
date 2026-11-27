package com.bilicki.codejudge.submission.submission;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface SubmissionMapper {
    @Mapping(target = "submissionId", source = "id")
    @Mapping(target = "problemId", source = "problem.id")
    SubmissionResponse toSubmissionResponse(Submission submission);
}
