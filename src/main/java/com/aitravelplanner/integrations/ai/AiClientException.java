package com.aitravelplanner.integrations.ai;

/**
 * Lỗi gọi AI. Message chỉ chứa mã/trạng thái, không chứa prompt hay dữ liệu người dùng (rule 04).
 *
 * @param retryable true khi thử lại có thể thành công (429, 5xx, timeout, đầu ra hỏng)
 */
public class AiClientException extends RuntimeException {

    private final boolean retryable;

    public AiClientException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public AiClientException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
