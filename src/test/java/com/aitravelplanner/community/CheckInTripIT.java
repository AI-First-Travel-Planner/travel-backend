package com.aitravelplanner.community;

import com.aitravelplanner.collab.CollabFixtures;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static com.aitravelplanner.community.CheckInFixtures.ATTRACTION;
import static com.aitravelplanner.community.CheckInFixtures.DINING;
import static com.aitravelplanner.community.CheckInFixtures.USER_A;
import static com.aitravelplanner.community.CheckInFixtures.USER_B;
import static com.aitravelplanner.community.CheckInFixtures.body;
import static com.aitravelplanner.community.CheckInFixtures.id;
import static com.aitravelplanner.community.CheckInFixtures.ids;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-220 · AC-BE-65.11 → 65.15 · {@code community-api.md} v0.6 §2.12, §2.13. A là Trưởng nhóm, B là khách. */
@WebLayerTest
class CheckInTripIT {

    private static final MediaType MERGE_PATCH = MediaType.parseMediaType("application/merge-patch+json");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    CheckInFixtures fx;
    CollabFixtures collab;
    /** Đà Nẵng, đang đi từ hôm qua. */
    String trip;

    @BeforeEach
    void setUp() throws Exception {
        fx = new CheckInFixtures(mvc, jdbc, (MockMediaStorage) storage);
        fx.reset(seeder);
        fx.loadPlaces();
        collab = new CollabFixtures(mvc, jdbc);
        trip = startedTrip();
    }

    @AfterEach
    void tearDown() {
        fx.reset(seeder);
    }

    private String startedTrip() throws Exception {
        String id = createTrip(mvc, TOKEN_USER_A);
        startOn(id, today().minusDays(1));
        return id;
    }

    private void startOn(String id, LocalDate start) {
        jdbc.update("UPDATE trip SET start_date = ?, end_date = ? WHERE id = ?::uuid", start, start.plusDays(2), id);
    }

    private static LocalDate today() {
        return LocalDate.now(ClockConfig.BUSINESS_ZONE);
    }

    private static String tripField(Object id) {
        return "\"tripId\":\"" + id + "\"";
    }

    private UUID posted(String token, UUID account, UUID place, String extra) throws Exception {
        return id(fx.create(token, body(place, "public", extra, fx.photo(account))).andExpect(status().isCreated()));
    }

    private ResultActions attach(String token, UUID post, Object tripId) throws Exception {
        return mvc.perform(authed(put(ApiPaths.COMMUNITY_POST_TRIP, post), token)
                .contentType(MediaType.APPLICATION_JSON).content("{" + tripField(tripId) + "}"));
    }

    private ResultActions detach(String token, UUID post) throws Exception {
        return mvc.perform(authed(delete(ApiPaths.COMMUNITY_POST_TRIP, post), token));
    }

    private ResultActions memories(String token, String... query) throws Exception {
        var request = get(ApiPaths.TRIP_MEMORIES, trip);
        for (int i = 0; i < query.length; i += 2) {
            request.param(query[i], query[i + 1]);
        }
        return mvc.perform(authed(request, token));
    }

    private Map<String, Object> expense(UUID post) {
        return jdbc.queryForMap("SELECT * FROM expense WHERE check_in_id = ?", post);
    }

    private int expenses() {
        return fx.count("SELECT count(*) FROM expense");
    }

    /** Sửa khoản chi ở màn Chi tiêu. */
    private void editByHand(UUID post, long amount) throws Exception {
        Map<String, Object> e = expense(post);
        mvc.perform(authed(patch(ApiPaths.EXPENSE_EXPENSE, trip, e.get("id")), TOKEN_USER_A).contentType(MERGE_PATCH)
                .content("{\"version\":" + e.get("version") + ",\"amountVnd\":" + amount + "}"))
                .andExpect(status().isOk());
    }

