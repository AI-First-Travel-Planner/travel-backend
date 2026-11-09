-- TASK-004 · Hồ sơ du lịch (account-api.md v0.2 §2.7, §2.8, §3.2). Mọi trường tuỳ chọn; không có dòng = hồ sơ trống.
-- Khoảng tuổi (CQ-AC-05 còn mở) và danh sách enum (§3.3) kiểm ở code để đổi không cần migration.

CREATE TABLE travel_profile (
    account_id          uuid          PRIMARY KEY REFERENCES account (id) ON DELETE CASCADE,
    age                 integer,
    interests           varchar(32)[],
    travel_style        varchar(16),
    usual_budget_vnd    bigint,
    preferred_transport varchar(32),
    updated_at          timestamptz   NOT NULL,
    CONSTRAINT ck_travel_profile_interests_not_empty CHECK (interests IS NULL OR cardinality(interests) >= 1),
    CONSTRAINT ck_travel_profile_budget_positive CHECK (usual_budget_vnd IS NULL OR usual_budget_vnd > 0)
);
