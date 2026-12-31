package com.aitravelplanner.common.api;

/**
 * Mọi đường dẫn API gom một chỗ (R-BE-11, rule 03 luật 6).
 * Dạng {@code /api/{surface}/v1/{domain}/{resource}} theo {@code _conventions.md} §2.
 */
public final class ApiPaths {

    public static final String HEALTH = "/healthz";

    public static final String APP_V1 = "/api/app/v1";
    public static final String WEB_V1 = "/api/web/v1";

    /** Trang tĩnh điều khoản sử dụng và chính sách quyền riêng tư ({@code static/legal/}), link trả qua GET /account/legal. */
    public static final String LEGAL_PAGES = "/legal";

    /** Trang chờ của link chia sẻ chuyến ({@code community-api.md} §3.12, TASK-207); link đã gửi dùng mãi, không đổi. */
    public static final String SHARE_LINK_PAGE = "/s";
    /** Trang chờ của link mời đi cùng ({@code collab-api.md} §3.8, TASK-212). */
    public static final String JOIN_LINK_PAGE = "/j";

    public static final String ACCOUNT = APP_V1 + "/account";
    public static final String ACCOUNT_LEGAL = ACCOUNT + "/legal";
    public static final String ACCOUNT_ME = ACCOUNT + "/me";
    public static final String ACCOUNT_SIGN_OUT = ACCOUNT + "/sign-out";
    public static final String ACCOUNT_EMAIL_VERIFICATION = ACCOUNT_ME + "/email-verification";
    public static final String ACCOUNT_PASSWORD_RESET_REQUESTS = ACCOUNT + "/password-reset-requests";
    public static final String ACCOUNT_TRAVEL_PROFILE = ACCOUNT_ME + "/travel-profile";
    // account-api.md v1.0 §2.11–2.13 (TASK-044)
    public static final String ACCOUNT_PHONE_REGISTRATIONS = ACCOUNT + "/phone-registrations";
    public static final String ACCOUNT_SESSIONS = ACCOUNT + "/sessions";
    public static final String ACCOUNT_PHONE_PASSWORD_RESETS = ACCOUNT + "/phone-password-resets";
    // account-api.md v1.0 §2.14, §2.15 (TASK-045)
    public static final String ACCOUNT_CONTACT_EMAIL = ACCOUNT_ME + "/contact-email";
    public static final String ACCOUNT_CONTACT_EMAIL_VERIFICATION = ACCOUNT_CONTACT_EMAIL + "/verification";

    public static final String TRIP = APP_V1 + "/trip";
    public static final String TRIP_DESTINATIONS = TRIP + "/destinations";
    public static final String TRIP_TRIPS = TRIP + "/trips";
    public static final String TRIP_TRIP_BY_ID = TRIP_TRIPS + "/{tripId}";
    // collab-api.md v0.1 §2 (TASK-212)
    public static final String TRIP_MEMBERS = TRIP_TRIP_BY_ID + "/members";
    public static final String TRIP_MEMBER = TRIP_MEMBERS + "/{memberId}";
    public static final String TRIP_LEAVE = TRIP_TRIP_BY_ID + "/leave";
    public static final String TRIP_OWNERSHIP_TRANSFER = TRIP_TRIP_BY_ID + "/ownership-transfer";
    public static final String TRIP_TRIP_INVITATIONS = TRIP_TRIP_BY_ID + "/invitations";
    public static final String TRIP_TRIP_INVITATION = TRIP_TRIP_INVITATIONS + "/{invitationId}";
    public static final String TRIP_JOIN_CODE = TRIP_TRIP_BY_ID + "/join-code";
    public static final String TRIP_TRIP_JOIN_REQUEST = TRIP_TRIP_BY_ID + "/join-requests/{requestId}";
    public static final String TRIP_JOIN_REQUEST_APPROVE = TRIP_TRIP_JOIN_REQUEST + "/approve";
    public static final String TRIP_JOIN_REQUEST_REJECT = TRIP_TRIP_JOIN_REQUEST + "/reject";
    public static final String TRIP_INVITATIONS = TRIP + "/invitations";
    public static final String TRIP_INVITATION_ACCEPT = TRIP_INVITATIONS + "/{invitationId}/accept";
    public static final String TRIP_INVITATION_DECLINE = TRIP_INVITATIONS + "/{invitationId}/decline";
    public static final String TRIP_JOIN_REQUESTS = TRIP + "/join-requests";
    public static final String TRIP_JOIN_REQUEST = TRIP_JOIN_REQUESTS + "/{requestId}";

