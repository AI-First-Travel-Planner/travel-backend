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
            "Empty list — send null to clear."),

    // --- trip-api.md v0.1 §4 (TASK-005) ---
    TRIP_VALIDATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Thông tin chuyến đi chưa hợp lệ.",
            "Trip details are invalid."),
    TRIP_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy chuyến đi.",
            "Trip not found."),
    TRIP_VERSION_CONFLICT(HttpStatus.CONFLICT,
            "Chuyến đi vừa được sửa ở thiết bị khác. Vui lòng tải lại.",
            "The trip was changed on another device. Please reload."),
    // Mã lỗi tại trường (fieldErrors[].code) của TRIP_VALIDATION_FAILED
    TRIP_FIELD_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Vui lòng nhập trường này.",
            "This field is required."),
    TRIP_FIELD_FORMAT_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Định dạng chưa đúng.",
            "Invalid format."),
    TRIP_START_DATE_IN_PAST(HttpStatus.UNPROCESSABLE_ENTITY,
            "Ngày đi không được trước hôm nay.",
            "Start date cannot be in the past."),
    TRIP_END_BEFORE_START(HttpStatus.UNPROCESSABLE_ENTITY,
            "Ngày về không được trước ngày đi.",
            "End date cannot be before start date."),
    TRIP_TOO_MANY_DAYS(HttpStatus.UNPROCESSABLE_ENTITY,
            "Chuyến đi tối đa 14 ngày.",
            "A trip can last at most 14 days."),
    TRIP_DESTINATION_COUNT_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Chọn từ 1 đến 5 điểm đến.",
            "Choose 1 to 5 destinations."),
    TRIP_DESTINATION_NOT_SUPPORTED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Điểm đến chưa được hỗ trợ.",
            "Destination not supported."),
    TRIP_DESTINATIONS_EXCEED_DAYS(HttpStatus.UNPROCESSABLE_ENTITY,
            "Số điểm đến không được nhiều hơn số ngày của chuyến đi.",
            "Number of destinations cannot exceed trip days."),
    TRIP_DESTINATION_DUPLICATED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Điểm đến bị chọn trùng.",
            "Duplicate destination."),
    TRIP_BUDGET_NOT_POSITIVE(HttpStatus.UNPROCESSABLE_ENTITY,
            "Ngân sách phải lớn hơn 0.",
            "Budget must be greater than 0."),
    TRIP_TRAVELER_COUNT_OUT_OF_RANGE(HttpStatus.UNPROCESSABLE_ENTITY,
            "Số người từ 1 đến 20.",
            "Travelers must be between 1 and 20."),
    TRIP_INTERESTS_EMPTY(HttpStatus.UNPROCESSABLE_ENTITY,
            "Danh sách sở thích trống — để trống thì bỏ chọn tất cả.",
            "Empty interests — send null to clear."),
    TRIP_ENUM_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Giá trị không có trong danh sách.",
            "Value is not in the allowed list."),

    // --- place-api.md v0.1 §4 (TASK-008) ---
    PLACE_DESTINATION_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy điểm đến.",
            "Destination not found."),
    // Cũng là fieldErrors[].code tại type, q, limit, offset (contract chưa có mã riêng theo trường — TASK-008 §11)
    PLACE_QUERY_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Điều kiện tìm kiếm chưa hợp lệ.",
            "Invalid search parameters."),

    // --- itinerary-api.md v0.1 §4.1 (TASK-015) ---
    PLANNER_JOB_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy lượt tạo lịch trình.",
            "Generation job not found."),
    PLANNER_JOB_ALREADY_RUNNING(HttpStatus.CONFLICT,
            "Chuyến đi đang được tạo lịch trình, vui lòng chờ.",
            "An itinerary is already being generated for this trip."),
    // TASK-012
    PLANNER_JOB_NOT_COMPLETED(HttpStatus.CONFLICT,
            "Lịch trình chưa tạo xong.",
            "The job has not completed yet."),
    PLANNER_OPTIONS_DISCARDED(HttpStatus.GONE,
            "Các phương án này không còn. Vui lòng mở lại chuyến đi.",
            "These options are no longer available. Please reopen the trip."),
    // TASK-016
    PLANNER_OPTION_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy phương án.",
            "Option not found."),
    ITINERARY_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Chuyến đi chưa có lịch trình.",
            "This trip has no itinerary yet."),

    // --- itinerary-api.md v0.1 §4.2: mã thất bại của job, trả trong PlanJob.failure (response 200), không phải lỗi HTTP ---
    PLANNER_AI_UNAVAILABLE(HttpStatus.OK,
            "Chưa tạo được lịch trình do dịch vụ AI đang lỗi. Lịch trình đã lưu (nếu có) được giữ nguyên.",
            "Could not generate itineraries: AI service error. Your saved itinerary is unchanged."),
    PLANNER_TIMEOUT(HttpStatus.OK,
            "Tạo lịch trình quá lâu, vui lòng thử lại.",
            "Generation took too long, please retry."),
    PLANNER_NO_OPTION(HttpStatus.OK,
            "Chưa tạo được phương án nào cho chuyến đi này. Bạn thử đổi ngày hoặc điểm đến.",
            "No itinerary option could be generated for this trip."),
    PLANNER_PLACE_DATA_UNAVAILABLE(HttpStatus.OK,
            "Điểm đến chưa đủ dữ liệu để tạo lịch trình.",
            "Not enough place data for this destination yet."),
    PLANNER_INTERNAL_ERROR(HttpStatus.OK,
            "Có lỗi khi tạo lịch trình, vui lòng thử lại.",
            "Something went wrong, please retry."),

    // --- Mã lỗi các module mở rộng (check-in, social, costing thực chi, travel assist) ---
    ACTIVITY_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy hoạt động.",
            "Activity not found."),
    INVALID_TIME_RANGE(HttpStatus.BAD_REQUEST,
            "Khoảng thời gian không hợp lệ.",
            "Invalid time range."),
    DUPLICATE_CHECKIN(HttpStatus.CONFLICT,
            "Bạn đã check-in hoạt động này rồi.",
            "You have already checked in to this activity."),
    UNAUTHORIZED(HttpStatus.FORBIDDEN,
            "Bạn không có quyền thực hiện hành động này.",
            "You are not authorized to perform this action."),
    FORBIDDEN(HttpStatus.FORBIDDEN,
            "Truy cập bị từ chối.",
            "Access denied."),
    INVALID_AMOUNT(HttpStatus.BAD_REQUEST,
            "Số tiền không hợp lệ.",
            "Invalid amount."),
    CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy danh mục.",
            "Category not found."),
    PLACE_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy địa điểm.",
            "Place not found."),
    INVALID_PLACE_DATA(HttpStatus.BAD_REQUEST,
            "Dữ liệu địa điểm không hợp lệ.",
            "Invalid place data."),
    INVALID_ITINERARY(HttpStatus.BAD_REQUEST,
            "Lịch trình không hợp lệ.",
            "Invalid itinerary."),
    POST_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy bài viết.",
            "Post not found."),
    REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy bình luận.",
            "Review not found."),
    DUPLICATE_REVIEW(HttpStatus.CONFLICT,
            "Bạn đã đánh giá địa điểm này rồi.",
            "You have already reviewed this place."),
    COMMON_NOT_IMPLEMENTED(HttpStatus.NOT_IMPLEMENTED,
            "Chức năng chưa có nguồn dữ liệu.",
            "This feature has no data source yet."),
    DESTINATION_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy điểm đến.",
            "Destination not found."),
    INVALID_VISIT_DURATION(HttpStatus.UNPROCESSABLE_ENTITY,
            "Thời lượng làm hoạt động vượt qua nửa đêm, hãy chọn giờ bắt đầu sớm hơn hoặc giảm thời lượng.",
            "The activity would run past midnight.");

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
