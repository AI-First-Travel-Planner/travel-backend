package com.aitravelplanner.social.api;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full-stack integration test (Spring Security + Account guard + JPA + PostgreSQL/PostGIS) cho module Social:
 * BUG-SOCIAL-001..004, chia sẻ lịch trình thực (6.1), lưu/bỏ lưu lịch trình (6.2), sửa/xoá bài và bình luận,
 * danh sách theo dõi phân trang và tính toàn vẹn CSDL.
 */
@WebLayerTest
class SocialCommunityIT {

    private static final String TOKEN_A = MockIdentityProvider.TOKEN_USER_A;
    private static final String TOKEN_B = MockIdentityProvider.TOKEN_USER_B;
    private static final UUID USER_A = MockAccountSeeder.USER_A_ID;
    private static final UUID USER_B = MockAccountSeeder.USER_B_ID;
    private static final UUID MISSING_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    private static final String DA_NANG = "01900000-0000-7000-8000-000000000002";
    private static final String PLACE_P01 = "01900000-0000-7000-8000-0000000e0201";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void resetDatabase() {
        jdbc.update("DELETE FROM vote");
        jdbc.update("DELETE FROM report");
        jdbc.update("DELETE FROM saved_itinerary");
        jdbc.update("DELETE FROM review");
        jdbc.update("DELETE FROM post_like");
        jdbc.update("DELETE FROM post_comment");
        jdbc.update("DELETE FROM community_post");
        jdbc.update("DELETE FROM social_follow");
        jdbc.update("DELETE FROM social_profile");
        TestData.reset(jdbc);
    }