    public static final String PLACE = APP_V1 + "/place";
    public static final String PLACE_DESTINATION_PLACES = PLACE + "/destinations/{destinationId}/places";
    public static final String PLACE_BY_ID = PLACE + "/places/{placeId}";
    public static final String PLACE_NEARBY = PLACE_BY_ID + "/nearby";

    public static final String PLANNER = APP_V1 + "/planner";
    public static final String PLANNER_TRIP_PLAN_JOBS = PLANNER + "/trips/{tripId}/plan-jobs";
    public static final String PLANNER_PLAN_JOB_BY_ID = PLANNER + "/plan-jobs/{jobId}";
    public static final String PLANNER_PLAN_JOB_OPTIONS = PLANNER_PLAN_JOB_BY_ID + "/options";
    public static final String PLANNER_PLAN_JOB_OPTION_REPORT = PLANNER_PLAN_JOB_OPTIONS + "/{optionId}/report";

    public static final String ITINERARY = APP_V1 + "/itinerary";
    public static final String ITINERARY_TRIP_ITINERARY = ITINERARY + "/trips/{tripId}/itinerary";
    public static final String ITINERARY_TRIP_SELECTION = ITINERARY_TRIP_ITINERARY + "/selection";
    public static final String ITINERARY_TRIP_ACTIVITIES = ITINERARY_TRIP_ITINERARY + "/activities";
    public static final String ITINERARY_TRIP_ACTIVITY = ITINERARY_TRIP_ACTIVITIES + "/{activityId}";
    public static final String ITINERARY_TRIP_BACKUP_SWAP = ITINERARY_TRIP_ACTIVITY + "/backup-swap";
    public static final String ITINERARY_TRIP_UNSCHEDULED_SUGGESTION =
            ITINERARY_TRIP_ITINERARY + "/unscheduled-suggestions/{suggestionId}";
    public static final String ITINERARY_TRIP_OPTIMIZATIONS = ITINERARY_TRIP_ITINERARY + "/optimizations";
    public static final String ROUTING = APP_V1 + "/routing";
    public static final String ROUTING_TRIP_ITINERARY_MAP = ROUTING + "/trips/{tripId}/itinerary/map";
    public static final String ROUTING_DESTINATION_ORDER = ROUTING + "/destination-order";

