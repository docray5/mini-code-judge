package com.bilicki.codejudge.submission.submission;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class JudgeResultListener {
    private final SubmissionService submissionService;

    @RabbitListener(queues = "${judge.queues.results}")
    public void onJudgeResult(JudgeResult judgeResult) {
        if (judgeResult.submissionId() == null || judgeResult.verdict() == null) {
            throw new AmqpRejectAndDontRequeueException("Malformed judge result");
        }
        log.info("Received judge result for submission {} with verdict {}", judgeResult.submissionId(), judgeResult.verdict());
        submissionService.processJudgeResult(judgeResult);
    }
}
