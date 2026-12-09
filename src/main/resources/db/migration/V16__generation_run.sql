-- TASK-037 · FR-AI-04: bản ghi mỗi lần gọi AI của job tạo phương án (ADR-E03 Decision 3).
-- Xoá chuyến đi / tài khoản ⇒ xoá qua plan_job (ON DELETE CASCADE); tự xoá sau 30 ngày (GenerationRunCleanupJob).
-- Không có cột dữ liệu cá nhân (AC-AI-04.3).
CREATE TABLE generation_run (
    id                  uuid         PRIMARY KEY,
    job_id              uuid         NOT NULL REFERENCES plan_job (id) ON DELETE CASCADE,
    attempt             smallint     NOT NULL,
    prompt_version      varchar(32)  NOT NULL,
    model_id            varchar(64)  NOT NULL,
    app_commit          varchar(64)  NOT NULL,
    candidate_place_ids uuid[]       NOT NULL,
    raw_output          jsonb,
    error               varchar(128),
    rejected            jsonb,
    violations          jsonb,
    latency_ms          jsonb        NOT NULL,
    status              varchar(16)  NOT NULL,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_generation_run_job_attempt UNIQUE (job_id, attempt),
    CONSTRAINT ck_generation_run_attempt CHECK (attempt >= 1),
    CONSTRAINT ck_generation_run_status CHECK (status IN ('succeeded', 'failed'))
);

CREATE INDEX ix_generation_run_created_at ON generation_run (created_at);
