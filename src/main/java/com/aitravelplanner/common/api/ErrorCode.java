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
    // --- account-api.md v0.3 §4.2 (TASK-034) ---
    ACCOUNT_EMAIL_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Email không đúng định dạng.",
            "Invalid email format."),
    ACCOUNT_EMAIL_ALREADY_VERIFIED(HttpStatus.CONFLICT,
            "Email đã được xác minh.",
            "Email is already verified."),
    ACCOUNT_EMAIL_VERIFICATION_NOT_REQUIRED(HttpStatus.CONFLICT,
            "Tài khoản Google không cần xác minh email.",
            "Google accounts do not need email verification."),
    ACCOUNT_EMAIL_SEND_FAILED(HttpStatus.SERVICE_UNAVAILABLE,
            "Chưa gửi được email, vui lòng thử lại.",
            "Could not send the email, please retry."),
    ACCOUNT_PASSWORD_RESET_NOT_AVAILABLE(HttpStatus.CONFLICT,
            "Chưa đặt lại mật khẩu được cho email này (xem lý do).",
            "Password reset is not available for this email (see reason)."),
    // --- account-api.md v1.0 §4.2 (TASK-044) ---
    ACCOUNT_REGISTRATION_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Thông tin đăng ký chưa hợp lệ.",
            "Some registration fields are invalid."),
    ACCOUNT_PASSWORD_LENGTH_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Mật khẩu cần từ 8 đến 128 ký tự.",
            "Password must be 8 to 128 characters."),
    ACCOUNT_PHONE_NOT_SUPPORTED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Hiện chỉ hỗ trợ số điện thoại Việt Nam.",
            "Only Vietnamese phone numbers are supported."),
    ACCOUNT_PHONE_ALREADY_REGISTERED(HttpStatus.CONFLICT,
            "Số này đã có tài khoản. Đăng nhập hoặc đặt lại mật khẩu.",
            "This number already has an account. Sign in or reset your password."),
    ACCOUNT_CONTACT_EMAIL_IN_USE(HttpStatus.CONFLICT,
            "Email này đã được dùng cho tài khoản khác.",
            "This email is already used by another account."),
    ACCOUNT_CONTACT_EMAIL_NOT_APPLICABLE(HttpStatus.CONFLICT,
            "Tài khoản này dùng email đăng nhập, không cần email liên hệ.",
            "This account already signs in with an email."),
    ACCOUNT_CONTACT_EMAIL_NOT_SET(HttpStatus.CONFLICT,
            "Bạn chưa thêm email liên hệ.",
            "No contact email has been added."),
    AUTH_INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED,
            "Số điện thoại hoặc mật khẩu chưa đúng.",
            "Incorrect phone number or password."),
    AUTH_SIGN_IN_LOCKED(HttpStatus.TOO_MANY_REQUESTS,
            "Bạn nhập sai nhiều lần. Vui lòng thử lại sau 15 phút.",
            "Too many failed attempts. Please retry in 15 minutes."),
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
    // TASK-025 (itinerary-api.md v0.4 §2.8, §2.9, §4.1)
    ITINERARY_VERSION_CONFLICT(HttpStatus.CONFLICT,
            "Lịch trình vừa được sửa ở thiết bị khác. Vui lòng tải lại.",
            "The itinerary was changed on another device. Please reload."),
    ITINERARY_VALIDATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Chỉnh sửa chưa hợp lệ.",
            "Invalid itinerary changes."),
    // 404 ở PATCH …/activities/{activityId}; cũng là fieldErrors[].code của ITINERARY_VALIDATION_FAILED
    ITINERARY_ACTIVITY_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy hoạt động.",
            "Activity not found."),
    // Mã lỗi tại trường (fieldErrors[].code) của ITINERARY_VALIDATION_FAILED
    ITINERARY_ACTIVITY_TIME_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Giờ bắt đầu phải trước giờ kết thúc.",
            "Start time must be before end time."),
    ITINERARY_TIME_FORMAT_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Giờ không đúng định dạng.",
            "Invalid time format."),
    ITINERARY_DAYS_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY,
            "Danh sách ngày không khớp lịch trình.",
            "Days do not match the itinerary."),
    ITINERARY_ACTIVITY_DUPLICATED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Hoạt động bị lặp.",
            "Duplicate activity."),
    ITINERARY_PLACE_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_ENTITY,
            "Địa điểm không thuộc điểm đến của chuyến đi.",
            "Place is not in this trip's destinations."),
    // TASK-019 (itinerary-api.md v0.4 §2.5, §4.1)
    PLANNER_REPORT_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Nội dung báo chưa hợp lệ.",
            "Invalid report."),
    // Mã lỗi tại trường (fieldErrors[].code) của PLANNER_REPORT_INVALID
    PLANNER_REPORT_REASON_TOO_LONG(HttpStatus.UNPROCESSABLE_ENTITY,
            "Lý do quá dài.",
            "Reason is too long."),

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
    // TASK-032 (route-api.md v0.1 §4)
    ROUTING_DATE_NOT_IN_ITINERARY(HttpStatus.UNPROCESSABLE_ENTITY,
            "Ngày này không có trong lịch trình.",
            "This date is not in the itinerary."),
    // TASK-035 (route-api.md v0.2 §4)
    ROUTING_ORDER_NOT_APPLICABLE(HttpStatus.UNPROCESSABLE_ENTITY,
            "Cần ít nhất 2 điểm đến để đề xuất thứ tự.",
            "At least 2 destinations are required."),
    ROUTING_QUERY_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Danh sách điểm đến chưa hợp lệ.",
            "Invalid destination list."),
    // --- community-api.md v0.1.1 §4 (TASK-046) ---
    COMMUNITY_USERNAME_TAKEN(HttpStatus.CONFLICT,
            "Tên này đã có người dùng.",
            "This username is taken."),
    // --- community-api.md v0.1.2 §4 (TASK-047) ---
    COMMUNITY_PROFILE_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy người dùng.",
            "User not found."),
    COMMUNITY_PROFILE_PRIVATE(HttpStatus.FORBIDDEN,
            "Tài khoản này đang riêng tư.",
            "This account is private."),
    COMMUNITY_FOLLOW_SELF(HttpStatus.UNPROCESSABLE_ENTITY,
            "Bạn không thể tự theo dõi mình.",
            "You cannot follow yourself."),
    // --- community-api.md v0.1.2 §4 (TASK-048) ---
    COMMUNITY_BLOCK_SELF(HttpStatus.UNPROCESSABLE_ENTITY,
            "Bạn không thể tự chặn mình.",
            "You cannot block yourself."),
    COMMUNITY_BLOCKED(HttpStatus.CONFLICT,
            "Bạn đã chặn người này. Bỏ chặn để tiếp tục.",
            "You have blocked this user. Unblock to continue."),
    // --- community-api.md v0.1.2 §4 (TASK-049) ---
    COMMUNITY_REPORT_TARGET_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy nội dung cần báo cáo.",
            "Reported content not found."),
    COMMUNITY_REPORT_SELF(HttpStatus.UNPROCESSABLE_ENTITY,
            "Bạn không thể báo cáo chính mình.",
            "You cannot report yourself."),
    // --- community-api.md v0.1.2 §4 (TASK-052) ---
    COMMUNITY_TRIP_NOT_SHAREABLE(HttpStatus.CONFLICT,
            "Chọn xong lịch trình rồi mới chia sẻ được.",
            "Choose an itinerary before sharing this trip."),
    COMMUNITY_SHARE_PRIVATE(HttpStatus.CONFLICT,
            "Chuyến đang ở chế độ riêng tư.",
            "This trip is private."),
    // --- community-api.md v0.1.2 §4 (TASK-054) ---
    COMMUNITY_SHARED_TRIP_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy chuyến đi được chia sẻ.",
            "Shared trip not found."),
    // --- community-api.md v0.1.2 §4 (TASK-055) ---
    COMMUNITY_POST_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy bài đăng.",
            "Post not found."),
    // --- community-api.md v0.1.2 §4 (TASK-057) ---
    COMMUNITY_COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy bình luận.",
            "Comment not found."),
    COMMUNITY_COMMENT_PARENT_INVALID(HttpStatus.UNPROCESSABLE_ENTITY,
            "Không trả lời được bình luận này.",
            "Cannot reply to this comment."),
    /** TASK-060: chuyến nguồn không còn lịch trình, người gọi chưa chép ({@code community-api.md} §2.9). */
    COMMUNITY_COPY_NO_ITINERARY(HttpStatus.CONFLICT,
            "Chuyến này chưa có lịch trình để chép.",
            "This trip has no itinerary to copy."),
    COMMUNITY_COPY_OWN_TRIP(HttpStatus.UNPROCESSABLE_ENTITY,
            "Đây là chuyến của bạn.",
            "This is your own trip."),
    /** TASK-061: địa điểm không có hoặc ngừng dùng ({@code community-api.md} §2.10). */
    COMMUNITY_PLACE_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Không tìm thấy địa điểm.",
            "Place not found."),
    /** TASK-062: lưu chuyến của chính mình ({@code community-api.md} §2.10). */
    COMMUNITY_SAVE_OWN_TRIP(HttpStatus.UNPROCESSABLE_ENTITY,
            "Đây là chuyến của bạn.",
            "This is your own trip."),
    /** TASK-064: xoá đánh giá chưa có ({@code community-api.md} §2.11). */
    COMMUNITY_REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Bạn chưa đánh giá địa điểm này.",
            "You have not reviewed this place."),
    // --- notification-api.md v0.1 §4 (TASK-068) ---
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND,
            "Thông báo này không còn.",
            "This notification is no longer available.");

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