    // TC-01
    @Test
    void create_withTrip_addsMemoriesAndExpense_replaySafe() throws Exception {
        UUID p1 = fx.photo(USER_A);
        UUID p2 = fx.photo(USER_A);
        String key = UUID.randomUUID().toString();
        String json = body(DINING, "public", "\"costVnd\":60000," + tripField(trip), p2, p1);
        UUID post = id(fx.create(TOKEN_USER_A, key, json).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.tripId").value(trip)));
        fx.create(TOKEN_USER_A, key, json).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(post.toString()));

        assertThat(expenses()).isEqualTo(1);
        assertThat(expense(post)).containsEntry("amount_vnd", 60000L).containsEntry("category", "food")
                .containsEntry("description", "Quán ăn mẫu 01-09").containsEntry("created_by", USER_A)
                .containsEntry("trip_id", UUID.fromString(trip));
        assertThat(expense(post).get("spent_on")).hasToString(today().toString());
        memories(TOKEN_USER_A).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", contains(p2.toString(), p1.toString())))
                .andExpect(jsonPath("$.data[0].photo.url").isNotEmpty())
                .andExpect(jsonPath("$.data[0].source").value("checkin"))
                .andExpect(jsonPath("$.data[0].checkInId").value(post.toString()))
                .andExpect(jsonPath("$.data[0].placeName").value("Quán ăn mẫu 01-09"))
                .andExpect(jsonPath("$.data[0].visitedOn").value(today().toString()))
                .andExpect(jsonPath("$.data[0].createdBy.accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.pagination.total").value(2));
        memories(TOKEN_USER_A, "limit", "1", "offset", "1")
                .andExpect(jsonPath("$.data[*].id", contains(p1.toString())))
                .andExpect(jsonPath("$.pagination.total").value(2));
    }

    // TC-02
    @Test
    void create_tripRejected_nothingCreated() throws Exception {
        startOn(trip, today().plusDays(1));
        createRejected(TOKEN_USER_A, USER_A, trip, 422, "COMMUNITY_TRIP_NOT_STARTED");
        startOn(trip, today());
        createRejected(TOKEN_USER_B, USER_B, trip, 404, "TRIP_NOT_FOUND");
        collab.joined(TOKEN_USER_A, trip, TOKEN_USER_B, USER_B, "viewer");
        createRejected(TOKEN_USER_B, USER_B, trip, 403, "TRIP_NOT_EDITOR");
        createRejected(TOKEN_USER_A, USER_A, "abc", 422, "COMMON_VALIDATION_FAILED")
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field", hasItem("tripId")));
        // Chuyến bắt đầu đúng hôm nay thì gắn được.
        posted(TOKEN_USER_A, USER_A, ATTRACTION, tripField(trip));
    }

