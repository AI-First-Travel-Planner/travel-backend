package com.aitravelplanner.trip.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-006 · FR-BE-19 (AC-BE-19.1 phần chuyến đi, 19.3, 19.4) · AC-F27.3 · R-03 — {@code DELETE /trip/trips/{tripId}}. */
@WebLayerTest
class DeleteTripIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransactionTemplate tx;

    @BeforeEach
    @AfterEach
    void reset() {
        TestData.reset(jdbc);
    }

    static MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String token) {
        return b.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    String createTrip(String token) throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        String json = "{\"destinationIds\":[\"01900000-0000-7000-8000-000000000002\","
                + "\"01900000-0000-7000-8000-000000000003\"],\"startDate\":\"" + today.plusDays(10)
                + "\",\"endDate\":\"" + today.plusDays(12) + "\",\"budgetVnd\":10000000}";
        String response = mvc.perform(authed(post(ApiPaths.TRIP_TRIPS), token)
                        .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    void delete_ownTrip_returns200AndRemovesTrip() throws Exception {
        String id = createTrip(TOKEN_USER_A);
        Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        String response = mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(id))
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> data = JsonPath.read(response, "$.data");
        assertThat(data.keySet()).containsExactlyInAnyOrder("id", "deletedAt");
        String deletedAt = (String) data.get("deletedAt");
        assertThat(deletedAt).endsWith("Z");
        assertThat(Instant.parse(deletedAt)).isAfterOrEqualTo(before);

        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)))
                .andExpect(jsonPath("$.pagination.total").value(0));
        assertThat(count("SELECT count(*) FROM trip WHERE id = ?::uuid", id)).isZero();
        assertThat(count("SELECT count(*) FROM trip_destination WHERE trip_id = ?::uuid", id)).isZero();
    }

    @Test
    void delete_again_returns404() throws Exception {
        String id = createTrip(TOKEN_USER_A);
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isOk());
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
    }

    @Test
    void delete_otherUsersTrip_returns404AndKeepsTrip() throws Exception {
        String id = createTrip(TOKEN_USER_A);
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_B))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM trip WHERE id = ?::uuid", id)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM trip_destination WHERE trip_id = ?::uuid", id)).isEqualTo(2);
        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                .andExpect(status().isOk());
    }

    @Test
    void delete_unknownOrMalformedId_returns404() throws Exception {
        for (String id : new String[]{UUID.randomUUID().toString(), "abc"}) {
            mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, id), TOKEN_USER_A))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("TRIP_NOT_FOUND"));
        }
    }

    @Test
    void delete_oneTrip_keepsOtherTripsAndCatalog() throws Exception {
        String keep = createTrip(TOKEN_USER_A);
        String gone = createTrip(TOKEN_USER_A);
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, gone), TOKEN_USER_A))
                .andExpect(status().isOk());

        mvc.perform(authed(get(ApiPaths.TRIP_TRIP_BY_ID, keep), TOKEN_USER_A))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.destinations", hasSize(2)));
        mvc.perform(authed(get(ApiPaths.TRIP_TRIPS), TOKEN_USER_A))
                .andExpect(jsonPath("$.data[*].id", contains(keep)));
        assertThat(count("SELECT count(*) FROM destination")).isEqualTo(6);
    }

    /** TASK-019 AC-T019-7 · ⏳ CQ-TR-05 (tạm xoá): báo cáo phương án của chuyến đi mất cùng chuyến đi. */
    @Test
    void delete_trip_removesItsOptionReports_keepsOthers() throws Exception {
        String gone = createTrip(TOKEN_USER_A);
        String keep = createTrip(TOKEN_USER_A);
        UUID account = jdbc.queryForObject("SELECT account_id FROM trip WHERE id = ?::uuid", UUID.class, gone);
        for (String trip : new String[] {gone, keep}) {
            UUID job = UUID.randomUUID();
            jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) "
                    + "VALUES (?, ?::uuid, 'initial', 'succeeded', now())", job, trip);
            jdbc.update("INSERT INTO plan_option_report (id, account_id, trip_id, job_id, option_id, option_snapshot, "
                    + "reason, created_at) VALUES (?, ?, ?::uuid, ?, ?, '{}'::jsonb, null, now())",
                    UUID.randomUUID(), account, trip, job, UUID.randomUUID());
        }

        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, gone), TOKEN_USER_A))
                .andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM plan_option_report WHERE trip_id = ?::uuid", gone)).isZero();
        assertThat(count("SELECT count(*) FROM plan_option_report WHERE trip_id = ?::uuid", keep)).isEqualTo(1);
    }

    static final String OWN_NAME = "Nhà cô Ba";

    /** Kết quả lưu của một lần thêm nơi tự thêm, khoá {@code key}. */
    void stored(String sub, String path, String key) {
        jdbc.update("INSERT INTO idempotency_key (id, scope, method, path, idem_key, request_hash, state, "
                        + "response_status, response_body, created_at, expires_at) VALUES (?, ?, 'POST', ?, ?, 'x', "
                        + "'completed', 201, ?, now(), now() + interval '1 day')", UUID.randomUUID(), "sub:" + sub, path,
                key, "{\"data\":{\"name\":\"" + OWN_NAME + "\"}}");
    }

    static String activitiesPath(String tripId) {
        return ApiPaths.ITINERARY_TRIP_ACTIVITIES.replace("{tripId}", tripId);
    }

    /** Gửi lại một lần thêm nơi có sẵn 0204 vào ngày 1, 15:00. */
    MockHttpServletResponse addActivity(String tripId, String key) throws Exception {
        return mvc.perform(authed(post(activitiesPath(tripId)), TOKEN_USER_A)
                .header(IdempotencyInterceptor.HEADER, key).contentType(MediaType.APPLICATION_JSON)
                .content("{\"itineraryVersion\":1,\"source\":\"catalog\",\"placeId\":\"" + ItineraryTestSupport.P04
                        + "\",\"date\":\"" + ItineraryTestSupport.start() + "\",\"startTime\":\"15:00\","
                        + "\"durationMinutes\":60}")).andReturn().getResponse();
    }

    int keys(String key) {
        return count("SELECT count(*) FROM idempotency_key WHERE idem_key = ?", key);
    }

    int storedNames() {
        return count("SELECT count(*) FROM idempotency_key WHERE response_body LIKE ?", "%" + OWN_NAME + "%");
    }

    void ownPlace(String tripId) {
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, address, lat, "
                + "lng, created_at) VALUES (?, ?::uuid, '01900000-0000-7000-8000-000000000002', 'user_pinned', "
                + "'attraction', ?, '12 Trần Phú', 16.0471234, 108.2067891, now())", UUID.randomUUID(), tripId, OWN_NAME);
    }

    /** TASK-171 TC-08: chỉ kết quả lưu của chuyến này mất; gửi lại cùng key chạy như mới, nhận {@code 404}. */
    @Test
    void task171_tc08_delete_removesStoredResultsOfThatTripOnly() throws Exception {
        String gone = createTrip(TOKEN_USER_A);
        String keep = createTrip(TOKEN_USER_A);
        ownPlace(gone);
        ownPlace(keep);
        int created = count("SELECT count(*) FROM idempotency_key");
        stored(TestData.USER_A_SUB, activitiesPath(gone), "same-trip");
        stored(TestData.USER_A_SUB, activitiesPath(gone.toUpperCase(Locale.ROOT)), "same-trip-upper");
        stored(TestData.USER_A_SUB, activitiesPath(keep), "other-trip");
        stored("mock-user-b", activitiesPath(gone), "other-user");

        // Xoá chuyến của người khác: không dòng nào mất, kể cả dòng của chính người gọi
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, gone), TOKEN_USER_B)).andExpect(status().isNotFound());
        assertThat(count("SELECT count(*) FROM idempotency_key")).isEqualTo(created + 4);

        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, gone.toUpperCase(Locale.ROOT)), TOKEN_USER_A))
                .andExpect(status().isOk());

        assertThat(keys("same-trip")).isZero();
        assertThat(keys("same-trip-upper")).isZero();
        assertThat(keys("other-trip")).isEqualTo(1);
        assertThat(keys("other-user")).isEqualTo(1);
        // Dòng của POST tạo chuyến giữ nguyên
        assertThat(count("SELECT count(*) FROM idempotency_key")).isEqualTo(created + 2);
        assertThat(count("SELECT count(*) FROM itinerary_custom_place WHERE trip_id = ?::uuid", gone)).isZero();
        assertThat(count("SELECT count(*) FROM itinerary_custom_place WHERE trip_id = ?::uuid", keep)).isEqualTo(1);

        MockHttpServletResponse again = addActivity(gone, "same-trip");
        assertThat(again.getStatus()).as(again.getContentAsString()).isEqualTo(404);
        assertThat(JsonPath.<String>read(again.getContentAsString(), "$.error.code")).isEqualTo("TRIP_NOT_FOUND");
        assertThat(again.getHeader(IdempotencyInterceptor.REPLAYED_HEADER)).isNull();
    }

    /** Chờ tới khi có {@code n} kết nối đang đợi khoá. Không đọc {@code pg_stat_activity}: nó đứng yên trong một giao dịch. */
    void awaitBlocked(int n) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (count("SELECT count(*) FROM pg_locks WHERE NOT granted") >= n) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("no " + n + " waiting connections");
    }

    /**
     * TASK-171 TC-09: một lần thêm nơi giữ dòng idempotency và chờ khoá chuyến, cùng lúc xoá chuyến. Bên nào tới khoá trước
     * cũng xong cả hai: xoá trước thì lần thêm nhận {@code 404}, thêm trước thì kết quả vừa lưu bị xoá.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void task171_tc09_deleteWhileAdding_noDeadlock_noNameLeft(boolean deleteFirst) throws Exception {
        String tripId = ItineraryTestSupport.createTrip(mvc, TOKEN_USER_A);
        ownPlace(tripId);
        UUID job = ItineraryTestSupport.insertJob(jdbc, tripId, "succeeded");
        UUID option = ItineraryTestSupport.insertOption(jdbc, job, 1, "valid",
                List.of(ItineraryTestSupport.Act.of(1, ItineraryTestSupport.P01, "09:00", "10:00")));
        assertThat(mvc.perform(ItineraryTestSupport.select(tripId, TOKEN_USER_A, UUID.randomUUID().toString(), job,
                option)).andReturn().getResponse().getStatus()).isEqualTo(201);
        stored(TestData.USER_A_SUB, activitiesPath(tripId), "earlier");
        Callable<MockHttpServletResponse> remove = () -> mvc.perform(
                authed(delete(ApiPaths.TRIP_TRIP_BY_ID, tripId), TOKEN_USER_A)).andReturn().getResponse();
        Callable<MockHttpServletResponse> add = () -> addActivity(tripId, "adding");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Giữ khoá chuyến cho tới khi cả hai cùng chờ, rồi nhả: ai chờ trước được trước
            List<Future<MockHttpServletResponse>> waiting = tx.execute(s -> {
                jdbc.queryForList("SELECT id FROM trip WHERE id = ?::uuid FOR UPDATE", tripId);
                try {
                    Future<MockHttpServletResponse> first = pool.submit(deleteFirst ? remove : add);
                    awaitBlocked(1);
                    Future<MockHttpServletResponse> second = pool.submit(deleteFirst ? add : remove);
                    awaitBlocked(2);
                    return deleteFirst ? List.of(first, second) : List.of(second, first);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            MockHttpServletResponse removed = waiting.get(0).get(5, TimeUnit.SECONDS);
            MockHttpServletResponse added = waiting.get(1).get(5, TimeUnit.SECONDS);

            assertThat(removed.getStatus()).as(removed.getContentAsString()).isEqualTo(200);
            assertThat(added.getStatus()).as(added.getContentAsString()).isEqualTo(deleteFirst ? 404 : 201);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT count(*) FROM trip WHERE id = ?::uuid", tripId)).isZero();
        assertThat(count("SELECT count(*) FROM itinerary_custom_place WHERE trip_id = ?::uuid", tripId)).isZero();
        assertThat(keys("earlier")).isZero();
        assertThat(keys("adding")).isEqualTo(deleteFirst ? 1 : 0);
        assertThat(storedNames()).isZero();
    }

    /** TASK-171 TC-10: xoá chuyến lỗi sau khi đã xoá kết quả lưu ⇒ hoàn cả hai. */
    @Test
    void task171_tc10_deleteFails_everythingKept() throws Exception {
        String tripId = createTrip(TOKEN_USER_A);
        ownPlace(tripId);
        stored(TestData.USER_A_SUB, activitiesPath(tripId), "kept");
        jdbc.execute("CREATE TABLE tmp_blocks_trip_delete (trip_id uuid REFERENCES trip (id))");
        try {
            jdbc.update("INSERT INTO tmp_blocks_trip_delete VALUES (?::uuid)", tripId);

            int status = mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, tripId), TOKEN_USER_A)).andReturn()
                    .getResponse().getStatus();

            assertThat(status).isGreaterThanOrEqualTo(400);
            assertThat(count("SELECT count(*) FROM trip WHERE id = ?::uuid", tripId)).isEqualTo(1);
            assertThat(count("SELECT count(*) FROM itinerary_custom_place WHERE trip_id = ?::uuid", tripId)).isEqualTo(1);
            assertThat(keys("kept")).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TABLE tmp_blocks_trip_delete");
        }
    }

    @Test
    void delete_noToken_returns401() throws Exception {
        mvc.perform(delete(ApiPaths.TRIP_TRIP_BY_ID, UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_TOKEN_MISSING"));
    }

    @Test
    void delete_unregisteredAccount_returns403() throws Exception {
        mvc.perform(authed(delete(ApiPaths.TRIP_TRIP_BY_ID, UUID.randomUUID().toString()), TOKEN_GOOGLE_NEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_NOT_REGISTERED"));
    }
}
