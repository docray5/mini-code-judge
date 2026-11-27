CREATE TABLE submissions (
                             id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                             problem_id UUID NOT NULL REFERENCES problems (id),
                             source_code TEXT NOT NULL,
                             status VARCHAR(20) NOT NULL DEFAULT 'QUEUED',
                             verdict VARCHAR(30),
                             passed_tests INT,
                             total_tests INT,
                             max_test_duration_ms BIGINT,
                             error_message TEXT,
                             created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                             updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                             CONSTRAINT ck_submissions_status CHECK (status IN ('QUEUED', 'COMPLETED')),
                             CONSTRAINT ck_submissions_verdict CHECK (
                                 verdict IS NULL OR verdict IN (
                                                                'ACCEPTED',
                                                                'WRONG_ANSWER',
                                                                'COMPILE_ERROR',
                                                                'RUNTIME_ERROR',
                                                                'TIME_LIMIT_EXCEEDED',
                                                                'MEMORY_LIMIT_EXCEEDED',
                                                                'OUTPUT_LIMIT_EXCEEDED',
                                                                'INTERNAL_ERROR'
                                     )
                                 )
);

CREATE INDEX idx_submissions_problem_id ON submissions (problem_id);
CREATE INDEX idx_submissions_created_at ON submissions (created_at DESC);