-- TASK-049 · Ẩn người đăng (community-api.md v0.1.2 §2.3) và báo cáo (§2.4, R-12.2).
-- target_id không FK vì trỏ nhiều loại đối tượng. Xoá tài khoản ⇒ xoá báo cáo người đó gửi (§3.13); người bị báo xoá
-- tài khoản ⇒ báo cáo giữ lại cho quản trị, target_account_id về NULL.

CREATE TABLE community_hidden_author (
    account_id uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    author_id  uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    CONSTRAINT pk_community_hidden_author PRIMARY KEY (account_id, author_id)
);

CREATE INDEX ix_community_hidden_author_author ON community_hidden_author (author_id);

CREATE TABLE community_report (
    id                uuid        PRIMARY KEY,
    reporter_id       uuid        NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    target_type       varchar(16) NOT NULL,
    target_id         uuid        NOT NULL,
    target_account_id uuid        REFERENCES account (id) ON DELETE SET NULL,
    reason            varchar(32) NOT NULL,
    status            varchar(16) NOT NULL DEFAULT 'pending',
    created_at        timestamptz NOT NULL,
    CONSTRAINT uq_community_report_once UNIQUE (reporter_id, target_type, target_id),
    CONSTRAINT ck_community_report_target_type CHECK (target_type IN ('account', 'post', 'comment')),
    CONSTRAINT ck_community_report_reason CHECK (reason IN ('impersonation', 'offensive', 'spam', 'wrong_place_info')),
    CONSTRAINT ck_community_report_status CHECK (status IN ('pending'))
);

CREATE INDEX ix_community_report_status_created ON community_report (status, created_at);
CREATE INDEX ix_community_report_target_account ON community_report (target_account_id);
