-- TASK-184 · Hàng chờ xoá danh tính ở IdP khi xoá tài khoản (account-api.md §2.9 bước 3; data-model.md §4.4).
-- Module sở hữu: account.

-- deletion_log chỉ có dấu băm nên không biết phải xoá ai ở IdP. Bảng này giữ firebase_uid tới khi IdP xoá xong thì xoá
-- dòng. Không FK tới account: dòng phải còn sau khi tài khoản bị xoá. Dòng deletion_log có từ trước không có uid nên
-- không chép sang được (TASK-184 §6.5).
CREATE TABLE identity_deletion (
    deletion_log_id uuid         PRIMARY KEY REFERENCES deletion_log (id) ON DELETE CASCADE,
    firebase_uid    varchar(128) NOT NULL,
    attempts        int          NOT NULL DEFAULT 0,
    created_at      timestamptz  NOT NULL,
    next_attempt_at timestamptz  NOT NULL
);

CREATE INDEX ix_identity_deletion_due ON identity_deletion (next_attempt_at);