    private static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private String createPost(String token, String title, String content, boolean isPublic, String itineraryId)
            throws Exception {
        String itJson = itineraryId == null ? "null" : "\"" + itineraryId + "\"";
        String body = "{\"title\":\"" + title + "\",\"content\":\"" + content + "\",\"mediaUrls\":[],\"isPublic\":"
                + isPublic + ",\"itineraryId\":" + itJson + "}";
        String res = mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts"), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$.data.id");
    }

    private String addComment(String token, String postId, String content, String parentId) throws Exception {
        String parentJson = parentId == null ? "null" : "\"" + parentId + "\"";
        String body = "{\"content\":\"" + content + "\",\"parentCommentId\":" + parentJson + "}";
        String res = mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts/{postId}/comments", postId), token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$.data.id");
    }

    private record TripFixture(String tripId, String itineraryId) {
    }

    /** Tạo Trip + plan_option + chốt Itinerary hợp lệ qua API chính thức của Trip/Itinerary. */
    private TripFixture createItineraryFixture(String token) throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        LocalDate end = start.plusDays(1);
        String tripBody = "{\"destinationIds\":[\"" + DA_NANG + "\"],\"startDate\":\"" + start
                + "\",\"endDate\":\"" + end + "\",\"budgetVnd\":9000000,\"travelerCount\":2}";
        String tripRes = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tripBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String tripId = JsonPath.read(tripRes, "$.data.id");

        UUID jobId = UUID.randomUUID();
        UUID optionId = UUID.randomUUID();
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', 'succeeded', now())",
                jobId, UUID.fromString(tripId));
        String snapshot = "{\"violations\":[],\"calendarDays\":2,\"timezone\":\"Asia/Ho_Chi_Minh\",\"days\":["
                + "{\"date\":\"" + start + "\",\"dayIndex\":1,\"destinationId\":\"" + DA_NANG
                + "\",\"isIntercityTravelDay\":false,\"activities\":[{\"id\":\"" + UUID.randomUUID()
                + "\",\"place\":{\"id\":\"" + PLACE_P01 + "\",\"type\":\"attraction\"},\"startTime\":\"09:00\","
                + "\"endTime\":\"10:00\",\"isPinned\":false,\"isManuallyEdited\":false,\"warnings\":[]}],\"legs\":[],"
                + "\"diningOptions\":[]},"
                + "{\"date\":\"" + end + "\",\"dayIndex\":2,\"destinationId\":\"" + DA_NANG
                + "\",\"isIntercityTravelDay\":false,\"activities\":[],\"legs\":[],\"diningOptions\":[]}"
                + "],\"unscheduledSuggestions\":[],\"lodgingOptions\":[],\"costEstimate\":{}}";
        jdbc.update("INSERT INTO plan_option (id, job_id, rank, kind, snapshot, created_at) "
                + "VALUES (?, ?, 1, 'valid', ?::jsonb, now())", optionId, jobId, snapshot);

        mvc.perform(authed(post(ApiPaths.ITINERARY_TRIP_SELECTION, tripId), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobId\":\"" + jobId + "\",\"optionId\":\"" + optionId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.tripId").value(tripId));
        String itineraryId = jdbc.queryForObject("SELECT id::text FROM public.itinerary WHERE trip_id = ?::uuid",
                String.class, tripId);
        return new TripFixture(tripId, itineraryId);
    }

    @Test
    void securityAndRegistrationGuard_areEnforcedOnSocialEndpoints() throws Exception {
        mvc.perform(get(ApiPaths.COMMUNITY + "/posts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));

        mvc.perform(get(ApiPaths.COMMUNITY + "/posts").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_INVALID"));

        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/posts"), MockIdentityProvider.TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));

        String legal = mvc.perform(get(ApiPaths.ACCOUNT_LEGAL))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String terms = JsonPath.read(legal, "$.data.termsVersion");

        mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), MockIdentityProvider.TOKEN_GOOGLE_NEW)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consent\":{\"accepted\":true,\"termsVersion\":\"" + terms + "\"}}"))
                .andExpect(status().isCreated());

        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/posts"), MockIdentityProvider.TOKEN_GOOGLE_NEW))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void bug001_and_stage6_1_browseItinerariesAndShareRealItineraryEndToEnd() throws Exception {
        TripFixture fixture = createItineraryFixture(TOKEN_A);

        String regularPost = createPost(TOKEN_A, "Bài viết thường", "Chỉ là ghi chú", true, null);
        String privateShared = createPost(TOKEN_A, "Lịch riêng tư", "Chưa công khai", false, fixture.itineraryId());
        String shared1 = createPost(TOKEN_A, "Đà Nẵng ngày 1", "Chia sẻ lịch 1", true, fixture.itineraryId());
        Thread.sleep(5);
        String shared2 = createPost(TOKEN_A, "Đà Nẵng ngày 2", "Chia sẻ lịch 2", true, fixture.itineraryId());

        // B duyệt lịch trình cộng đồng: chỉ thấy shared2 rồi shared1 (mới nhất trước), tuyệt đối không có bài thường/riêng tư
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/itineraries"), TOKEN_B)
                        .param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(shared2))
                .andExpect(jsonPath("$.data[0].itineraryId").value(fixture.itineraryId()))
                .andExpect(jsonPath("$.pagination.total").value(2));

        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/itineraries"), TOKEN_B)
                        .param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(shared1))
                .andExpect(jsonPath("$.pagination.offset").value(1))
                .andExpect(jsonPath("$.pagination.total").value(2));

        // News feed có cả bài thường và 2 bài chia sẻ công khai (tổng 3), không có bài riêng tư
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/posts"), TOKEN_B)
                        .param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.total").value(3))
                .andExpect(jsonPath("$.data[?(@.id == '" + regularPost + "')]").exists())
                .andExpect(jsonPath("$.data[?(@.id == '" + privateShared + "')]").isEmpty());

        // Bài của bản thân A trả về đủ cả 4 bài (gồm cả privateShared)
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/posts/me"), TOKEN_A)
                        .param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.total").value(4))
                .andExpect(jsonPath("$.data[?(@.id == '" + privateShared + "')]").exists());

        // B không thể tự ý chia sẻ itinerary thuộc về A
        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts"), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Lấy trộm\",\"content\":\"Không được phép\",\"isPublic\":true,\"itineraryId\":\""
                                + fixture.itineraryId() + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("ITINERARY_NOT_FOUND"));

        // Chia sẻ itineraryId không tồn tại -> 404 ITINERARY_NOT_FOUND
        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts"), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Sai ID\",\"content\":\"x\",\"isPublic\":true,\"itineraryId\":\""
                                + MISSING_ID + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("ITINERARY_NOT_FOUND"));

        // Kiểm tra quy tắc business: chia sẻ công khai KHÔNG công khai dữ liệu Trip/Itinerary cá nhân của A cho B
        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, fixture.tripId()), TOKEN_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        mvc.perform(authed(get(ApiPaths.ITINERARY_TRIP_ITINERARY, fixture.tripId()), TOKEN_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
    }

    @Test
    void bug002_003_004_privatePostAuthorizationAndDbIntegrity() throws Exception {
        String privatePost = createPost(TOKEN_A, "Nhật ký riêng", "Nội dung riêng tư", false, null);
        String publicPost = createPost(TOKEN_A, "Bài công khai", "Nội dung công khai", true, null);

        // Chủ bài A tự bình luận và thích bài riêng tư thành công
        String ownerComment = addComment(TOKEN_A, privatePost, "Ghi chú của chủ bài", null);
        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts/{postId}/like", privatePost), TOKEN_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.liked").value(true))
                .andExpect(jsonPath("$.data.likeCount").value(1));

        // Chủ bài A xem được chi tiết và danh sách bình luận thật trên bài riêng tư
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/posts/{postId}", privatePost), TOKEN_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(privatePost));
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/posts/{postId}/comments", privatePost), TOKEN_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(ownerComment))
                .andExpect(jsonPath("$.data[0].content").value("Ghi chú của chủ bài"));

        // Người khác B không được xem chi tiết, bình luận, like, unlike, hoặc thêm bình luận vào bài riêng tư
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/posts/{postId}", privatePost), TOKEN_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));

        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/posts/{postId}/comments", privatePost), TOKEN_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));

        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts/{postId}/like", privatePost), TOKEN_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));

        mvc.perform(authed(delete(ApiPaths.COMMUNITY + "/posts/{postId}/like", privatePost), TOKEN_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));

        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts/{postId}/comments", privatePost), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Bình luận trái phép\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));

        // Reply trên bài công khai nhưng parentCommentId trỏ tới bình luận của bài riêng tư -> 404 (không lộ)
        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts/{postId}/comments", publicPost), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Dò parentId riêng tư\",\"parentCommentId\":\"" + ownerComment + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));

        // B sửa/xoá bình luận trên bài riêng tư của A -> 404
        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/posts/{postId}/comments/{cid}", privatePost, ownerComment), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Sửa trộm\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(authed(delete(ApiPaths.COMMUNITY + "/posts/{postId}/comments/{cid}", privatePost, ownerComment), TOKEN_B))
                .andExpect(status().isNotFound());

        // CSDL tuyệt đối không bị B thay đổi
        assertThat(count("SELECT count(*) FROM public.post_like WHERE post_id = ?::uuid AND account_id = ?::uuid",
                privatePost, USER_B.toString())).isZero();
        assertThat(count("SELECT count(*) FROM public.post_like WHERE post_id = ?::uuid", privatePost)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM public.post_comment WHERE post_id = ?::uuid", privatePost)).isEqualTo(1);

        // Nếu bài chuyển từ công khai -> riêng tư sau khi B từng bình luận, B vẫn bị chặn xoá trên bài riêng tư
        String bComment = addComment(TOKEN_B, publicPost, "Bình luận lúc công khai", null);
        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/posts/{postId}", publicPost), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Bài công khai\",\"content\":\"Đã ẩn\",\"mediaUrls\":[],\"isPublic\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isPublic").value(false));
        mvc.perform(authed(delete(ApiPaths.COMMUNITY + "/posts/{postId}/comments/{cid}", publicPost, bComment), TOKEN_B))
                .andExpect(status().isNotFound());
        assertThat(count("SELECT count(*) FROM public.post_comment WHERE id = ?::uuid", bComment)).isEqualTo(1);
    }

    @Test
    void stage6_2_saveAndUnsaveItineraryAuthorizationAndIdempotency() throws Exception {
        TripFixture privateTrip = createItineraryFixture(TOKEN_A);
        TripFixture publicTrip = createItineraryFixture(TOKEN_A);
        createPost(TOKEN_A, "Lịch riêng", "Chưa công khai", false, privateTrip.itineraryId());

        // B không thể lưu lịch trình riêng tư hoặc chỉ mới gắn vào bài riêng tư -> 404, 0 dòng DB
        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/itineraries/{id}/save", privateTrip.itineraryId()), TOKEN_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("ITINERARY_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM public.saved_itinerary")).isZero();

        // Chính chủ A lưu được lịch trình của mình kể cả chưa đăng công khai
        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/itineraries/{id}/save", privateTrip.itineraryId()), TOKEN_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.saved").value(true));

        // A chia sẻ công khai publicTrip -> B lưu được, lưu trùng không tạo bản ghi trùng
        createPost(TOKEN_A, "Lịch công khai", "Mời tham khảo", true, publicTrip.itineraryId());
        for (int i = 0; i < 2; i++) {
            mvc.perform(authed(post(ApiPaths.COMMUNITY + "/itineraries/{id}/save", publicTrip.itineraryId()), TOKEN_B))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.saved").value(true))
                    .andExpect(jsonPath("$.data.itineraryId").value(publicTrip.itineraryId()));
        }
        assertThat(count("SELECT count(*) FROM public.saved_itinerary WHERE account_id = ?::uuid AND itinerary_id = ?::uuid",
                USER_B.toString(), publicTrip.itineraryId())).isEqualTo(1);

        // Danh sách đã lưu tách biệt theo từng tài khoản đang đăng nhập
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/itineraries/saved"), TOKEN_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].itineraryId").value(publicTrip.itineraryId()));
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/itineraries/saved"), TOKEN_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].itineraryId").value(privateTrip.itineraryId()));

        // Bỏ lưu nhiều lần idempotent
        for (int i = 0; i < 2; i++) {
            mvc.perform(authed(delete(ApiPaths.COMMUNITY + "/itineraries/{id}/save", publicTrip.itineraryId()), TOKEN_B))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.saved").value(false));
        }
        assertThat(count("SELECT count(*) FROM public.saved_itinerary WHERE account_id = ?::uuid", USER_B.toString()))
                .isZero();
    }

    @Test
    void postCommentEditDelete_andFollowPagination_workEndToEnd() throws Exception {
        // Hồ sơ & follow
        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/profile/me"), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Trần An\",\"avatarUrl\":\"https://img/a.png\",\"bio\":\"Hà Nội\"}"))
                .andExpect(status().isOk());
        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/profile/me"), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Lê Bình\"}"))
                .andExpect(status().isOk());

        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/profiles/{id}/follow", USER_A), TOKEN_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.followerCount").value(1));
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/profiles/{id}/followers", USER_A), TOKEN_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data[0].displayName").value("Lê Bình"))
                .andExpect(jsonPath("$.pagination.total").value(1));
        mvc.perform(authed(get(ApiPaths.COMMUNITY + "/profiles/{id}/following", USER_B), TOKEN_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data[0].displayName").value("Trần An"));

        // Sửa & xoá bình luận, sửa & xoá bài viết (kèm cascade like/comment)
        String post1 = createPost(TOKEN_A, "Bài 1", "Nội dung 1", true, null);
        String post2 = createPost(TOKEN_A, "Bài 2", "Nội dung 2", true, null);
        String comment1 = addComment(TOKEN_B, post1, "Bình luận ban đầu", null);

        // Chặn trả lời bình luận thuộc bài công khai khác -> 422
        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts/{postId}/comments", post2), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Trả lời nhầm bài\",\"parentCommentId\":\"" + comment1 + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));

        // A không sửa được bình luận của B -> 403; B tự sửa được
        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/posts/{postId}/comments/{cid}", post1, comment1), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Sửa hộ\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));

        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/posts/{postId}/comments/{cid}", post1, comment1), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Bình luận đã sửa\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").value("Bình luận đã sửa"));

        // B không sửa/xoá được bài của A -> 403
        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/posts/{postId}", post1), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Cướp bài\",\"content\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
        mvc.perform(authed(delete(ApiPaths.COMMUNITY + "/posts/{postId}", post1), TOKEN_B))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));

        // Like bài 1 rồi chủ bài A xoá bài 1 -> like và comment xoá theo
        mvc.perform(authed(post(ApiPaths.COMMUNITY + "/posts/{postId}/like", post1), TOKEN_B))
                .andExpect(status().isOk());
        mvc.perform(authed(delete(ApiPaths.COMMUNITY + "/posts/{postId}", post1), TOKEN_A))
                .andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM public.community_post WHERE id = ?::uuid", post1)).isZero();
        assertThat(count("SELECT count(*) FROM public.post_like WHERE post_id = ?::uuid", post1)).isZero();
        assertThat(count("SELECT count(*) FROM public.post_comment WHERE post_id = ?::uuid", post1)).isZero();
    }
}
