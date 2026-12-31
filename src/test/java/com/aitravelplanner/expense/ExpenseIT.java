package com.aitravelplanner.expense;

import com.aitravelplanner.chat.ChatFixtures;
import com.aitravelplanner.collab.CollabFixtures;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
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

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static com.aitravelplanner.chat.ChatFixtures.USER_B;
import static com.aitravelplanner.chat.ChatFixtures.read;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-219 TC-03 · FR-BE-71 · {@code expense-api.md} v0.1. Trưởng nhóm là user A. */
@WebLayerTest
class ExpenseIT {

    private static final String A = TOKEN_USER_A;
    private static final String B = TOKEN_USER_B;
    private static final MediaType MERGE_PATCH = MediaType.parseMediaType("application/merge-patch+json");

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    ChatFixtures people;
    CollabFixtures collab;
    String trip;

    @BeforeEach
    void setUp() throws Exception {
        people = new ChatFixtures(mvc, jdbc, (MockMediaStorage) storage);
        people.reset(seeder);
        collab = new CollabFixtures(mvc, jdbc);
        trip = createTrip(mvc, A);
    }

    @AfterEach
    void tearDown() {
        people.reset(seeder);
    }

    ResultActions create(String token, String json) throws Exception {
        return create(token, UUID.randomUUID().toString(), json);
    }

    ResultActions create(String token, String key, String json) throws Exception {
        return mvc.perform(authed(post(ApiPaths.EXPENSE_EXPENSES, trip), token)
                .header(IdempotencyInterceptor.HEADER, key).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    ResultActions update(String token, String id, String json) throws Exception {
        return mvc.perform(authed(patch(ApiPaths.EXPENSE_EXPENSE, trip, id), token).contentType(MERGE_PATCH)
                .content(json));
    }

    ResultActions remove(String token, String id) throws Exception {
        return mvc.perform(authed(delete(ApiPaths.EXPENSE_EXPENSE, trip, id), token));
    }

    ResultActions summary(String token) throws Exception {
        return mvc.perform(authed(get(ApiPaths.EXPENSE_SUMMARY, trip), token));
    }

    ResultActions list(String token, String... query) throws Exception {
        var request = get(ApiPaths.EXPENSE_EXPENSES, trip);
        for (int i = 0; i < query.length; i += 2) {
            request.param(query[i], query[i + 1]);
        }
        return mvc.perform(authed(request, token));
    }

    static String food(long amount) {
        return "{\"amountVnd\":" + amount + ",\"category\":\"food\",\"date\":\"2027-01-10\"}";
    }

    void budget(long vnd) {
        jdbc.update("UPDATE trip SET spending_budget_vnd = ? WHERE id = ?::uuid", vnd, trip);
    }

    int rows() {
        return collab.count("expense");
    }

    @Test
    void create_update_delete_keepSummaryInStep() throws Exception {
        String id = read(create(A, "{\"amountVnd\":450000,\"category\":\"food\",\"date\":\"2027-01-10\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.expense.description").value("Ăn uống"))
                .andExpect(jsonPath("$.data.expense.version").value(1))
                .andExpect(jsonPath("$.data.expense.activityId").value(nullValue()))
                .andExpect(jsonPath("$.data.expense.createdBy.accountId").exists())
                .andExpect(jsonPath("$.data.summary.totalSpentVnd").value(450000))
                .andExpect(jsonPath("$.data.summary.budget").value(nullValue()))
                .andExpect(jsonPath("$.data.budgetAlert.crossed").value(nullValue())), "$.data.expense.id");

        update(A, id, "{\"version\":1,\"amountVnd\":500000,\"category\":\"tickets\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expense.version").value(2))
                .andExpect(jsonPath("$.data.expense.description").value("Vé"))
                .andExpect(jsonPath("$.data.summary.byCategory[0].category").value("tickets"))
                .andExpect(jsonPath("$.data.summary.byCategory[0].spentVnd").value(500000));
        update(A, id, "{\"version\":1,\"amountVnd\":1}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("EXPENSE_VERSION_CONFLICT"))
                .andExpect(jsonPath("$.error.details.currentExpense.amountVnd").value(500000));

        remove(A, id).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.summary.expenseCount").value(0));
        remove(A, id).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("EXPENSE_NOT_FOUND"));
    }

