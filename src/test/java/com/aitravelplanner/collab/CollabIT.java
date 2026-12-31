package com.aitravelplanner.collab;

import com.aitravelplanner.chat.ChatFixtures;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.CommunityHideIT;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.support.WebLayerTest;
import com.aitravelplanner.trip.application.TripMemberService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.chat.ChatFixtures.USER_A;
import static com.aitravelplanner.chat.ChatFixtures.USER_B;
import static com.aitravelplanner.chat.ChatFixtures.read;
import static com.aitravelplanner.chat.ChatFixtures.together;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NO_NAME;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.authed;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-212 · FR-BE-68 · {@code collab-api.md} v0.1. Trưởng nhóm là user A; B và C là người khác. */
@WebLayerTest
class CollabIT {

    private static final String A = TOKEN_USER_A;
    private static final String B = TOKEN_USER_B;
    private static final String C = TOKEN_GOOGLE_NEW;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    @Autowired
    TripMemberService memberService;

    @Autowired
    TransactionTemplate tx;

    ChatFixtures people;
    CollabFixtures fx;
    UUID c;
    String trip;

    @BeforeEach
    void setUp() throws Exception {
        people = new ChatFixtures(mvc, jdbc, (MockMediaStorage) storage);
        people.reset(seeder);
        fx = new CollabFixtures(mvc, jdbc);
        jdbc.update("DELETE FROM trip_join_attempt");
        c = CommunityHideIT.register(mvc, C);
        trip = createTrip(mvc, A);
    }

    @AfterEach
    void tearDown() {
        people.reset(seeder);
    }

    // TC-01
    @Test
    void invite_byIdOrUsername_renewsPending() throws Exception {
        String first = read(fx.inviteRaw(A, trip, "{\"username\":\"MOCK_user_2\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andExpect(jsonPath("$.data.role").value("viewer"))
                .andExpect(jsonPath("$.data.invitee.accountId").value(USER_B.toString())), "$.data.id");
        fx.invite(A, trip, USER_B, "editor").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(first)).andExpect(jsonPath("$.data.role").value("editor"));
        assertThat(fx.count("trip_invitation")).isEqualTo(1);

        fx.inviteRaw(A, trip, "{}").andExpect(status().isUnprocessableEntity());
        fx.inviteRaw(A, trip, "{\"accountId\":\"" + USER_B + "\",\"username\":\"mock_user_2\"}")
                .andExpect(status().isUnprocessableEntity());
        fx.invite(A, trip, USER_B, "owner").andExpect(status().isUnprocessableEntity());
        error(fx.invite(A, trip, UUID.randomUUID(), "editor"), 404, "TRIP_INVITEE_NOT_FOUND");
        error(fx.inviteRaw(A, trip, "{\"username\":\"khong_co_ai\"}"), 404, "TRIP_INVITEE_NOT_FOUND");
        error(fx.invite(A, trip, USER_A, "editor"), 409, "TRIP_MEMBER_ALREADY_EXISTS");
        people.posts.block(c, USER_A);
        error(fx.invite(A, trip, c, "editor"), 404, "TRIP_INVITEE_NOT_FOUND");
        fx.accept(B, first).andExpect(status().isOk());
        error(fx.invite(A, trip, USER_B, "editor"), 409, "TRIP_MEMBER_ALREADY_EXISTS");
    }

