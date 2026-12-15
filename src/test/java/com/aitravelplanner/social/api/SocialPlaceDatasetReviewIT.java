package com.aitravelplanner.social.api;

import com.aitravelplanner.TravelBackendApplication;
import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.integrations.identity.MockIdentityProvider;
import com.aitravelplanner.place.application.PlaceFile;
import com.aitravelplanner.place.application.PlaceLoadService;
import com.aitravelplanner.social.application.ReviewService;
import com.aitravelplanner.support.PostgisContainerConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.InputStream;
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
 * Full-stack integration test cho nhóm Giai đoạn 2 (6.3 — Đánh giá địa điểm) dùng chính cơ chế
 * {@link PlaceLoadService} + fixture hợp lệ {@code /places/ha_noi-sample.json} có sẵn của dự án (chế độ
 * {@code places=real}).
 */
@SpringBootTest(classes = {TravelBackendApplication.class, PostgisContainerConfig.class})
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.integration.identity.mode=mock",
        "app.integration.ai.mode=mock",
        "app.integration.places.mode=real",
        "app.legal.terms-version=mock-1"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SocialPlaceDatasetReviewIT {

    private static final String TOKEN_A = MockIdentityProvider.TOKEN_USER_A;
    private static final String TOKEN_B = MockIdentityProvider.TOKEN_USER_B;
    private static final UUID USER_A = MockAccountSeeder.USER_A_ID;
    private static final String HA_NOI_ID = "01900000-0000-7000-8000-000000000001";
    private static final UUID MISSING_ID = UUID.fromString("00000000-0000-0000-0000-000000000000");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlaceLoadService placeLoadService;

    @Autowired
    ReviewService reviewService;

    private List<String> realPlaceIds;

    @BeforeAll
    void loadSamplePlacesDataset() throws Exception {
        try (InputStream in = SocialPlaceDatasetReviewIT.class.getResourceAsStream("/places/ha_noi-sample.json")) {
            assertThat(in).isNotNull();
            PlaceLoadService.LoadResult loaded = placeLoadService.load(PlaceFile.read(in));
            assertThat(loaded.inserted() + loaded.updated()).isGreaterThanOrEqualTo(3);
        }
        String placesJson = mvc.perform(get(ApiPaths.PLACE_DESTINATION_PLACES, HA_NOI_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_A)
                        .param("limit", "10"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        realPlaceIds = JsonPath.read(placesJson, "$.data[*].id");
        assertThat(realPlaceIds).hasSizeGreaterThanOrEqualTo(3);
        realPlaceIds.forEach(id -> assertThat(UUID.fromString(id)).isNotNull());
    }

    @BeforeEach
    @AfterEach
    void resetSocialReviews() {
        jdbc.update("DELETE FROM review");
        jdbc.update("DELETE FROM social_profile");
    }

    private static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    void stage6_3_placeReviewsWithLoadedPlaces_allRatingsValidationDuplicatePaginationUpdateDelete()
            throws Exception {
        String place1 = realPlaceIds.get(0);
        String place2 = realPlaceIds.get(1);
        String place3 = realPlaceIds.get(2);
        String reviewsPath = ApiPaths.PLACES + "/" + place1 + "/reviews";

        // Hồ sơ công khai để kiểm tra authorName trả ra
        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/profile/me"), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Reviewer A\"}"))
                .andExpect(status().isOk());
        mvc.perform(authed(put(ApiPaths.COMMUNITY + "/profile/me"), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Reviewer B\"}"))
                .andExpect(status().isOk());

        // Địa điểm không tồn tại -> 404 PLACE_NOT_FOUND
        mvc.perform(authed(post(ApiPaths.PLACES + "/{placeId}/reviews", MISSING_ID), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"content\":\"x\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("PLACE_NOT_FOUND"));

        // Validation: rating = 0, rating = 6, rating = null, content rỗng -> 422
        for (String invalidBody : new String[]{
                "{\"rating\":0,\"content\":\"Thấp\"}",
                "{\"rating\":6,\"content\":\"Cao\"}",
                "{\"content\":\"Thiếu rating\"}",
                "{\"rating\":5,\"content\":\"   \"}"
        }) {
            mvc.perform(authed(post(reviewsPath), TOKEN_A)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalidBody))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        }
        assertThat(count("SELECT count(*) FROM public.review")).isZero();

        // Kiểm đủ cả 5 mức rating hợp lệ 1..5 qua HTTP POST thật
        // place1: A=5, B=3 | place2: A=1, B=2 | place3: A=4
        String createdA = mvc.perform(authed(post(reviewsPath), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"content\":\"Không gian cổ kính\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.placeId").value(place1))
                .andExpect(jsonPath("$.data.rating").value(5))
                .andExpect(jsonPath("$.data.authorName").value("Reviewer A"))
                .andReturn().getResponse().getContentAsString();
        String reviewAId = JsonPath.read(createdA, "$.data.id");

        mvc.perform(authed(post(ApiPaths.PLACES + "/" + place2 + "/reviews"), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":1,\"content\":\"Trải nghiệm kém\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rating").value(1));
        mvc.perform(authed(post(ApiPaths.PLACES + "/" + place2 + "/reviews"), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":2,\"content\":\"Chưa hài lòng\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rating").value(2));
        mvc.perform(authed(post(ApiPaths.PLACES + "/" + place3 + "/reviews"), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4,\"content\":\"Khá ổn\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rating").value(4));

        // A đánh giá trùng lặp trên place1 -> 409 DUPLICATE_REVIEW, DB vẫn chỉ có 1 dòng
        mvc.perform(authed(post(reviewsPath), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4,\"content\":\"Đánh giá lại\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE_REVIEW"));
        assertThat(count("SELECT count(*) FROM public.review WHERE account_id = ?::uuid AND place_id = ?::uuid",
                USER_A.toString(), place1)).isEqualTo(1);

        // B đánh giá 3 sao trên place1 -> có 2 đánh giá cho cùng địa điểm, kiểm tra phân trang + điểm trung bình
        Thread.sleep(5);
        String createdB = mvc.perform(authed(post(reviewsPath), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":3,\"content\":\"Hơi đông vào cuối tuần\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.rating").value(3))
                .andExpect(jsonPath("$.data.authorName").value("Reviewer B"))
                .andReturn().getResponse().getContentAsString();
        String reviewBId = JsonPath.read(createdB, "$.data.id");

        assertThat(count("SELECT count(*) FROM public.review WHERE place_id = ?::uuid", place1)).isEqualTo(2);
        assertThat(reviewService.getPlaceAverageRating(UUID.fromString(place1))).isEqualTo(4.0);

        // Phân trang mới nhất trước: page 0 size 1 = B, page 1 size 1 = A
        mvc.perform(authed(get(reviewsPath), TOKEN_A).param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(reviewBId))
                .andExpect(jsonPath("$.pagination.limit").value(1))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(2));

        mvc.perform(authed(get(reviewsPath), TOKEN_A).param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(reviewAId))
                .andExpect(jsonPath("$.pagination.offset").value(1))
                .andExpect(jsonPath("$.pagination.total").value(2));

        // B không sửa hoặc xoá được đánh giá của A -> 403 UNAUTHORIZED
        mvc.perform(authed(put(reviewsPath + "/{reviewId}", reviewAId), TOKEN_B)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":1,\"content\":\"Phá\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
        mvc.perform(authed(delete(reviewsPath + "/{reviewId}", reviewAId), TOKEN_B))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));

        // A sửa đánh giá của mình từ 5 -> 1: điểm trung bình tự cập nhật từ 4.0 -> 2.0
        mvc.perform(authed(put(reviewsPath + "/{reviewId}", reviewAId), TOKEN_A)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":1,\"content\":\"Cập nhật trải nghiệm\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rating").value(1))
                .andExpect(jsonPath("$.data.content").value("Cập nhật trải nghiệm"));
        assertThat(reviewService.getPlaceAverageRating(UUID.fromString(place1))).isEqualTo(2.0);

        // Xoá review không tồn tại -> 404 REVIEW_NOT_FOUND với messageVi đã sửa
        mvc.perform(authed(delete(reviewsPath + "/{reviewId}", MISSING_ID), TOKEN_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("REVIEW_NOT_FOUND"))
                .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy đánh giá."));

        // B xoá đánh giá của B -> điểm trung bình còn lại 1.0, DB còn 1 dòng ở place1
        mvc.perform(authed(delete(reviewsPath + "/{reviewId}", reviewBId), TOKEN_B))
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM public.review WHERE place_id = ?::uuid", place1)).isEqualTo(1);
        assertThat(reviewService.getPlaceAverageRating(UUID.fromString(place1))).isEqualTo(1.0);
    }
}
