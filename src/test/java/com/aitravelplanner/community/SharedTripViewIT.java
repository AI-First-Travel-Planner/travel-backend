package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.persistence.TripMockSeeder;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-054 · FR-CD-48 · {@code community-api.md} v0.1.2 §2 (quyền trên chuyến được chia sẻ), §2.6, §3.4, §3.5, §5
 * (dữ liệu mẫu {@code …c0001}–{@code …c0003}).
 */
@WebLayerTest
class SharedTripViewIT {

    static final UUID USER_A = CommunityMockSeeder.MOCK_USER_A_ID;
    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final UUID SHARED_1 = CommunityMockSeeder.SHARED_TRIP_1;
    static final UUID SHARED_2 = CommunityMockSeeder.SHARED_TRIP_2;
    static final UUID SHARED_3 = CommunityMockSeeder.SHARED_TRIP_3;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_report");
        jdbc.update("DELETE FROM community_link_access");
        jdbc.update("DELETE FROM community_shared_trip");
        jdbc.update("DELETE FROM community_block");
        jdbc.update("DELETE FROM community_follow");
        jdbc.update("DELETE FROM community_profile");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // §5 dữ liệu mẫu
    @Test
    void mockData_threeSharedTrips() throws Exception {
        view(SHARED_1, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(SHARED_1.toString()))
                .andExpect(jsonPath("$.data.author.accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data.isMine").value(false))
                .andExpect(jsonPath("$.data.level").value("public"))
                .andExpect(jsonPath("$.data.destinations[0].id").value("01900000-0000-7000-8000-000000000001"))
                .andExpect(jsonPath("$.data.destinations[0].name").value("Hà Nội"))
                .andExpect(jsonPath("$.data.dayCount").value(2))
                .andExpect(jsonPath("$.data.activityCount").value(3))
                .andExpect(jsonPath("$.data.stopCountsByType[0].type").value("attraction"))
                .andExpect(jsonPath("$.data.stopCountsByType[0].count").value(2))
                .andExpect(jsonPath("$.data.stopCountsByType[1].type").value("dining"))
                .andExpect(jsonPath("$.data.stopCountsByType[1].count").value(1))
                .andExpect(jsonPath("$.data.likeCount").value(0))
                .andExpect(jsonPath("$.data.commentCount").value(3))
                .andExpect(jsonPath("$.data.saveCount").value(0))
                .andExpect(jsonPath("$.data.isLiked").value(false))
                .andExpect(jsonPath("$.data.isSaved").value(false))
                .andExpect(jsonPath("$.data.copiedTripId").isEmpty())
                .andExpect(jsonPath("$.data.publishedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.itinerary.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.data.itinerary.days.length()").value(2))
                .andExpect(jsonPath("$.data.itinerary.days[0].dayIndex").value(1))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].startTime").value("09:00"))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].place.id")
                        .value("01900000-0000-7000-8000-0000000e0101"));
        view(SHARED_1, TOKEN_USER_A)
                .andExpect(jsonPath("$.data.isMine").value(true));

        mvc.perform(authed(get(byLinkPath("mock-link-0002")), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(SHARED_2.toString()))
                .andExpect(jsonPath("$.data.level").value("link"))
                .andExpect(jsonPath("$.data.author.accountId").value(USER_B.toString()));
        view(SHARED_2, TOKEN_USER_A).andExpect(status().isOk());

        view(SHARED_3, TOKEN_USER_B).andExpect(status().isOk());
    }

    // TC-01
    @Test
    void byLink_thenById_untilRotation() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        MockHttpServletResponse r = share(trip, TOKEN_USER_A, "{\"level\":\"link\"}");
        String token = JsonPath.read(r.getContentAsString(), "$.data.linkToken");
        UUID shared = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.sharedTripId"));

        mvc.perform(authed(get(byLinkPath(token)), TOKEN_USER_B))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(shared.toString()))
                .andExpect(jsonPath("$.data.level").value("link"));
        view(shared, TOKEN_USER_B).andExpect(status().isOk());

        mvc.perform(authed(post(ApiPaths.COMMUNITY_TRIP_SHARE_LINK_ROTATION.replace("{tripId}", trip.toString())),
                TOKEN_USER_A).header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString()))
                .andExpect(status().isOk());

        mvc.perform(authed(get(byLinkPath(token)), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SHARED_TRIP_NOT_FOUND"))
                .andExpect(jsonPath("$.error.messageVi").value("Không tìm thấy chuyến đi được chia sẻ."));
        view(shared, TOKEN_USER_B).andExpect(status().isNotFound());
        view(shared, TOKEN_USER_A).andExpect(status().isOk());
    }

    // TC-02 + về private + id sai
    @Test
    void linkTrip_notOpened_404_private_404() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        MockHttpServletResponse r = share(trip, TOKEN_USER_A, "{\"level\":\"link\"}");
        UUID shared = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.sharedTripId"));
        view(shared, TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_SHARED_TRIP_NOT_FOUND"));

        share(trip, TOKEN_USER_A, "{\"level\":\"public\"}");
        view(shared, TOKEN_USER_B).andExpect(status().isOk());
        share(trip, TOKEN_USER_A, "{\"level\":\"private\"}");
        view(shared, TOKEN_USER_B).andExpect(status().isNotFound());
        view(shared, TOKEN_USER_A).andExpect(status().isOk()).andExpect(jsonPath("$.data.level").value("private"));

        mvc.perform(authed(get(ApiPaths.COMMUNITY_SHARED_TRIP.replace("{sharedTripId}", "not-a-uuid")),
                TOKEN_USER_B)).andExpect(status().isNotFound());
        view(UUID.randomUUID(), TOKEN_USER_B).andExpect(status().isNotFound());
        mvc.perform(authed(get(byLinkPath("no-such-link")), TOKEN_USER_B)).andExpect(status().isNotFound());
    }

    // TC-03
    @Test
    void switchesOff_hideDatesAndCost() throws Exception {
        view(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data.startDate").value("2027-01-10"))
                .andExpect(jsonPath("$.data.endDate").value("2027-01-11"))
                .andExpect(jsonPath("$.data.travelerCount").value(2))
                .andExpect(jsonPath("$.data.costEstimate.totalVnd").isNumber())
                .andExpect(jsonPath("$.data.costEstimate.isIncomplete").isBoolean())
                .andExpect(jsonPath("$.data.itinerary.days[0].date").value("2027-01-10"))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].date").value("2027-01-10"))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].place.price.amountVnd").value(120000));

        share(TripMockSeeder.TRIP_1, TOKEN_USER_A,
                "{\"level\":\"public\",\"showDates\":false,\"showCost\":false}");

        view(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data.startDate").isEmpty())
                .andExpect(jsonPath("$.data.endDate").isEmpty())
                .andExpect(jsonPath("$.data.costEstimate").isEmpty())
                .andExpect(jsonPath("$.data.itinerary.days[0].date").isEmpty())
                .andExpect(jsonPath("$.data.itinerary.days[1].date").isEmpty())
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].date").isEmpty())
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].place.price").isEmpty())
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[1].place.price").isEmpty())
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].place.address").value("Số 1 Đường Mẫu 0101"))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].place.category").value("landmark"))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].place.coverPhoto.author").isNotEmpty())
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[1].place.diningCategory").value("restaurant"))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].startTime").value("09:00"));
    }

    // TC-04
    @Test
    void privateFields_neverReturned() throws Exception {
        view(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data", not(hasKey("version"))))
                .andExpect(jsonPath("$.data", not(hasKey("tripId"))))
                .andExpect(jsonPath("$.data", not(hasKey("linkToken"))))
                .andExpect(jsonPath("$.data", not(hasKey("budgetVnd"))))
                .andExpect(jsonPath("$.data.costEstimate", not(hasKey("byCategory"))))
                .andExpect(jsonPath("$.data.costEstimate", not(hasKey("budgetVnd"))))
                .andExpect(jsonPath("$.data.itinerary", not(hasKey("version"))))
                .andExpect(jsonPath("$.data.itinerary", not(hasKey("lodgingOptions"))))
                .andExpect(jsonPath("$.data.itinerary", not(hasKey("unscheduledSuggestions"))))
                .andExpect(jsonPath("$.data.itinerary.days[0]", not(hasKey("diningOptions"))))
                .andExpect(jsonPath("$.data.itinerary.days[0]", not(hasKey("legs"))))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0]", not(hasKey("id"))))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0]", not(hasKey("warnings"))))
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0]", not(hasKey("isPinned"))));
    }

    // TC-05
    @Test
    void droppedItinerary_nullAndZero() throws Exception {
        view(SHARED_3, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itinerary").isEmpty())
                .andExpect(jsonPath("$.data.activityCount").value(0))
                .andExpect(jsonPath("$.data.stopCountsByType.length()").value(0))
                .andExpect(jsonPath("$.data.costEstimate").isEmpty());
    }

    // TC-06
    @Test
    void ownerEdits_viewerSeesCurrentItinerary() throws Exception {
        String before = JsonPath.read(view(SHARED_1, TOKEN_USER_B).andReturn().getResponse().getContentAsString(),
                "$.data.updatedAt");
        Thread.sleep(20);
        jdbc.update("UPDATE itinerary_activity SET start_time = '10:00', end_time = '10:45' WHERE place_id = ? "
                + "AND day_id IN (SELECT d.id FROM itinerary_day d JOIN itinerary i ON i.id = d.itinerary_id "
                + "WHERE i.trip_id = ?)", UUID.fromString("01900000-0000-7000-8000-0000000e0101"),
                TripMockSeeder.TRIP_1);
        jdbc.update("UPDATE itinerary SET updated_at = now(), version = version + 1 WHERE trip_id = ?",
                TripMockSeeder.TRIP_1);

        String after = JsonPath.read(view(SHARED_1, TOKEN_USER_B)
                .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].startTime").value("10:00"))
                .andReturn().getResponse().getContentAsString(), "$.data.updatedAt");
        assertThat(Instant.parse(after)).isAfter(Instant.parse(before));
    }

    // TC-07
    @Test
    void blockedEitherWay_404() throws Exception {
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_B.toString())), TOKEN_USER_A))
                .andExpect(status().isOk());
        view(SHARED_1, TOKEN_USER_B).andExpect(status().isNotFound());
        view(SHARED_2, TOKEN_USER_A).andExpect(status().isNotFound());
        mvc.perform(authed(get(byLinkPath("mock-link-0002")), TOKEN_USER_A)).andExpect(status().isNotFound());
        assertThat(count("SELECT count(*) FROM community_link_access")).isZero();
    }

    // TC-08
    @Test
    void authorPage_publicForOthers_linkForSelf_privateProfile403() throws Exception {
        jdbc.update("DELETE FROM community_shared_trip WHERE owner_id = ?", USER_A);
        makeProfilePublic(USER_A);
        UUID pub = tripWithItinerary(TOKEN_USER_A);
        UUID link = tripWithItinerary(TOKEN_USER_A);
        UUID priv = tripWithItinerary(TOKEN_USER_A);
        UUID linkShared = sharedId(share(link, TOKEN_USER_A, "{\"level\":\"link\"}"));
        Thread.sleep(20);
        UUID pubShared = sharedId(share(pub, TOKEN_USER_A, "{\"level\":\"public\"}"));
        share(priv, TOKEN_USER_A, "{\"level\":\"private\"}");

        authorPage(USER_A, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(pubShared.toString()))
                .andExpect(jsonPath("$.data[0]", not(hasKey("itinerary"))))
                .andExpect(jsonPath("$.data[0].activityCount").value(1))
                .andExpect(jsonPath("$.pagination.total").value(1));
        authorPage(USER_A, TOKEN_USER_A)
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(pubShared.toString()))
                .andExpect(jsonPath("$.data[1].id").value(linkShared.toString()))
                .andExpect(jsonPath("$.pagination.total").value(2));
        authorPage(USER_A, TOKEN_USER_A).andExpect(status().isOk());
        mvc.perform(authed(get(ApiPaths.COMMUNITY_PROFILE_SHARED_TRIPS.replace("{accountId}", USER_A.toString()))
                .param("limit", "0"), TOKEN_USER_A)).andExpect(status().isUnprocessableEntity());

        jdbc.update("UPDATE community_profile SET profile_visibility = 'private' WHERE account_id = ?", USER_A);
        authorPage(USER_A, TOKEN_USER_B)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_PRIVATE"));
        authorPage(USER_A, TOKEN_USER_A).andExpect(status().isOk());
        authorPage(UUID.randomUUID(), TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PROFILE_NOT_FOUND"));

        makeProfilePublic(USER_A);
        mvc.perform(authed(put(ApiPaths.COMMUNITY_BLOCK.replace("{accountId}", USER_A.toString())), TOKEN_USER_B))
                .andExpect(status().isOk());
        authorPage(USER_A, TOKEN_USER_B).andExpect(status().isNotFound());
    }

    // /code-review: địa điểm bị gỡ khỏi dữ liệu (OQ-BE-12) chỉ làm mất chuyến đó khỏi danh sách
    @Test
    void authorPage_tripWithMissingPlace_skippedNotWholeList() throws Exception {
        jdbc.update("DELETE FROM community_shared_trip WHERE owner_id = ?", USER_A);
        makeProfilePublic(USER_A);
        UUID good = tripWithItinerary(TOKEN_USER_A);
        UUID broken = tripWithItinerary(TOKEN_USER_A);
        UUID goodShared = sharedId(share(good, TOKEN_USER_A, "{\"level\":\"public\"}"));
        share(broken, TOKEN_USER_A, "{\"level\":\"public\"}");
        jdbc.update("UPDATE itinerary_activity SET place_id = ? WHERE day_id IN (SELECT d.id FROM itinerary_day d "
                + "JOIN itinerary i ON i.id = d.itinerary_id WHERE i.trip_id = ?)", UUID.randomUUID(), broken);

        authorPage(USER_A, TOKEN_USER_B)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(goodShared.toString()));
    }

    // TC-09
    @Test
    void reportPost_visibleToReporter_selfRejected() throws Exception {
        mvc.perform(report(TOKEN_USER_B, SHARED_1))
                .andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM community_report WHERE target_type = 'post' AND target_id = ? "
                + "AND target_account_id = ?", SHARED_1, USER_A)).isEqualTo(1);
        mvc.perform(report(TOKEN_USER_A, SHARED_1))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REPORT_SELF"));

        UUID trip = tripWithItinerary(TOKEN_USER_A);
        UUID notOpened = sharedId(share(trip, TOKEN_USER_A, "{\"level\":\"link\"}"));
        mvc.perform(report(TOKEN_USER_B, notOpened))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_REPORT_TARGET_NOT_FOUND"));
    }

    // TASK-171 TC-06
    @Test
    void ownPlaces_hiddenAndNotCounted_alsoForOwner() throws Exception {
        UUID trip = tripWithItinerary(TOKEN_USER_A);
        UUID itinerary = jdbc.queryForObject("SELECT id FROM itinerary WHERE trip_id = ?", UUID.class, trip);
        UUID day1 = jdbc.queryForObject("SELECT id FROM itinerary_day WHERE itinerary_id = ?", UUID.class, itinerary);
        UUID day2 = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date, day_index, destination_id, "
                + "is_intercity_travel_day, dining_options) SELECT ?, itinerary_id, day_date + 1, 2, destination_id, "
                + "false, '[]'::jsonb FROM itinerary_day WHERE id = ?", day2, day1);
        for (UUID day : List.of(day1, day2)) {
            UUID own = UUID.randomUUID();
            jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, address, "
                    + "lat, lng, created_at) VALUES (?, ?, '01900000-0000-7000-8000-000000000002', 'user_pinned', "
                    + "'attraction', 'Nhà cô Ba', '12 Trần Phú', 16.0471234, 108.2067891, now())", own, trip);
            jdbc.update("INSERT INTO itinerary_activity (id, day_id, place_id, start_time, end_time, is_pinned, "
                    + "is_manually_edited, created_at, updated_at) VALUES (?, ?, ?, '18:00', '19:30', true, true, now(), "
                    + "now())", UUID.randomUUID(), day, own);
        }
        UUID shared = sharedId(share(trip, TOKEN_USER_A, "{\"level\":\"public\"}"));

        for (String token : List.of(TOKEN_USER_B, TOKEN_USER_A)) {
            String body = view(shared, token)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.activityCount").value(1))
                    .andExpect(jsonPath("$.data.stopCountsByType.length()").value(1))
                    .andExpect(jsonPath("$.data.stopCountsByType[0].type").value("attraction"))
                    .andExpect(jsonPath("$.data.stopCountsByType[0].count").value(1))
                    .andExpect(jsonPath("$.data.itinerary.days.length()").value(2))
                    .andExpect(jsonPath("$.data.itinerary.days[0].activities.length()").value(1))
                    .andExpect(jsonPath("$.data.itinerary.days[0].activities[0].place.id")
                            .value("01900000-0000-7000-8000-0000000e0201"))
                    .andExpect(jsonPath("$.data.itinerary.days[1].dayIndex").value(2))
                    .andExpect(jsonPath("$.data.itinerary.days[1].activities.length()").value(0))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(body).doesNotContain("Nhà cô Ba", "12 Trần Phú", "16.0471234", "108.2067891");
        }
    }

    private ResultActions view(UUID shared, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_SHARED_TRIP.replace("{sharedTripId}", shared.toString())),
                token));
    }

    private ResultActions authorPage(UUID owner, String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.COMMUNITY_PROFILE_SHARED_TRIPS
                .replace("{accountId}", owner.toString())), token));
    }

    private static String byLinkPath(String token) {
        return ApiPaths.COMMUNITY_SHARED_TRIP_BY_LINK.replace("{linkToken}", token);
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder report(String token,
                                                                                                    UUID target) {
        return authed(post(ApiPaths.COMMUNITY_REPORTS), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"targetType\":\"post\",\"targetId\":\"" + target + "\",\"reason\":\"spam\"}");
    }

    private void makeProfilePublic(UUID account) {
        jdbc.update("INSERT INTO community_profile (account_id, display_name, username, bio, profile_visibility, "
                + "created_at, updated_at) VALUES (?, 'Mock User A', 'mock_user_a', NULL, 'public', now(), now()) "
                + "ON CONFLICT (account_id) DO UPDATE SET profile_visibility = 'public'", account);
    }

    private UUID tripWithItinerary(String token) throws Exception {
        LocalDate start = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(10);
        MockHttpServletResponse r = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\"],\"startDate\":\"" + start
                        + "\",\"endDate\":\"" + start.plusDays(1) + "\",\"budgetVnd\":9000000}"))
                .andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(201);
        UUID trip = UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.id"));
        UUID itinerary = UUID.randomUUID();
        UUID day = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary (id, trip_id, version, source_option_kind, source_option_id, timezone, "
                + "unscheduled_suggestions, lodging_options, selected_at, updated_at) "
                + "VALUES (?, ?, 1, 'valid', ?, 'Asia/Ho_Chi_Minh', '[]'::jsonb, '[]'::jsonb, now(), now())",
                itinerary, trip, UUID.randomUUID());
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date, day_index, destination_id, "
                + "is_intercity_travel_day, dining_options) VALUES (?, ?, ?, 1, "
                + "'01900000-0000-7000-8000-000000000002', false, '[]'::jsonb)", day, itinerary, start);
        jdbc.update("INSERT INTO itinerary_activity (id, day_id, place_id, start_time, end_time, is_pinned, "
                + "is_manually_edited, created_at, updated_at) VALUES (?, ?, "
                + "'01900000-0000-7000-8000-0000000e0201', '09:00', '09:45', false, false, now(), now())",
                UUID.randomUUID(), day);
        return trip;
    }

    private MockHttpServletResponse share(UUID trip, String token, String body) throws Exception {
        MockHttpServletResponse r = mvc.perform(authed(put(ApiPaths.COMMUNITY_TRIP_SHARE
                        .replace("{tripId}", trip.toString())), token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(r.getStatus()).isEqualTo(200);
        return r;
    }

    private static UUID sharedId(MockHttpServletResponse r) throws Exception {
        return UUID.fromString(JsonPath.read(r.getContentAsString(), "$.data.sharedTripId"));
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
