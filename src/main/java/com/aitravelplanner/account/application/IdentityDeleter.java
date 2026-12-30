package com.aitravelplanner.account.application;

import org.springframework.stereotype.Component;

import java.time.Instant;

/** Khung cho test TASK-184; phần xử lý ở commit sau. */
@Component
public class IdentityDeleter {

    /** @return số danh tính đã xoá xong */
    public int run(Instant now) {
        return 0;
    }
}