    // community-api.md v0.1.1 (CR-007, chain CH-046-community)
    public static final String COMMUNITY = APP_V1 + "/community";
    public static final String COMMUNITY_ME_PROFILE = COMMUNITY + "/me/profile";
    public static final String COMMUNITY_ME_AVATAR = COMMUNITY_ME_PROFILE + "/avatar";
    public static final String COMMUNITY_USERNAME_AVAILABILITY = COMMUNITY + "/usernames/{username}/availability";
    public static final String COMMUNITY_PROFILE = COMMUNITY + "/profiles/{accountId}";
    public static final String COMMUNITY_PROFILE_SEARCH = COMMUNITY + "/profiles/search";
    public static final String COMMUNITY_PROFILE_BY_USERNAME = COMMUNITY + "/profiles/by-username/{username}";
    public static final String COMMUNITY_PROFILE_FOLLOW = COMMUNITY + "/profiles/{accountId}/follow";
    public static final String COMMUNITY_PROFILE_FOLLOWERS = COMMUNITY + "/profiles/{accountId}/followers";
    public static final String COMMUNITY_PROFILE_FOLLOWING = COMMUNITY + "/profiles/{accountId}/following";
    public static final String COMMUNITY_BLOCK = COMMUNITY + "/blocks/{accountId}";
    public static final String COMMUNITY_ME_SHARES = COMMUNITY + "/me/shares";
    public static final String COMMUNITY_ME_BLOCKS = COMMUNITY + "/me/blocks";
    public static final String COMMUNITY_TRIP_SHARE = COMMUNITY + "/trips/{tripId}/share";
    public static final String COMMUNITY_TRIP_SHARE_LINK_ROTATION = COMMUNITY_TRIP_SHARE + "/link-rotation";
    public static final String COMMUNITY_SHARED_TRIP = COMMUNITY + "/shared-trips/{sharedTripId}";
    public static final String COMMUNITY_SHARED_TRIP_COPIES = COMMUNITY_SHARED_TRIP + "/copies";
    public static final String COMMUNITY_ME_SAVED = COMMUNITY + "/me/saved";
    public static final String COMMUNITY_SAVED_PLACE = COMMUNITY + "/me/saved/places/{placeId}";
    public static final String COMMUNITY_SAVED_SHARED_TRIP = COMMUNITY + "/me/saved/shared-trips/{sharedTripId}";
    public static final String COMMUNITY_PLACE_REVIEWS = COMMUNITY + "/places/{placeId}/reviews";
    public static final String COMMUNITY_PLACE_MY_REVIEW = COMMUNITY_PLACE_REVIEWS + "/me";
    public static final String COMMUNITY_PLACE_REVIEW_SUMMARY = COMMUNITY + "/places/{placeId}/review-summary";
    public static final String COMMUNITY_PLACE_SHARED_TRIPS = COMMUNITY + "/places/{placeId}/shared-trips";
    public static final String COMMUNITY_SHARED_TRIP_BY_LINK = COMMUNITY + "/shared-trips/by-link/{linkToken}";
    public static final String COMMUNITY_PROFILE_SHARED_TRIPS = COMMUNITY + "/profiles/{accountId}/shared-trips";
    public static final String COMMUNITY_HIDDEN_AUTHOR = COMMUNITY + "/hidden-authors/{accountId}";
    public static final String COMMUNITY_HIDDEN_POST = COMMUNITY + "/hidden-posts/{postId}";
    public static final String COMMUNITY_REPORTS = COMMUNITY + "/reports";
    public static final String COMMUNITY_FEED = COMMUNITY + "/feed";
    public static final String COMMUNITY_CHECKIN_PLACE_SUGGESTIONS = COMMUNITY + "/checkin/place-suggestions";
    public static final String COMMUNITY_POSTS = COMMUNITY + "/posts";
    public static final String COMMUNITY_POST = COMMUNITY_POSTS + "/{postId}";
    public static final String COMMUNITY_POST_TRIP = COMMUNITY_POST + "/trip";
    public static final String TRIP_MEMORIES = TRIP_TRIP_BY_ID + "/memories";
    public static final String COMMUNITY_PROFILE_CHECK_INS = COMMUNITY + "/profiles/{accountId}/check-ins";
    public static final String COMMUNITY_SAVED_CHECK_IN = COMMUNITY + "/me/saved/check-ins/{postId}";
    public static final String COMMUNITY_POST_LIKE = COMMUNITY + "/posts/{postId}/like";
    public static final String COMMUNITY_POST_COMMENTS = COMMUNITY + "/posts/{postId}/comments";
    public static final String COMMUNITY_POST_COMMENT = COMMUNITY_POST_COMMENTS + "/{commentId}";
    public static final String COMMUNITY_POST_COMMENT_LIKE = COMMUNITY_POST_COMMENT + "/like";

