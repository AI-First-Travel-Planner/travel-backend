-- TASK-015 · Job tạo phương án và phương án chờ chọn (itinerary-api.md v0.1 §1.1, §3.1, §3.2; data-model.md §4.2).
-- Module sở hữu: planner. FK trip_id chỉ để xoá dây chuyền khi xoá chuyến đi (AC-BE-19.2).

CREATE TABLE plan_job (
    id            uuid         PRIMARY KEY,
    trip_id       uuid         NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    kind          varchar(16)  NOT NULL,
    status        varchar(16)  NOT NULL,
    stage         varchar(32),
    option_count  smallint,
    failure_code  varchar(64),
    cancel_reason varchar(16),
    created_at    timestamptz  NOT NULL,
    started_at    timestamptz,
    finished_at   timestamptz,
    CONSTRAINT ck_plan_job_kind CHECK (kind IN ('initial', 'regenerate')),
    CONSTRAINT ck_plan_job_status CHECK (status IN ('queued', 'running', 'succeeded', 'failed', 'cancelled')),
    CONSTRAINT ck_plan_job_stage CHECK (stage IS NULL OR stage IN
        ('analyzing_request', 'loading_place_data', 'generating_candidates', 'validating_and_costing')),
    CONSTRAINT ck_plan_job_option_count CHECK (option_count IS NULL OR option_count BETWEEN 1 AND 3),
    CONSTRAINT ck_plan_job_cancel_reason CHECK (cancel_reason IS NULL OR cancel_reason IN ('trip_changed', 'user_request'))
);

-- Mỗi chuyến đi tối đa một job đang chạy (R-04, AC-F14.6) — bảo đảm ở CSDL, không chỉ ở code.
CREATE UNIQUE INDEX uq_plan_job_active ON plan_job (trip_id) WHERE status IN ('queued', 'running');
CREATE INDEX ix_plan_job_trip_created ON plan_job (trip_id, created_at DESC);

-- Phương án chờ chọn: bản chụp PlanOption dạng jsonb, chỉ đọc (Q-DB-03).
CREATE TABLE plan_option (
    id         uuid         PRIMARY KEY,
    job_id     uuid         NOT NULL REFERENCES plan_job (id) ON DELETE CASCADE,
    rank       smallint     NOT NULL,
    kind       varchar(16)  NOT NULL,
    snapshot   jsonb        NOT NULL,
    created_at timestamptz  NOT NULL,
    CONSTRAINT ck_plan_option_rank CHECK (rank BETWEEN 1 AND 3),
    CONSTRAINT ck_plan_option_kind CHECK (kind IN ('valid', 'alternative')),
    CONSTRAINT uq_plan_option_job_rank UNIQUE (job_id, rank)
);
