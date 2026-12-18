package com.aitravelplanner.place.application;

import com.aitravelplanner.account.persistence.MockAccountSeeder;
import com.aitravelplanner.place.application.PlaceFileValidator.Issue;
import com.aitravelplanner.place.persistence.PlaceStore;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

/** TASK-020 · AC-T020-1, 3, 4, 8 — nạp tệp vào Postgres/PostGIS thật. TASK-029 — giữ địa điểm bị gỡ còn tham chiếu. */
@WebLayerTest
class PlaceLoadIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID HA_NOI = UUID.fromString("01900000-0000-7000-8000-000000000001");
    private static final UUID DA_NANG = UUID.fromString("01900000-0000-7000-8000-000000000002");

    @Autowired
    PlaceLoadService service;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoSpyBean
    PlaceStore store;

    @AfterEach
    void clean() {
        doCallRealMethod().when(store).insertClosedDates(anyList());
        TestData.reset(jdbc);
        jdbc.update("DELETE FROM place");
    }

    private static PlaceFile haNoi() throws Exception {
        return PlaceFileValidatorTest.parse(PlaceFileValidatorTest.sample());
    }

    /** Bản Hà Nội bỏ địa điểm thứ {@code index}. */
    private static PlaceFile haNoiWithout(int index) throws Exception {
        ObjectNode n = PlaceFileValidatorTest.sample();
        ((ArrayNode) n.get("places")).remove(index);
        return PlaceFileValidatorTest.parse(n);
    }

    /** Một địa điểm Đà Nẵng. */
    private static PlaceFile daNang(String sourceRef) throws Exception {
        ObjectNode n = (ObjectNode) JSON.readTree("""
                {"destination":"da_nang","bounds":{"minLat":15.9,"minLng":108.1,"maxLat":16.2,"maxLng":108.4},
                 "places":[{"sourceRef":"%s","type":"attraction","name":"Cầu Rồng",
                 "coordinates":{"lat":16.0611,"lng":108.2272},"interestTags":["photography"],
                 "source":{"name":"OSM"}}]}""".formatted(sourceRef));
        return PlaceFileValidatorTest.parse(n);
    }

    private Map<String, UUID> ids(UUID destinationId) {
        Map<String, UUID> out = new java.util.HashMap<>();
        jdbc.query("SELECT source_ref, id FROM place WHERE destination_id = ?",
                rs -> {
                    out.put(rs.getString(1), rs.getObject(2, UUID.class));
                }, destinationId);
        return out;
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    @Test
    void firstLoad_writesPlacesHoursAndSources() throws Exception {
        PlaceLoadService.LoadResult r = service.load(haNoi());

        assertThat(r.inserted()).isEqualTo(4);
        assertThat(r.updated()).isZero();
        assertThat(count("SELECT count(*) FROM place WHERE destination_id = ?", HA_NOI)).isEqualTo(4);
        Map<String, Object> vm = jdbc.queryForMap("SELECT type, visit_minutes, visit_source, price_amount_vnd, "
                + "price_unit, price_source, price_updated_at, opening_hours_status, opening_hours_source, source, "
                + "provider_url, rating, ST_Y(location::geometry) AS lat, interest_tags::text AS tags "
                + "FROM place WHERE source_ref = 'osm:way/23164428'");
        assertThat(vm).containsEntry("visit_minutes", 90).containsEntry("visit_source", "nhập tay")
                .containsEntry("price_amount_vnd", 70000L).containsEntry("price_unit", "per_person")
                .containsEntry("price_source", "nhập tay").containsEntry("opening_hours_status", "known")
                .containsEntry("opening_hours_source", "nhập tay").containsEntry("source", "OSM")
                .containsEntry("provider_url", "https://vanmieu.gov.vn/").containsEntry("rating", null)
                .containsEntry("tags", "{culture_history,photography}");
        assertThat(vm.get("price_updated_at")).isNotNull();
        assertThat((Double) vm.get("lat")).isCloseTo(21.0293, org.assertj.core.data.Offset.offset(1e-6));

        Map<String, Object> lodging = jdbc.queryForMap("SELECT price_unit, location, opening_hours_status, "
                + "visit_minutes FROM place WHERE source_ref = 'osm:relation/2002'");
        assertThat(lodging).containsEntry("price_unit", "per_room_night").containsEntry("location", null)
                .containsEntry("opening_hours_status", "unknown").containsEntry("visit_minutes", null);

        UUID vanMieu = ids(HA_NOI).get("osm:way/23164428");
        UUID taHien = ids(HA_NOI).get("manual:bia-hoi-ta-hien");
        assertThat(count("SELECT count(*) FROM place_opening_period WHERE place_id = ?", vanMieu)).isEqualTo(7);
        assertThat(count("SELECT count(*) FROM place_opening_period WHERE place_id = ? AND is_closed", taHien))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM place_opening_period WHERE place_id = ?", taHien)).isEqualTo(8);
        assertThat(count("SELECT count(*) FROM place_closed_date WHERE place_id = ?", vanMieu)).isEqualTo(1);
    }

    @Test
    void reload_keepsIds_deletesUnusedRemoved_otherDestinationUntouched() throws Exception {
        service.load(daNang("osm:node/9001"));
        Map<String, UUID> daNangBefore = ids(DA_NANG);
        service.load(haNoi());
        Map<String, UUID> before = ids(HA_NOI);

        PlaceLoadService.LoadResult r = service.load(haNoiWithout(1));

        assertThat(r.inserted()).isZero();
        assertThat(r.updated()).isEqualTo(3);
        assertThat(r.deleted()).isEqualTo(1);
        assertThat(r.retired()).isZero();
        Map<String, UUID> after = ids(HA_NOI);
        assertThat(after).doesNotContainKey("osm:node/1001");
        after.forEach((ref, id) -> assertThat(id).isEqualTo(before.get(ref)));
        assertThat(ids(DA_NANG)).isEqualTo(daNangBefore);
        // giờ mở cửa thay toàn bộ, không nhân đôi
        assertThat(count("SELECT count(*) FROM place_opening_period p JOIN place x ON x.id = p.place_id "
                + "WHERE x.destination_id = ?", HA_NOI)).isEqualTo(15);
    }

    @Test
    void sourceRefOfOtherDestination_rejected() throws Exception {
        service.load(daNang("osm:node/1001"));

        assertThatThrownBy(() -> service.load(haNoi()))
                .isInstanceOf(PlaceLoadService.LoadRejectedException.class)
                .satisfies(e -> assertThat(((PlaceLoadService.LoadRejectedException) e).issues())
                        .containsExactly(new Issue("osm:node/1001", "sourceRef", "đã thuộc điểm đến khác")));
        assertThat(count("SELECT count(*) FROM place WHERE destination_id = ?", HA_NOI)).isZero();
    }

    @Test
    void invalidFile_rejected_nothingWritten() throws Exception {
        ObjectNode n = PlaceFileValidatorTest.sample();
        ((ObjectNode) n.get("places").get(3).get("price")).put("amountVnd", -1);
        ((ObjectNode) n.get("places").get(0)).put("type", "museum");

        assertThatThrownBy(() -> service.load(PlaceFileValidatorTest.parse(n)))
                .isInstanceOf(PlaceLoadService.LoadRejectedException.class)
                .satisfies(e -> assertThat(((PlaceLoadService.LoadRejectedException) e).issues()).hasSize(2));
        assertThat(count("SELECT count(*) FROM place")).isZero();
    }

    private java.time.Instant retiredAt(UUID placeId) {
        return jdbc.queryForObject("SELECT retired_at FROM place WHERE id = ?",
                (rs, i) -> rs.getTimestamp(1) == null ? null : rs.getTimestamp(1).toInstant(), placeId);
    }

    /** TASK-029 TC-01 — địa điểm trong lịch trình đã lưu: ẩn, giữ id, giữ giờ mở cửa; lượt nạp không bị từ chối. */
    @Test
    void tc01_placeInSavedItinerary_retired_keepsIdAndHours() throws Exception {
        service.load(haNoi());
        UUID taHien = ids(HA_NOI).get("manual:bia-hoi-ta-hien");
        insertItineraryActivity(taHien);

        PlaceLoadService.LoadResult r = service.load(haNoiWithout(2));

        assertThat(r.retired()).isEqualTo(1);
        assertThat(r.deleted()).isZero();
        assertThat(ids(HA_NOI)).containsEntry("manual:bia-hoi-ta-hien", taHien);
        assertThat(retiredAt(taHien)).isNotNull();
        assertThat(count("SELECT count(*) FROM place_opening_period WHERE place_id = ?", taHien)).isEqualTo(8);
    }

    /** Review PR #97 (TASK-061, 064): nơi có đánh giá hoặc được lưu bị ẩn, không xoá (giữ đánh giá, mục đã lưu). */
    @Test
    void placeReviewedOrSaved_retired_communityRowsKept() throws Exception {
        service.load(haNoi());
        UUID hoGuom = ids(HA_NOI).get("osm:node/1001");
        UUID taHien = ids(HA_NOI).get("manual:bia-hoi-ta-hien");
        UUID userB = com.aitravelplanner.account.persistence.MockAccountSeeder.USER_B_ID;
        jdbc.update("INSERT INTO community_review (id, account_id, place_id, stars, content, created_at, updated_at) "
                + "VALUES (?, ?, ?, 4, NULL, now(), now())", UUID.randomUUID(), userB, hoGuom);
        jdbc.update("INSERT INTO community_saved_place (account_id, place_id, note, saved_at) VALUES (?, ?, NULL, "
                + "now())", userB, taHien);
        ObjectNode n = PlaceFileValidatorTest.sample();
        ((ArrayNode) n.get("places")).remove(2);
        ((ArrayNode) n.get("places")).remove(1);

        PlaceLoadService.LoadResult r = service.load(PlaceFileValidatorTest.parse(n));

        assertThat(r.retired()).isEqualTo(2);
        assertThat(r.deleted()).isZero();
        assertThat(retiredAt(hoGuom)).isNotNull();
        assertThat(retiredAt(taHien)).isNotNull();
        assertThat(count("SELECT count(*) FROM community_review WHERE place_id = ?", hoGuom)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM community_saved_place WHERE place_id = ?", taHien)).isEqualTo(1);
    }

    /** TASK-029 TC-02 — địa điểm trong gợi ý chưa xếp của phương án chờ chọn. */
    @Test
    void tc02_placeInPendingOption_retired() throws Exception {
        service.load(haNoi());
        UUID hoGuom = ids(HA_NOI).get("osm:node/1001");
        insertPendingOption(hoGuom);

        PlaceLoadService.LoadResult r = service.load(haNoiWithout(1));

        assertThat(r.retired()).isEqualTo(1);
        assertThat(r.deleted()).isZero();
        assertThat(ids(HA_NOI)).containsEntry("osm:node/1001", hoGuom);
        assertThat(retiredAt(hoGuom)).isNotNull();
    }

    /** TASK-029 TC-03 — lựa chọn lưu trú/ăn uống của bản chụp phương án và của lịch trình cũng giữ địa điểm. */
    @Test
    void tc03_placeInLodgingOrDiningChoices_retired() throws Exception {
        service.load(haNoi());
        Map<String, UUID> before = ids(HA_NOI);
        UUID lodging = before.get("osm:relation/2002");
        UUID dining = before.get("manual:bia-hoi-ta-hien");
        UUID hoGuom = before.get("osm:node/1001");
        insertSnapshot("""
                {"days":[{"activities":[],"diningOptions":[]}],"unscheduledSuggestions":[],
                 "lodgingOptions":[{"destinationId":"%s","choices":[{"rank":1,"place":{"id":"%s"}}]}]}"""
                .formatted(HA_NOI, lodging));
        UUID itinerary = insertItinerary("[]", "[]");
        insertDay(itinerary, "[{\"rank\":1,\"place\":{\"id\":\"%s\"}}]".formatted(dining));
        jdbc.update("UPDATE itinerary SET unscheduled_suggestions = ?::jsonb WHERE id = ?",
                "[{\"place\":{\"id\":\"%s\"},\"reason\":\"closed\"}]".formatted(hoGuom), itinerary);

        ObjectNode n = PlaceFileValidatorTest.sample();
        ArrayNode places = (ArrayNode) n.get("places");
        places.remove(3);
        places.remove(2);
        places.remove(1);
        PlaceLoadService.LoadResult r = service.load(PlaceFileValidatorTest.parse(n));

        assertThat(r.retired()).isEqualTo(3);
        assertThat(r.deleted()).isZero();
        assertThat(retiredAt(lodging)).isNotNull();
        assertThat(retiredAt(dining)).isNotNull();
        assertThat(retiredAt(hoGuom)).isNotNull();
    }

    /** TASK-029 TC-04 — địa điểm đã ẩn quay lại tệp: bỏ ẩn, giữ id. */
    @Test
    void tc04_retiredPlaceBackInFile_unretired() throws Exception {
        service.load(haNoi());
        UUID hoGuom = ids(HA_NOI).get("osm:node/1001");
        insertItineraryActivity(hoGuom);
        service.load(haNoiWithout(1));

        PlaceLoadService.LoadResult r = service.load(haNoi());

        assertThat(r.retired()).isZero();
        assertThat(ids(HA_NOI)).containsEntry("osm:node/1001", hoGuom);
        assertThat(retiredAt(hoGuom)).isNull();
    }

    /** TASK-029 TC-05 — địa điểm đã ẩn hết tham chiếu: xoá ở lượt nạp sau. */
    @Test
    void tc05_retiredPlaceNoLongerUsed_deleted() throws Exception {
        service.load(haNoi());
        UUID hoGuom = ids(HA_NOI).get("osm:node/1001");
        insertItineraryActivity(hoGuom);
        service.load(haNoiWithout(1));
        jdbc.update("DELETE FROM itinerary");

        PlaceLoadService.LoadResult r = service.load(haNoiWithout(1));

        assertThat(r.retired()).isZero();
        assertThat(r.deleted()).isEqualTo(1);
        assertThat(ids(HA_NOI)).doesNotContainKey("osm:node/1001");
    }

    @Test
    void writeFailsAtLastStep_oldDataIntact() throws Exception {
        service.load(haNoi());
        String before = snapshot();
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("ép lỗi"))
                .when(store).insertClosedDates(anyList());

        assertThatThrownBy(() -> service.load(haNoiWithout(1)))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void concurrentLoads_resultIsOneFileNotMixed() throws Exception {
        PlaceFile a = haNoi();
        ObjectNode bNode = PlaceFileValidatorTest.sample();
        for (int i = 0; i < 4; i++) {
            ObjectNode p = (ObjectNode) bNode.get("places").get(i);
            p.put("name", p.get("name").asText() + " (B)");
        }
        PlaceFile b = PlaceFileValidatorTest.parse(bNode);

        for (int round = 0; round < 5; round++) {
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<?> fa = pool.submit(() -> {
                    go.await();
                    return service.load(a);
                });
                Future<?> fb = pool.submit(() -> {
                    go.await();
                    return service.load(b);
                });
                go.countDown();
                fa.get(30, TimeUnit.SECONDS);
                fb.get(30, TimeUnit.SECONDS);
            } finally {
                pool.shutdownNow();
            }
            Set<String> names = new HashSet<>(jdbc.queryForList("SELECT name FROM place WHERE destination_id = ?",
                    String.class, HA_NOI));
            assertThat(names).hasSize(4);
            long fromB = names.stream().filter(s -> s.endsWith("(B)")).count();
            assertThat(fromB).isIn(0L, 4L);
            assertThat(count("SELECT count(*) FROM place_opening_period p JOIN place x ON x.id = p.place_id "
                    + "WHERE x.destination_id = ?", HA_NOI)).isEqualTo(15);
        }
    }

    /** Toàn bộ dữ liệu địa điểm Hà Nội dạng chuỗi để so trước/sau. */
    private String snapshot() {
        List<String> places = jdbc.queryForList("SELECT to_jsonb(x)::text FROM place x WHERE destination_id = ? "
                + "ORDER BY source_ref", String.class, HA_NOI);
        List<String> periods = jdbc.queryForList("SELECT to_jsonb(p)::text FROM place_opening_period p "
                + "JOIN place x ON x.id = p.place_id WHERE x.destination_id = ? ORDER BY p.id", String.class, HA_NOI);
        List<String> closed = jdbc.queryForList("SELECT to_jsonb(c)::text FROM place_closed_date c "
                + "JOIN place x ON x.id = c.place_id WHERE x.destination_id = ? ORDER BY c.place_id, c.closed_on",
                String.class, HA_NOI);
        return places + "|" + periods + "|" + closed;
    }

    private UUID insertTrip() {
        UUID trip = UUID.randomUUID();
        jdbc.update("INSERT INTO trip (id, account_id, start_date, end_date, budget_vnd, timezone, created_at, "
                        + "updated_at) VALUES (?, ?, current_date + 10, current_date + 11, 5000000, "
                        + "'Asia/Ho_Chi_Minh', now(), now())",
                trip, MockAccountSeeder.USER_A_ID);
        return trip;
    }

    private UUID insertItinerary(String suggestions, String lodging) {
        UUID trip = insertTrip();
        UUID itinerary = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary (id, trip_id, version, source_option_kind, source_option_id, timezone, "
                + "unscheduled_suggestions, lodging_options, selected_at, updated_at) VALUES (?, ?, 1, 'valid', ?, "
                + "'Asia/Ho_Chi_Minh', ?::jsonb, ?::jsonb, now(), now())", itinerary, trip, UUID.randomUUID(),
                suggestions, lodging);
        return itinerary;
    }

    private UUID insertDay(UUID itinerary, String dining) {
        UUID day = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_day (id, itinerary_id, day_date, day_index, destination_id, "
                + "is_intercity_travel_day, dining_options) VALUES (?, ?, current_date + 10, 1, ?, false, ?::jsonb)",
                day, itinerary, HA_NOI, dining);
        return day;
    }

    private void insertItineraryActivity(UUID placeId) {
        UUID day = insertDay(insertItinerary("[]", "[]"), "[]");
        jdbc.update("INSERT INTO itinerary_activity (id, day_id, place_id, start_time, end_time, is_pinned, "
                + "is_manually_edited, created_at, updated_at) VALUES (?, ?, ?, '09:00', '10:00', false, false, now(), "
                + "now())", UUID.randomUUID(), day, placeId);
    }

    private void insertSnapshot(String snapshot) {
        UUID trip = insertTrip();
        UUID job = UUID.randomUUID();
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at) VALUES (?, ?, 'initial', "
                + "'succeeded', now())", job, trip);
        jdbc.update("INSERT INTO plan_option (id, job_id, rank, kind, snapshot, created_at) VALUES (?, ?, 1, 'valid', "
                + "?::jsonb, now())", UUID.randomUUID(), job, snapshot);
    }

    private void insertPendingOption(UUID placeId) {
        insertSnapshot("""
                {"days":[{"activities":[]}],
                 "unscheduledSuggestions":[{"place":{"id":"%s"},"reason":"closed"}]}""".formatted(placeId));
    }
}