    // notification-api.md v0.1 (CR-009, TASK-068)
    public static final String NOTIFICATION = APP_V1 + "/notification";
    public static final String NOTIFICATION_NOTIFICATIONS = NOTIFICATION + "/notifications";
    public static final String NOTIFICATION_READ = NOTIFICATION_NOTIFICATIONS + "/{notificationId}/read";
    public static final String NOTIFICATION_READ_ALL = NOTIFICATION_NOTIFICATIONS + "/read-all";
    public static final String NOTIFICATION_UNREAD_COUNT = NOTIFICATION + "/unread-count";
    public static final String NOTIFICATION_SETTINGS = NOTIFICATION + "/settings";
    public static final String NOTIFICATION_DEVICE = NOTIFICATION + "/devices/{deviceId}";

    // media-api.md v0.1.1 (CR-008, TASK-070)
    public static final String MEDIA = APP_V1 + "/media";
    public static final String MEDIA_UPLOADS = MEDIA + "/uploads";
    public static final String MEDIA_UPLOAD_COMPLETE = MEDIA_UPLOADS + "/{mediaId}/complete";
    public static final String MEDIA_BY_ID = MEDIA + "/{mediaId}";
    /** Kho ảnh giả ({@code media-api.md} §5): chỉ có khi {@code INTEGRATION_MEDIA=mock}, ngoài surface {@code app}. */
    public static final String MOCK_MEDIA = "/mock/media";
    public static final String MOCK_MEDIA_UPLOAD = MOCK_MEDIA + "/upload";
    public static final String MOCK_MEDIA_FILE = MOCK_MEDIA + "/files/{token}";

    // assistant-api.md v0.1 (CR-011, TASK-073)
    public static final String ASSISTANT = APP_V1 + "/assistant";
    public static final String ASSISTANT_MESSAGES = ASSISTANT + "/messages";
    public static final String ASSISTANT_MESSAGE = ASSISTANT_MESSAGES + "/{messageId}";
    public static final String ASSISTANT_QUOTA = ASSISTANT + "/quota";
    public static final String ASSISTANT_TRIPS = ASSISTANT + "/trips";
    public static final String ASSISTANT_TRIP_MESSAGES = ASSISTANT_TRIPS + "/{tripId}/messages";

    // chat-api.md v0.1 (CR-023, TASK-193, TASK-194)
    public static final String CHAT = APP_V1 + "/chat";
    public static final String CHAT_CONVERSATIONS = CHAT + "/conversations";
    public static final String CHAT_DIRECT = CHAT + "/direct";
    public static final String CHAT_TRIP_GROUP = CHAT + "/trips/{tripId}/group";
    public static final String CHAT_CONTACTS = CHAT + "/contacts";
    public static final String CHAT_SEARCH = CHAT + "/search";
    public static final String CHAT_SHARES = CHAT + "/shares";
    public static final String CHAT_MESSAGES = CHAT_CONVERSATIONS + "/{conversationId}/messages";
    public static final String CHAT_MESSAGE = CHAT_MESSAGES + "/{messageId}";
    public static final String CHAT_MESSAGE_HEART = CHAT_MESSAGE + "/heart";
    public static final String CHAT_READ = CHAT_CONVERSATIONS + "/{conversationId}/read";
    public static final String CHAT_MUTE = CHAT_CONVERSATIONS + "/{conversationId}/mute";

    // realtime-api.md v0.1 (CR-026, TASK-202)
    public static final String REALTIME = APP_V1 + "/realtime";
    public static final String REALTIME_TICKETS = REALTIME + "/tickets";
    public static final String REALTIME_SOCKET = REALTIME + "/socket";

    // tour-api.md v0.1 (CR-028, TASK-218)
    public static final String TOUR = APP_V1 + "/tour";
    public static final String TOUR_TOURS = TOUR + "/tours";
    public static final String TOUR_TOUR = TOUR_TOURS + "/{tourId}";

    // expense-api.md v0.1 (CR-029, TASK-219)
    public static final String EXPENSE = APP_V1 + "/expense/trips/{tripId}";
    public static final String EXPENSE_SUMMARY = EXPENSE + "/summary";
    public static final String EXPENSE_EXPENSES = EXPENSE + "/expenses";
    public static final String EXPENSE_EXPENSE = EXPENSE_EXPENSES + "/{expenseId}";

    private ApiPaths() {
    }
}
