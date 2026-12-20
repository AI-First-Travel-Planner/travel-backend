package com.aitravelplanner.integrations.push;

import java.util.List;

/** Adapter đẩy thông báo (ADR-E12 mục 8, ADR-E07): bản thật FCM, bản giả ghi vào bộ nhớ. */
public interface PushSender {

    /** Gửi theo lô; kết quả cùng thứ tự với {@code messages}. Không ném lỗi: lỗi chung của lô ⇒ mọi dòng {@code RETRY}. */
    List<PushResult> send(List<PushMessage> messages);
}
