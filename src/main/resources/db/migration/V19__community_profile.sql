-- TASK-046 · Hồ sơ cộng đồng (community-api.md v0.1.1 §2.1, §3.1). Không có dòng = hồ sơ chưa lưu, mức xem private.
-- username lưu chữ thường nên UNIQUE thường đủ cho "trùng khác hoa thường". Xoá tài khoản xoá hồ sơ (§3.13).

CREATE TABLE community_profile (
    account_id         uuid          PRIMARY KEY REFERENCES account (id) ON DELETE CASCADE,
    display_name       varchar(50),
    username           varchar(30),
    bio                varchar(280),
    profile_visibility varchar(16)   NOT NULL DEFAULT 'private',
    created_at         timestamptz   NOT NULL,
    updated_at         timestamptz   NOT NULL,
    CONSTRAINT uq_community_profile_username UNIQUE (username),
    CONSTRAINT ck_community_profile_username CHECK (username ~ '^[a-z0-9_]{3,30}$'),
    CONSTRAINT ck_community_profile_visibility CHECK (profile_visibility IN ('private', 'public'))
);
