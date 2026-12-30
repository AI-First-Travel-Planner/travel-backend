-- TASK-189 · Ghi chú và ngân sách riêng của hoạt động (itinerary-api.md v0.21 §2.9, CR-022).
-- note là dữ liệu riêng tư: không gửi AI, không chia sẻ, không ghi nhật ký. budget_vnd là tiền của cả nhóm.

ALTER TABLE itinerary_activity
    ADD COLUMN note varchar(500),
    ADD COLUMN budget_vnd bigint
        CONSTRAINT itinerary_activity_budget_vnd_check CHECK (budget_vnd BETWEEN 1 AND 10000000000);
