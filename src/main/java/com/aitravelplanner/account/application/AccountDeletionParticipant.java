package com.aitravelplanner.account.application;

import java.util.UUID;

/**
 * Module khác tham gia xoá tài khoản mà không để {@code account} đọc bảng của mình (rule 03 luật 4). Gọi trong giao
 * dịch xoá, ngay trước khi xoá dòng {@code account} (dữ liệu của module còn đó, FK cascade xoá sau). Lỗi ⇒ cả giao dịch
 * rollback. Không gọi dịch vụ ngoài ở đây: việc ngoài xếp hàng chờ chạy nền.
 */
public interface AccountDeletionParticipant {

    void beforeAccountRowDeleted(UUID accountId);
}
