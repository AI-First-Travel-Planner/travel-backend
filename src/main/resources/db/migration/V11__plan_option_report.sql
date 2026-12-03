-- TASK-019 · Báo phương án không phù hợp (itinerary-api.md v0.4 §2.5; data-model.md §4.2). Module sở hữu: planner.
-- option_id, job_id không FK: plan_option bị xoá khi chọn phương án hoặc tạo job mới, báo cáo phải còn kèm bản chụp.
-- Xoá tài khoản ⇒ xoá báo cáo (AC-BE-34.5). Xoá chuyến đi ⇒ xoá báo cáo (⏳ CQ-TR-05, tạm xoá).

CREATE TABLE plan_option_report (
    id              uuid           PRIMARY KEY,
    account_id      uuid           NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    trip_id         uuid           NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    job_id          uuid           NOT NULL,
    option_id       uuid           NOT NULL,
    option_snapshot jsonb          NOT NULL,
    reason          varchar(1000),
    created_at      timestamptz    NOT NULL,
    -- Không trùng báo cáo (AC-F40.3) — bảo đảm ở CSDL, ghi bằng ON CONFLICT DO NOTHING.
    CONSTRAINT uq_plan_option_report_account_option UNIQUE (account_id, option_id)
);

CREATE INDEX ix_plan_option_report_created ON plan_option_report (created_at);
-- Xoá chuyến đi, xoá tài khoản dò theo FK.
CREATE INDEX ix_plan_option_report_trip ON plan_option_report (trip_id);