    // TC-02
    @Test
    void acceptAndDecline() throws Exception {
        String id = read(fx.invite(A, trip, USER_B, "viewer"), "$.data.id");
        fx.mine(ApiPaths.TRIP_INVITATIONS, B).andExpect(jsonPath("$.data[*].id", contains(id)))
                .andExpect(jsonPath("$.data[0].tripTitle").value("Đà Nẵng"))
                .andExpect(jsonPath("$.data[0].inviter.accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data[0].tripId").doesNotExist())
                .andExpect(jsonPath("$.pagination.total").value(1));
        error(fx.accept(C, id), 404, "TRIP_INVITATION_NOT_FOUND");
        error(fx.accept(B, "hong"), 404, "TRIP_INVITATION_NOT_FOUND");
        for (int i = 0; i < 2; i++) {
            fx.accept(B, id).andExpect(status().isOk()).andExpect(jsonPath("$.data.tripId").value(trip))
                    .andExpect(jsonPath("$.data.role").value("viewer"));
        }
        assertThat(fx.count("trip_member")).isEqualTo(1);
        error(fx.decline(B, id), 404, "TRIP_INVITATION_NOT_FOUND");
        fx.mine(ApiPaths.TRIP_INVITATIONS, B).andExpect(jsonPath("$.data", empty()));

        String no = read(fx.invite(A, trip, c, "editor"), "$.data.id");
        fx.decline(C, no).andExpect(status().isOk());
        fx.decline(C, no).andExpect(status().isOk());
        error(fx.accept(C, no), 404, "TRIP_INVITATION_NOT_FOUND");
        fx.members(A, trip).andExpect(jsonPath("$.data.invitations[0].status").value("declined"));

        String again = read(fx.invite(A, trip, c, "editor").andExpect(status().isCreated()), "$.data.id");
        assertThat(again).isNotEqualTo(no);
        jdbc.update("UPDATE trip_invitation SET expires_at = now() - interval '1 minute' WHERE id = ?",
                UUID.fromString(again));
        error(fx.accept(C, again), 410, "TRIP_INVITATION_EXPIRED");
        error(fx.decline(C, again), 410, "TRIP_INVITATION_EXPIRED");
        fx.members(A, trip).andExpect(jsonPath("$.data.invitations[0].status").value("expired"));

        String gone = read(fx.invite(A, trip, c, "editor"), "$.data.id");
        fx.withdrawInvitation(A, trip, gone).andExpect(status().isOk());
        error(fx.withdrawInvitation(A, trip, gone), 404, "TRIP_INVITATION_NOT_FOUND");
        error(fx.accept(C, gone), 404, "TRIP_INVITATION_NOT_FOUND");
    }

