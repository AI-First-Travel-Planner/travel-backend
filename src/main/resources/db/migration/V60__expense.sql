-- TASK-219 · Chi tiêu của chuyến (expense-api.md v0.1, CR-029). Module sở hữu: expense; cột ở trip do module trip giữ.

-- Ngân sách chi tiêu thực tế, riêng với budget_vnd (ngân sách tạo lịch). Trống = chưa đặt
ALTER TABLE trip ADD COLUMN spending_budget_vnd bigint;
ALTER TABLE trip ADD CONSTRAINT ck_trip_spending_budget CHECK (spending_budget_vnd > 0);

CREATE TABLE expense (
    id          uuid         PRIMARY KEY,
    trip_id     uuid         NOT NULL REFERENCES trip (id) ON DELETE CASCADE,
    amount_vnd  bigint       NOT NULL,
    category    varchar(16)  NOT NULL,
    -- Dữ liệu riêng tư của nhóm: không log
    description varchar(100) NOT NULL,
    spent_on    date         NOT NULL,
    -- Không FK: xoá hoạt động hay tạo lại lịch không được làm mất khoản chi
    activity_id uuid,
    -- Trống khi người ghi đã xoá tài khoản
    created_by  uuid         REFERENCES account (id) ON DELETE SET NULL,
    version     integer      NOT NULL,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,
    CONSTRAINT ck_expense_amount CHECK (amount_vnd BETWEEN 1 AND 10000000000),
    CONSTRAINT ck_expense_category CHECK (category IN ('food', 'transport', 'lodging', 'tickets', 'shopping', 'other'))
);
CREATE INDEX ix_expense_trip ON expense (trip_id, spent_on DESC, created_at DESC);
CREATE INDEX ix_expense_created_by ON expense (created_by) WHERE created_by IS NOT NULL;