    @Test
    void list_ordersAndFilters() throws Exception {
        create(A, "{\"amountVnd\":1,\"category\":\"food\",\"date\":\"2027-01-10\"}").andExpect(status().isCreated());
        create(A, "{\"amountVnd\":2,\"category\":\"transport\",\"date\":\"2027-01-11\"}").andExpect(status().isCreated());
        create(A, "{\"amountVnd\":3,\"category\":\"food\",\"date\":\"2027-01-10\"}").andExpect(status().isCreated());

        list(A).andExpect(status().isOk()).andExpect(jsonPath("$.data[*].amountVnd", contains(2, 3, 1)))
                .andExpect(jsonPath("$.pagination.limit").value(50));
        list(A, "category", "food", "limit", "1", "offset", "1")
                .andExpect(jsonPath("$.data[*].amountVnd", contains(1)))
                .andExpect(jsonPath("$.pagination.total").value(2));
        list(A, "date", "2027-01-11").andExpect(jsonPath("$.data", hasSize(1)));
        list(A, "activityId", UUID.randomUUID().toString()).andExpect(jsonPath("$.data", hasSize(0)));
        list(A, "date", "11/01", "category", "x", "limit", "0").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("EXPENSE_QUERY_INVALID"))
                .andExpect(jsonPath("$.error.details.fieldErrors", hasSize(3)));
    }

    @Test
    void budgetThreshold_reportedOnce() throws Exception {
        budget(5_000_000);
        create(A, food(3_900_000)).andExpect(jsonPath("$.data.budgetAlert.crossed").value(nullValue()));
        create(A, food(150_000)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.budgetAlert.crossed").value("reached_80"));
        create(A, food(1_000)).andExpect(jsonPath("$.data.budgetAlert.crossed").value(nullValue()));
        create(A, food(2_000_000)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.budgetAlert.crossed").value("exceeded_100"));
        summary(A).andExpect(jsonPath("$.data.budget.remainingVnd").value(-1_051_000));
    }

    @Test
    void roles_viewerReads_editorWrites_outsiderSeesNothing() throws Exception {
        create(B, food(1)).andExpect(status().isNotFound());
        UUID member = collab.joined(A, trip, B, USER_B, "viewer");
        String id = read(create(A, food(10)).andExpect(status().isCreated()), "$.data.expense.id");

        summary(B).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalSpentVnd").value(10));
        create(B, food(1)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("TRIP_NOT_EDITOR"));
        update(B, id, "{\"version\":1,\"amountVnd\":1}").andExpect(status().isForbidden());
        remove(B, id).andExpect(status().isForbidden());

        collab.role(A, trip, member, "editor").andExpect(status().isOk());
        update(B, id, "{\"version\":1,\"amountVnd\":20}").andExpect(status().isOk());
        create(B, food(5)).andExpect(status().isCreated());
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void sameKey_savesOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = read(create(A, key, food(10)).andExpect(status().isCreated()), "$.data.expense.id");
        create(A, key, food(10)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.expense.id").value(first));
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void activityOutsideItinerary_rejected_andLostActivityReadsNull() throws Exception {
        create(A, "{\"amountVnd\":1,\"category\":\"food\",\"activityId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("EXPENSE_ACTIVITY_INVALID"));
        assertThat(rows()).isZero();

        String id = read(create(A, food(10)), "$.data.expense.id");
        jdbc.update("UPDATE expense SET activity_id = ? WHERE id = ?::uuid", UUID.randomUUID(), id);
        list(A).andExpect(jsonPath("$.data[0].activityId").value(nullValue()));
        update(A, id, "{\"version\":1,\"amountVnd\":11}").andExpect(status().isOk());
    }

    @Test
    void authorDeleted_expenseStays() throws Exception {
        create(A, food(10)).andExpect(status().isCreated());
        jdbc.update("UPDATE expense SET created_by = NULL");
        list(A).andExpect(jsonPath("$.data[0].createdBy").value(nullValue()));
        assertThat(jdbc.queryForObject("SELECT delete_rule FROM information_schema.referential_constraints "
                + "WHERE constraint_name = 'expense_created_by_fkey'", String.class)).isEqualTo("SET NULL");
    }

    /** Hai người ghi cùng lúc: đúng một lần ghi báo chạm ngưỡng (FR-T219-2). */
    @Test
    void concurrentWrites_oneReportsThreshold() throws Exception {
        budget(1_000_000);
        Callable<String> write = () -> {
            Object crossed = read(create(A, food(450_000)).andExpect(status().isCreated()), "$.data.budgetAlert.crossed");
            return String.valueOf(crossed);
        };
        List<String> crossed = ChatFixtures.together(List.of(write, write));

        assertThat(crossed).containsExactlyInAnyOrder("null", "reached_80");
        summary(A).andExpect(jsonPath("$.data.totalSpentVnd").value(900_000));
    }
}
