-- TASK-045 · Email liên hệ của tài khoản số điện thoại (account-api.md v1.0 §2.14, §2.15; ADR-E06 sửa 16/12/2026 P4).

ALTER TABLE account ADD COLUMN contact_email varchar(254);
ALTER TABLE account ADD COLUMN contact_email_verification varchar(16);
ALTER TABLE account ADD CONSTRAINT ck_account_contact_email_verification
    CHECK (contact_email_verification IN ('verified', 'unverified'));
ALTER TABLE account ADD CONSTRAINT ck_account_contact_email_pair
    CHECK ((contact_email IS NULL) = (contact_email_verification IS NULL));
ALTER TABLE account ADD CONSTRAINT ck_account_contact_email_phone_only
    CHECK (contact_email IS NULL OR phone_number IS NOT NULL);

CREATE UNIQUE INDEX uq_account_contact_email_lower ON account (lower(contact_email));