    private ResultActions createRejected(String token, UUID account, String tripId, int status, String code)
            throws Exception {
        UUID photo = fx.photo(account);
        ResultActions r = fx.create(token, body(ATTRACTION, "public", "\"costVnd\":1000," + tripField(tripId), photo))
                .andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(code));
        assertThat(fx.count("SELECT count(*) FROM community_check_in")).isZero();
        assertThat(expenses()).isZero();
        assertThat(fx.count("SELECT count(*) FROM media WHERE id = ? AND released_at IS NOT NULL", photo)).isZero();
        return r;
    }

    // TC-03
    @Test
    void attach_move_detach_onlyTouchesOwnPhotosAndExpense() throws Exception {
        UUID other = posted(TOKEN_USER_A, USER_A, ATTRACTION, "\"costVnd\":5000," + tripField(trip));
        UUID post = posted(TOKEN_USER_A, USER_A, ATTRACTION, "\"costVnd\":70000");
        assertThat(expenses()).isEqualTo(1);

        attach(TOKEN_USER_A, post, trip).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripId").value(trip)).andExpect(jsonPath("$.data.version").value(2));
        assertThat(expense(post)).containsEntry("category", "tickets").containsEntry("amount_vnd", 70000L);
        // Gắn lại đúng chuyến: không đổi, không ghi khoản thứ hai.
        attach(TOKEN_USER_A, post, trip).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(2));
        assertThat(expenses()).isEqualTo(2);

        String second = startedTrip();
        attach(TOKEN_USER_A, post, second).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripId").value(second));
        assertThat(expenses()).isEqualTo(2);
        assertThat(expense(post)).containsEntry("trip_id", UUID.fromString(second));
        memories(TOKEN_USER_A).andExpect(jsonPath("$.data[*].checkInId", contains(other.toString())));

        detach(TOKEN_USER_A, post).andExpect(status().isOk()).andExpect(jsonPath("$.data.tripId").value(nullValue()))
                .andExpect(jsonPath("$.data.version").value(4)).andExpect(jsonPath("$.data.photos", hasSize(1)));
        detach(TOKEN_USER_A, post).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(4));
        assertThat(expenses()).isEqualTo(1);
        assertThat(expense(other)).containsEntry("amount_vnd", 5000L);
    }

    // TC-12
    @Test
    void attach_twiceAtOnce_oneExpense() throws Exception {
        UUID post = posted(TOKEN_USER_A, USER_A, DINING, "\"costVnd\":10000");
        List<CompletableFuture<Integer>> calls = Stream.generate(() -> CompletableFuture.supplyAsync(() -> {
            try {
                return attach(TOKEN_USER_A, post, trip).andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        })).limit(4).toList();
        assertThat(calls.stream().map(CompletableFuture::join)).containsOnly(200);
        assertThat(expenses()).isEqualTo(1);
        assertThat(fx.count("SELECT version FROM community_check_in WHERE id = ?", post)).isEqualTo(2);
    }

    // TC-04
    @Test
    void attach_rejected() throws Exception {
        UUID post = posted(TOKEN_USER_A, USER_A, ATTRACTION, "");
        attach(TOKEN_USER_B, post, trip).andExpect(status().isNotFound());
        detach(TOKEN_USER_B, post).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        attach(TOKEN_USER_A, UUID.randomUUID(), trip).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_POST_NOT_FOUND"));
        attach(TOKEN_USER_A, post, UUID.randomUUID()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        attach(TOKEN_USER_A, post, "x").andExpect(status().isUnprocessableEntity());
        startOn(trip, today().plusDays(1));
        attach(TOKEN_USER_A, post, trip).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_TRIP_NOT_STARTED"));
        assertThat(fx.count("SELECT count(*) FROM community_check_in WHERE trip_id IS NOT NULL")).isZero();
    }

    // TC-05
    @Test
    void editCost_followsUntilEditedByHand() throws Exception {
        UUID post = posted(TOKEN_USER_A, USER_A, DINING, tripField(trip));
        assertThat(expenses()).isZero();
        fx.edit(TOKEN_USER_A, post, "{\"version\":1,\"costVnd\":10000}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripId").value(trip));
        fx.edit(TOKEN_USER_A, post, "{\"version\":2,\"costVnd\":20000}").andExpect(status().isOk());
        assertThat(expense(post)).containsEntry("amount_vnd", 20000L).containsEntry("version", 2);
        fx.edit(TOKEN_USER_A, post, "{\"version\":3,\"costVnd\":null}").andExpect(status().isOk());
        assertThat(expenses()).isZero();
        fx.edit(TOKEN_USER_A, post, "{\"version\":4,\"costVnd\":30000}").andExpect(status().isOk());

        editByHand(post, 99000);
        fx.edit(TOKEN_USER_A, post, "{\"version\":5,\"costVnd\":40000}").andExpect(status().isOk());
        fx.edit(TOKEN_USER_A, post, "{\"version\":6,\"costVnd\":null}").andExpect(status().isOk());
        assertThat(expense(post)).containsEntry("amount_vnd", 99000L);
        // Gỡ chuyến thì gỡ cả khoản đã sửa tay (CQ-E07).
        detach(TOKEN_USER_A, post).andExpect(status().isOk());
        assertThat(expenses()).isZero();
    }

    // TC-06
    @Test
    void editCost_expenseDeletedByHand_notRecreated() throws Exception {
        UUID post = posted(TOKEN_USER_A, USER_A, DINING, "\"costVnd\":10000," + tripField(trip));
        mvc.perform(authed(delete(ApiPaths.EXPENSE_EXPENSE, trip, expense(post).get("id")), TOKEN_USER_A))
                .andExpect(status().isOk());
        fx.edit(TOKEN_USER_A, post, "{\"version\":1,\"costVnd\":20000}").andExpect(status().isOk());
        assertThat(expenses()).isZero();
    }

    // TC-07
    @Test
    void changePhotos_deletePost_followedByTrip() throws Exception {
        UUID post = posted(TOKEN_USER_A, USER_A, DINING, "\"costVnd\":10000," + tripField(trip));
        UUID photo = fx.photo(USER_A);
        fx.edit(TOKEN_USER_A, post, "{\"version\":1,\"mediaIds\":" + ids(photo) + "}").andExpect(status().isOk());
        memories(TOKEN_USER_A).andExpect(jsonPath("$.data[*].id", contains(photo.toString())));
        assertThat(expenses()).isEqualTo(1);

        mvc.perform(authed(delete(ApiPaths.COMMUNITY_POST, post), TOKEN_USER_A)).andExpect(status().isOk());
        memories(TOKEN_USER_A).andExpect(jsonPath("$.data", hasSize(0)));
        assertThat(expenses()).isZero();
    }

    // TC-08
    @Test
    void members_seeMemories_onlyAuthorSeesTripId() throws Exception {
        UUID shown = posted(TOKEN_USER_A, USER_A, DINING, tripField(trip));
        id(fx.create(TOKEN_USER_A, body(ATTRACTION, "private", tripField(trip), fx.photo(USER_A)))
                .andExpect(status().isCreated()));
        memories(TOKEN_USER_B).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        collab.joined(TOKEN_USER_A, trip, TOKEN_USER_B, USER_B, "viewer");
        // Ảnh của bài riêng tư vẫn ở Kỷ niệm, nhưng người khác không có id để mở bài.
        memories(TOKEN_USER_B).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].checkInId", contains(nullValue(), is(shown.toString()))));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_POST, shown), TOKEN_USER_B)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checkIn.tripId").value(nullValue()));
        mvc.perform(authed(get(ApiPaths.COMMUNITY_POST, shown), TOKEN_USER_A))
                .andExpect(jsonPath("$.data.checkIn.tripId").value(trip));
    }

    // TC-09
    @Test
    void editorLeaves_canStillDetachOwnPost() throws Exception {
        collab.joined(TOKEN_USER_A, trip, TOKEN_USER_B, USER_B, "editor");
        UUID post = posted(TOKEN_USER_B, USER_B, DINING, "\"costVnd\":10000," + tripField(trip));
        collab.leave(TOKEN_USER_B, trip).andExpect(status().isOk());
        memories(TOKEN_USER_A).andExpect(jsonPath("$.data", hasSize(1)));
        detach(TOKEN_USER_B, post).andExpect(status().isOk());
        memories(TOKEN_USER_A).andExpect(jsonPath("$.data", hasSize(0)));
        assertThat(expenses()).isZero();
    }

    // TC-10
    @Test
    void deleteTrip_keepsPost_deleteAccount_keepsGroupExpense() throws Exception {
        UUID post = posted(TOKEN_USER_A, USER_A, DINING, "\"costVnd\":10000," + tripField(trip));
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, trip), TOKEN_USER_A)).andExpect(status().isOk());
        assertThat(expenses()).isZero();
        fx.edit(TOKEN_USER_A, post, "{\"version\":1,\"costVnd\":20000}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tripId").value(nullValue()));
        assertThat(expenses()).isZero();

        trip = startedTrip();
        collab.joined(TOKEN_USER_A, trip, TOKEN_USER_B, USER_B, "editor");
        UUID own = posted(TOKEN_USER_B, USER_B, DINING, "\"costVnd\":10000," + tripField(trip));
        // Người đăng xoá tài khoản: các bảng của bài đi theo khoá ngoại, khoản chi của nhóm còn.
        jdbc.update("DELETE FROM community_check_in WHERE id = ?", own);
        assertThat(expenses()).isEqualTo(1);
    }

    // TC-11
    @Test
    void suggestedTrip_onlyOngoingEditableTripOfThatDestination() throws Exception {
        String here = "{\"location\":{\"lat\":16.0554,\"lng\":108.2032}}";
        suggest(TOKEN_USER_A, here).andExpect(jsonPath("$.data.suggestedTripId").value(trip));
        suggest(TOKEN_USER_A, "{}").andExpect(jsonPath("$.data.suggestedTripId").value(nullValue()));
        suggest(TOKEN_USER_A, "{\"location\":{\"lat\":21.0295,\"lng\":105.8552}}")
                .andExpect(jsonPath("$.data.suggestedTripId").value(nullValue()));
        String member = collab.joined(TOKEN_USER_A, trip, TOKEN_USER_B, USER_B, "viewer").toString();
        suggest(TOKEN_USER_B, here).andExpect(jsonPath("$.data.suggestedTripId").value(nullValue()));
        collab.role(TOKEN_USER_A, trip, member, "editor").andExpect(status().isOk());
        suggest(TOKEN_USER_B, here).andExpect(jsonPath("$.data.suggestedTripId").value(trip));
        startOn(trip, today().plusDays(1));
        suggest(TOKEN_USER_A, here).andExpect(jsonPath("$.data.suggestedTripId").value(nullValue()));
    }

    private ResultActions suggest(String token, String json) throws Exception {
        return mvc.perform(authed(post(ApiPaths.COMMUNITY_CHECKIN_PLACE_SUGGESTIONS), token)
                .contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isOk());
    }
}
