package com.aitravelplanner.common.api;

import org.springframework.http.HttpStatus;

/**
 * Bảng mã lỗi dùng chung GĐ1 — trích nguyên văn {@code account-api.md} v0.2 §4.1.
 * Mã mới = sửa contract trước (rule 09), không tự thêm ở đây.
 * Mã riêng từng domain (ACCOUNT_*, TRIP_*, ...) thêm khi task của domain đó cần.
 */
public enum ErrorCode {

    AUTH_TOKEN_MISSING(HttpStatus.UNAUTHORIZED,
            "Vui lòng đăng nhập.",
            "Please sign in."),
    AUTH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED,
            "Phiên đăng nhập không hợp lệ. Vui lòng đăng nhập lại.",
            "Invalid session. Please sign in again."),
    AUTH_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED,
            "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.",
            "Session expired. Please sign in again."),
    AUTH_SESSION_REVOKED(HttpStatus.UNAUTHORIZED,
            "Bạn đã đăng xuất. Vui lòng đăng nhập lại.",
            "You have signed out. Please sign in again."),
    ACCOUNT_NOT_REGISTERED(HttpStatus.FORBIDDEN,
            "Vui lòng xác nhận đủ 18 tuổi và đồng ý điều khoản để tiếp tục.",
            "Please confirm you are 18+ and accept the terms to continue."),
    COMMON_BAD_REQUEST(HttpStatus.BAD_REQUEST,
            "Yêu cầu không hợp lệ.",
            "Malformed request."),
    COMMON_VALIDATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Dữ liệu chưa hợp lệ.",
            "Invalid data."),
    COMMON_IDEMPOTENCY_KEY_REQUIRED(HttpStatus.BAD_REQUEST,
            "Thiếu mã chống gửi trùng.",
            "Idempotency-Key header is required."),
    COMMON_IDEMPOTENCY_KEY_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY,
            "Mã chống gửi trùng đã dùng cho yêu cầu khác.",
            "Idempotency-Key was used with a different request."),
    COMMON_IDEMPOTENCY_IN_PROGRESS(HttpStatus.CONFLICT,
            "Yêu cầu trước đang được xử lý, vui lòng chờ.",
            "The previous request is still being processed."),
    COMMON_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS,
            "Bạn thao tác quá nhanh, vui lòng thử lại sau.",
            "Too many requests, please retry later."),
    COMMON_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy.",
            "Not found."),
    COMMON_INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR,
            "Có lỗi xảy ra, vui lòng thử lại.",
            "Something went wrong, please retry."),
    COMMON_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE,
            "Dịch vụ tạm thời gián đoạn, vui lòng thử lại.",
            "Service temporarily unavailable."),

    // --- account-api.md v0.2 §4.2 (TASK-003) ---
    ACCOUNT_CONSENT_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Bạn cần xác nhận đủ 18 tuổi và đồng ý điều khoản để tạo tài khoản.",
            "You must confirm you are 18+ and accept the terms."),
    ACCOUNT_TERMS_VERSION_OUTDATED(HttpStatus.CONFLICT,
            "Điều khoản đã được cập nhật, vui lòng xem lại.",
            "The terms have been updated, please review them."),
    ACCOUNT_PROFILE_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Hồ sơ có trường chưa hợp lệ.",
            "Some profile fields are invalid."),
    // Mã lỗi tại trường (fieldErrors[].code) của ACCOUNT_PROFILE_INVALID — TASK-004
    ACCOUNT_PROFILE_AGE_OUT_OF_RANGE(HttpStatus.UNPROCESSABLE_ENTITY,
            "Tuổi chưa hợp lệ.",
            "Invalid age."),
    ACCOUNT_PROFILE_BUDGET_NOT_POSITIVE(HttpStatus.UNPROCESSABLE_ENTITY,
            "Ngân sách phải lớn hơn 0.",
            "Budget must be greater than 0."),
    ACCOUNT_PROFILE_ENUM_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Giá trị không có trong danh sách.",
            "Value is not in the allowed list."),
    ACCOUNT_PROFILE_LIST_EMPTY(HttpStatus.UNPROCESSABLE_ENTITY,
            "Danh sách trống — để trống thì bỏ chọn tất cả.",
            "Empty list — send null to clear.");

    private final HttpStatus status;
    private final String messageVi;
    private final String messageEn;

    ErrorCode(HttpStatus status, String messageVi, String messageEn) {
        this.status = status;
        this.messageVi = messageVi;
        this.messageEn = messageEn;
    }

    public HttpStatus status() {
        return status;
    }

    public String messageVi() {
        return messageVi;
    }

    public String messageEn() {
        return messageEn;
    }
}