    // TC-03
    @Test
    void joinCode_keptRenewedExpired_attemptsLimited() throws Exception {
        String code = read(fx.code(A, trip, false).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code", matchesPattern("[2-9A-HJKMNP-Z]{6}"))), "$.data.code");
        fx.code(A, trip, false).andExpect(jsonPath("$.data.code").value(code));
        fx.code(A, trip, false).andExpect(jsonPath("$.data.joinUrl", endsWith("/j/" + code)));
        String renewed = read(fx.code(A, trip, true), "$.data.code");
        assertThat(renewed).isNotEqualTo(code);
        error(fx.join(B, code), 404, "TRIP_JOIN_CODE_INVALID");
        error(fx.join(B, "sai"), 404, "TRIP_JOIN_CODE_INVALID");
        fx.join(B, renewed.toLowerCase().substring(0, 3) + " " + renewed.toLowerCase().substring(3))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.ownerName").exists());
        error(fx.join(A, renewed), 409, "TRIP_MEMBER_ALREADY_EXISTS");
        jdbc.update("UPDATE trip_join_code SET expires_at = now() - interval '1 minute'");
        error(fx.join(B, renewed), 404, "TRIP_JOIN_CODE_INVALID");
        String fresh = read(fx.code(A, trip, false), "$.data.code");
        assertThat(fresh).isNotEqualTo(renewed);

        for (int i = 4; i < 10; i++) {
            error(fx.join(B, "sai"), 404, "TRIP_JOIN_CODE_INVALID");
        }
        error(fx.join(B, fresh), 429, "COMMON_RATE_LIMITED").andExpect(header().exists(HttpHeaders.RETRY_AFTER));
        fx.join(C, fresh).andExpect(status().isCreated());
        jdbc.update("UPDATE trip_join_attempt SET at = at - interval '11 minutes'");
        fx.join(B, fresh).andExpect(status().isOk());
    }

    // TC-04
    @Test
    void joinRequests() throws Exception {
        String code = read(fx.code(A, trip, false), "$.data.code");
        String id = read(fx.join(B, code).andExpect(status().isCreated()), "$.data.id");
        fx.join(B, code).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(id));
        fx.mine(ApiPaths.TRIP_JOIN_REQUESTS, B).andExpect(jsonPath("$.data[*].id", contains(id)))
                .andExpect(jsonPath("$.data[0].tripId").doesNotExist());
        error(fx.members(B, trip), 404, "TRIP_NOT_FOUND");
        String own = CollabFixtures.path(ApiPaths.TRIP_JOIN_REQUEST, "", id);
        error(fx.send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(own), C, ""), 404,
                "TRIP_JOIN_REQUEST_NOT_FOUND");
        fx.send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(own), B, "")
                .andExpect(status().isOk());
        error(fx.approve(A, trip, id), 404, "TRIP_JOIN_REQUEST_NOT_FOUND");

        // Vừa được mời vừa xin: duyệt xong thì không còn lời mời.
        String invitation = read(fx.invite(A, trip, USER_B, "viewer"), "$.data.id");
        String second = read(fx.join(B, code), "$.data.id");
        fx.members(A, trip).andExpect(jsonPath("$.data.joinRequests[*].id", contains(second)));
        fx.approve(A, trip, second).andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value("viewer"))
                .andExpect(jsonPath("$.data.profile.accountId").value(USER_B.toString()));
        error(fx.accept(B, invitation), 404, "TRIP_INVITATION_NOT_FOUND");
        assertThat(fx.count("trip_member")).isEqualTo(1);
        assertThat(fx.count("trip_join_request")).isZero();

        String editor = read(fx.join(C, code), "$.data.id");
        fx.send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                CollabFixtures.path(ApiPaths.TRIP_JOIN_REQUEST_APPROVE, trip, editor)), A, "{\"role\":\"editor\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value("editor"));
        fx.leave(C, trip).andExpect(status().isOk());

        String third = read(fx.join(C, code), "$.data.id");
        fx.reject(A, trip, third).andExpect(status().isOk());
        error(fx.reject(A, trip, third), 404, "TRIP_JOIN_REQUEST_NOT_FOUND");
        fx.join(C, code).andExpect(status().isCreated());
        String invited = read(fx.invite(A, trip, c, "viewer"), "$.data.id");
        fx.accept(C, invited).andExpect(status().isOk());
        assertThat(fx.count("trip_join_request")).isZero();
    }

    // TC-05
    @Test
    void namedMembers() throws Exception {
        String id = read(fx.addNamed(A, trip, "  Bé Na ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("Bé Na"))
                .andExpect(jsonPath("$.data.role").value("named_only"))
                .andExpect(jsonPath("$.data.profile", nullValue())), "$.data.id");
        error(fx.addNamed(A, trip, "bé na"), 409, "TRIP_MEMBER_NAME_DUPLICATE");
        fx.addNamed(A, trip, " ").andExpect(status().isUnprocessableEntity());
        fx.addNamed(A, trip, "x".repeat(31)).andExpect(status().isUnprocessableEntity());
        error(fx.role(A, trip, id, "viewer"), 409, "TRIP_MEMBER_ROLE_FIXED");
        error(fx.transfer(A, trip, id), 409, "TRIP_MEMBER_ROLE_FIXED");
        fx.remove(A, trip, id).andExpect(status().isOk());
        error(fx.remove(A, trip, id), 404, "TRIP_MEMBER_NOT_FOUND");
    }

    // TC-06
    @Test
    void rolesLeaveAndTransfer() throws Exception {
        UUID b = fx.joined(A, trip, B, USER_B, "editor");
        UUID cm = fx.joined(A, trip, C, c, "viewer");
        for (String token : List.of(B, C)) {
            fx.members(token, trip).andExpect(status().isOk()).andExpect(jsonPath("$.data.members", hasSize(3)))
                    .andExpect(jsonPath("$.data.invitations", empty()));
            error(fx.invite(token, trip, UUID.randomUUID(), "editor"), 403, "TRIP_NOT_OWNER");
            error(fx.code(token, trip, false), 403, "TRIP_NOT_OWNER");
            error(fx.addNamed(token, trip, "Na"), 403, "TRIP_NOT_OWNER");
            error(fx.role(token, trip, cm, "editor"), 403, "TRIP_NOT_OWNER");
            error(fx.remove(token, trip, cm), 403, "TRIP_NOT_OWNER");
            error(fx.transfer(token, trip, cm), 403, "TRIP_NOT_OWNER");
        }
        fx.members(A, trip).andExpect(jsonPath("$.data.myRole").value("owner"))
                .andExpect(jsonPath("$.data.memberLimit").value(10))
                .andExpect(jsonPath("$.data.members[*].role", contains("owner", "editor", "viewer")))
                .andExpect(jsonPath("$.data.members[0].isMe").value(true));
        fx.role(A, trip, cm, "editor").andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value("editor"));
        error(fx.role(A, trip, USER_A, "viewer"), 409, "TRIP_MEMBER_ROLE_FIXED");
        error(fx.remove(A, trip, USER_A), 409, "TRIP_MEMBER_ROLE_FIXED");
        error(fx.leave(A, trip), 409, "TRIP_OWNER_CANNOT_LEAVE");
        fx.leave(C, trip).andExpect(status().isOk()).andExpect(jsonPath("$.data.tripId").value(trip));
        error(fx.leave(C, trip), 404, "TRIP_NOT_FOUND");
        error(fx.members(C, trip), 404, "TRIP_NOT_FOUND");
        fx.invite(A, trip, c, "viewer").andExpect(status().isCreated());

        UUID job = insertJob(jdbc, trip, "running");
        error(fx.transfer(A, trip, b), 409, "PLANNER_JOB_ALREADY_RUNNING");
        jdbc.update("DELETE FROM plan_job WHERE id = ?", job);
        fx.transfer(A, trip, b).andExpect(status().isOk()).andExpect(jsonPath("$.data.myRole").value("editor"))
                .andExpect(jsonPath("$.data.members", hasSize(2)))
                .andExpect(jsonPath("$.data.members[0].profile.accountId").value(USER_B.toString()));
        fx.members(B, trip).andExpect(jsonPath("$.data.myRole").value("owner"));
        fx.remove(B, trip, fx.memberId(trip, USER_A)).andExpect(status().isOk());
        error(fx.members(A, trip), 404, "TRIP_NOT_FOUND");
    }

    // TC-07
    @Test
    void lastSeat_onlyOneGetsIn() throws Exception {
        for (int i = 0; i < 8; i++) {
            fx.addNamed(A, trip, "Người " + i).andExpect(status().isCreated());
        }
        String b = read(fx.invite(A, trip, USER_B, "editor"), "$.data.id");
        String cc = read(fx.invite(A, trip, c, "editor"), "$.data.id");
        List<Integer> codes = together(List.of(
                () -> fx.accept(B, b).andReturn().getResponse().getStatus(),
                () -> fx.accept(C, cc).andReturn().getResponse().getStatus()));
        assertThat(codes).containsExactlyInAnyOrder(200, 409);
        assertThat(fx.count("trip_member")).isEqualTo(9);
        error(fx.addNamed(A, trip, "Thừa"), 409, "TRIP_MEMBER_LIMIT_REACHED");
    }

    // TC-08
    @Test
    void ownerDeletesAccount_editorInherits_viewerDoesNot() throws Exception {
        fx.joined(A, trip, B, USER_B, "viewer");
        fx.joined(A, trip, C, c, "editor");
        tx.executeWithoutResult(s -> memberService.beforeAccountRowDeleted(USER_A));
        fx.members(C, trip).andExpect(jsonPath("$.data.myRole").value("owner"))
                .andExpect(jsonPath("$.data.members", hasSize(2)));

        String other = createTrip(mvc, A);
        fx.joined(A, other, B, USER_B, "viewer");
        tx.executeWithoutResult(s -> memberService.beforeAccountRowDeleted(USER_A));
        fx.members(A, other).andExpect(jsonPath("$.data.myRole").value("owner"));
    }

    @Test
    void ownersInheritingFromEachOther_deleteTogether() throws Exception {
        UUID d = UUID.fromString(read(mvc.perform(authed(post(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NO_NAME)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Dũng\","
                        + "\"consent\":{\"accepted\":true,\"termsVersion\":\"mock-1\"}}"))
                .andExpect(status().isCreated()), "$.data.id"));
        String ofC = createTrip(mvc, C);
        String ofD = createTrip(mvc, TOKEN_GOOGLE_NO_NAME);
        fx.joined(C, ofC, TOKEN_GOOGLE_NO_NAME, d, "editor");
        fx.joined(TOKEN_GOOGLE_NO_NAME, ofD, C, c, "editor");
        assertThat(together(List.of(() -> deleteAccount(C), () -> deleteAccount(TOKEN_GOOGLE_NO_NAME))))
                .containsExactly(200, 200);
        assertThat(fx.count("trip WHERE id IN (?, ?)", UUID.fromString(ofC), UUID.fromString(ofD))).isZero();
    }

    @Test
    void approve_whileApplicantDeletesAccount_neverFails() throws Exception {
        String request = read(fx.join(C, read(fx.code(A, trip, false), "$.data.code")), "$.data.id");
        List<Integer> codes = together(List.of(
                () -> fx.approve(A, trip, request).andReturn().getResponse().getStatus(), () -> deleteAccount(C)));
        assertThat(codes.get(0)).isIn(200, 201, 404);
        assertThat(codes.get(1)).isEqualTo(200);
        assertThat(fx.count("trip_member")).isZero();
    }

    private int deleteAccount(String token) throws Exception {
        return mvc.perform(authed(delete(ApiPaths.ACCOUNT_ME), token)
                .header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())).andReturn().getResponse().getStatus();
    }

    @Test
    void transferTwiceAtOnce_formerOwnerIsStillMember() throws Exception {
        UUID b = fx.joined(A, trip, B, USER_B, "viewer");
        List<Integer> codes = together(List.of(() -> fx.transfer(A, trip, b).andReturn().getResponse().getStatus(),
                () -> fx.transfer(A, trip, b).andReturn().getResponse().getStatus()));
        assertThat(codes).containsExactlyInAnyOrder(200, 403);
    }

    @Test
    void renewedInvitation_staysListed_and_unstorableName_isRejected() throws Exception {
        String id = read(fx.invite(A, trip, USER_B, "viewer"), "$.data.id");
        jdbc.update("UPDATE trip_invitation SET created_at = now() - interval '40 days' WHERE id = ?",
                UUID.fromString(id));
        fx.members(A, trip).andExpect(jsonPath("$.data.invitations[*].id", contains(id)));
        fx.addNamed(A, trip, "An\\u0000").andExpect(status().isUnprocessableEntity());
    }

    // TC-09
    @Test
    void notifications() throws Exception {
        String id = read(fx.invite(A, trip, USER_B, "editor"), "$.data.id");
        fx.invite(A, trip, USER_B, "viewer").andExpect(status().isOk());
        fx.mine(ApiPaths.NOTIFICATION_NOTIFICATIONS, B).andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].type").value("trip.invitation.received"))
                .andExpect(jsonPath("$.data[0].body").value("mời bạn đi cùng chuyến Đà Nẵng"))
                .andExpect(jsonPath("$.data[0].target.kind").value("trip_invitations"))
                .andExpect(jsonPath("$.data[0].target.tripId", nullValue()))
                .andExpect(jsonPath("$.data[0].target.available").value(true));
        fx.decline(B, id).andExpect(status().isOk());
        fx.mine(ApiPaths.NOTIFICATION_NOTIFICATIONS, B)
                .andExpect(jsonPath("$.data[0].target.available").value(false));

        String code = read(fx.code(A, trip, false), "$.data.code");
        String request = read(fx.join(C, code), "$.data.id");
        fx.mine(ApiPaths.NOTIFICATION_NOTIFICATIONS, A)
                .andExpect(jsonPath("$.data[0].type").value("trip.join_request.received"))
                .andExpect(jsonPath("$.data[0].body").value("muốn tham gia chuyến Đà Nẵng"))
                .andExpect(jsonPath("$.data[0].target.kind").value("trip_members"))
                .andExpect(jsonPath("$.data[0].target.tripId").value(trip))
                .andExpect(jsonPath("$.data[0].target.available").value(true));
        fx.approve(A, trip, request).andExpect(status().isOk());
        fx.mine(ApiPaths.NOTIFICATION_NOTIFICATIONS, C)
                .andExpect(jsonPath("$.data[0].type").value("trip.join_request.approved"))
                .andExpect(jsonPath("$.data[0].target.kind").value("trip"))
                .andExpect(jsonPath("$.data[0].target.available").value(true));
        fx.leave(C, trip).andExpect(status().isOk());
        fx.mine(ApiPaths.NOTIFICATION_NOTIFICATIONS, C)
                .andExpect(jsonPath("$.data[*].target.available", not(contains(true))));
    }

    private static ResultActions error(ResultActions r, int http, String code) throws Exception {
        return r.andExpect(status().is(http)).andExpect(jsonPath("$.error.code").value(code));
    }
}
