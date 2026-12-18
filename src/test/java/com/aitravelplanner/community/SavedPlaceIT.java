package com.aitravelplanner.community;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.support.TestData;
import com.aitravelplanner.support.WebLayerTest;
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

import java.util.UUID;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.community.CommunityHideIT.register;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TASK-061 · FR-BE-56 · {@code community-api.md} v0.1.2 §2.10 (saved places), §3.9. Chạy mock: địa điểm đọc từ bộ mock
 * ({@code place-api.md} §5), bảng {@code place} trống ⇒ test tự nạp dòng {@code place} cho nơi dùng (khoá ngoại).
 */
@WebLayerTest
class SavedPlaceIT {

    static final UUID USER_B = CommunityMockSeeder.MOCK_USER_2_ID;
    static final String HA_NOI = "01900000-0000-7000-8000-000000000001";
    static final UUID PLACE = UUID.fromString("01900000-0000-7000-8000-0000000e0101");
    static final UUID PLACE_NOT_LOADED = UUID.fromString("01900000-0000-7000-8000-0000000e0102");
    static final String SOURCE_REF = "manual:it-saved-place";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @BeforeEach
    void setUp() {
        reset();
        loadPlace(jdbc, PLACE, HA_NOI, SOURCE_REF);
    }

    @AfterEach
    void reset() {
        jdbc.update("DELETE FROM community_saved_place");
        jdbc.update("DELETE FROM place WHERE source_ref LIKE 'manual:it-%'");
        TestData.reset(jdbc);
        seeder.seed();
    }

    // TC-01
    @Test
    void saveThenSaveAgain_replacesNote_keepsSavedAt() throws Exception {
        MockHttpServletResponse first = save(PLACE, TOKEN_USER_B, "{\"note\":\"  Đi buổi sáng  \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("place"))
                .andExpect(jsonPath("$.data.note").value("Đi buổi sáng"))
                .andExpect(jsonPath("$.data.place.id").value(PLACE.toString()))
                .andExpect(jsonPath("$.data.sharedTrip").isEmpty())
                .andReturn().getResponse();
        String savedAt = JsonPath.read(first.getContentAsString(), "$.data.savedAt");

        save(PLACE, TOKEN_USER_B, "{\"note\":\"Chiều\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.note").value("Chiều"))
                .andExpect(jsonPath("$.data.savedAt").value(savedAt));
        assertThat(count("SELECT count(*) FROM community_saved_place WHERE account_id = ?", USER_B)).isEqualTo(1);

        // Vắng hoặc rỗng ⇒ null.
        save(PLACE, TOKEN_USER_B, "{\"note\":\"   \"}").andExpect(jsonPath("$.data.note").isEmpty());
        save(PLACE, TOKEN_USER_B, "{}").andExpect(jsonPath("$.data.note").isEmpty());
        save(PLACE, TOKEN_USER_B, "").andExpect(status().isOk());
    }

    // TC-02
    @Test
    void unknownPlace_404_longNote_422() throws Exception {
        save(UUID.randomUUID(), TOKEN_USER_B, "{}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        mvc.perform(authed(put(ApiPaths.COMMUNITY_SAVED_PLACE.replace("{placeId}", "not-a-uuid")), TOKEN_USER_B)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
        unsave(UUID.randomUUID(), TOKEN_USER_B)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));

        save(PLACE, TOKEN_USER_B, "{\"note\":\"" + "a".repeat(201) + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.details.fieldErrors[0].field").value("note"));
        save(PLACE, TOKEN_USER_B, "{\"note\":\"" + "😀".repeat(200) + "\"}").andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM community_saved_place")).isEqualTo(1);
    }

    // Bảng place chưa nạp nơi này (chạy mock) ⇒ 404, không 500.
    @Test
    void placeNotLoadedInTable_404() throws Exception {
        save(PLACE_NOT_LOADED, TOKEN_USER_B, "{}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMUNITY_PLACE_NOT_FOUND"));
    }

    // TC-03
    @Test
    void deletingAccount_removesSavedPlaces() throws Exception {
        UUID userC = register(mvc, TOKEN_GOOGLE_NEW);
        save(PLACE, TOKEN_GOOGLE_NEW, "{\"note\":\"x\"}").andExpect(status().isOk());
        mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW)).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM community_saved_place WHERE account_id = ?", userC)).isZero();
    }

    // TC-04
    @Test
    void unsaveTwice_isSavedFalse() throws Exception {
        save(PLACE, TOKEN_USER_B, "{}").andExpect(status().isOk());
        for (int i = 0; i < 2; i++) {
            unsave(PLACE, TOKEN_USER_B)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.isSaved").value(false));
        }
        assertThat(count("SELECT count(*) FROM community_saved_place")).isZero();
    }

    private ResultActions save(UUID placeId, String token, String body) throws Exception {
        return mvc.perform(authed(put(ApiPaths.COMMUNITY_SAVED_PLACE.replace("{placeId}", placeId.toString())), token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions unsave(UUID placeId, String token) throws Exception {
        return mvc.perform(authed(delete(ApiPaths.COMMUNITY_SAVED_PLACE.replace("{placeId}", placeId.toString())),
                token));
    }

    /** Dòng {@code place} tối thiểu cho khoá ngoại; dữ liệu trả về vẫn đọc từ nguồn địa điểm (mock). */
    static void loadPlace(JdbcTemplate jdbc, UUID id, String destinationId, String sourceRef) {
        jdbc.update("INSERT INTO place (id, destination_id, source_ref, type, name, price_unit, opening_hours_status, "
                + "source, created_at, updated_at) VALUES (?, ?::uuid, ?, 'attraction', 'Nơi thử', 'per_person', "
                + "'unknown', 'manual', now(), now()) ON CONFLICT DO NOTHING", id, destinationId, sourceRef);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
