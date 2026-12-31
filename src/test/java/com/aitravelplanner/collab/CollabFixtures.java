package com.aitravelplanner.collab;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static com.aitravelplanner.chat.ChatFixtures.read;
import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Gọi API đi cùng nhau cho test (TASK-212, TASK-213). */
public final class CollabFixtures {

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;

    public CollabFixtures(MockMvc mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    public static String path(String template, String trip, Object id) {
        return template.replace("{tripId}", trip).replaceAll("\\{(memberId|invitationId|requestId)}",
                String.valueOf(id));
    }

    public ResultActions send(MockHttpServletRequestBuilder b, String token, String json) throws Exception {
        return mvc.perform(authed(b, token).header(IdempotencyInterceptor.HEADER, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    public ResultActions members(String token, String trip) throws Exception {
        return mvc.perform(authed(get(path(ApiPaths.TRIP_MEMBERS, trip, null)), token));
    }

    public ResultActions inviteRaw(String token, String trip, String json) throws Exception {
        return send(post(path(ApiPaths.TRIP_TRIP_INVITATIONS, trip, null)), token, json);
    }

    public ResultActions invite(String token, String trip, UUID who, String role) throws Exception {
        return inviteRaw(token, trip, "{\"accountId\":\"" + who + "\",\"role\":\"" + role + "\"}");
    }

    public ResultActions accept(String token, Object invitation) throws Exception {
        return send(post(path(ApiPaths.TRIP_INVITATION_ACCEPT, "", invitation)), token, "");
    }

    public ResultActions decline(String token, Object invitation) throws Exception {
        return send(post(path(ApiPaths.TRIP_INVITATION_DECLINE, "", invitation)), token, "");
    }

    public ResultActions withdrawInvitation(String token, String trip, Object invitation) throws Exception {
        return send(delete(path(ApiPaths.TRIP_TRIP_INVITATION, trip, invitation)), token, "");
    }

    public ResultActions code(String token, String trip, boolean renew) throws Exception {
        return send(post(path(ApiPaths.TRIP_JOIN_CODE, trip, null)), token, "{\"renew\":" + renew + "}");
    }

    public ResultActions join(String token, String code) throws Exception {
        return send(post(ApiPaths.TRIP_JOIN_REQUESTS), token, "{\"code\":\"" + code + "\"}");
    }

    public ResultActions approve(String token, String trip, Object request) throws Exception {
        return send(post(path(ApiPaths.TRIP_JOIN_REQUEST_APPROVE, trip, request)), token, "");
    }

    public ResultActions reject(String token, String trip, Object request) throws Exception {
        return send(post(path(ApiPaths.TRIP_JOIN_REQUEST_REJECT, trip, request)), token, "");
    }

    public ResultActions addNamed(String token, String trip, String name) throws Exception {
        return send(post(path(ApiPaths.TRIP_MEMBERS, trip, null)), token, "{\"name\":\"" + name + "\"}");
    }

    public ResultActions role(String token, String trip, Object member, String role) throws Exception {
        return send(patch(path(ApiPaths.TRIP_MEMBER, trip, member)), token, "{\"role\":\"" + role + "\"}");
    }

    public ResultActions remove(String token, String trip, Object member) throws Exception {
        return send(delete(path(ApiPaths.TRIP_MEMBER, trip, member)), token, "");
    }

    public ResultActions leave(String token, String trip) throws Exception {
        return send(post(path(ApiPaths.TRIP_LEAVE, trip, null)), token, "");
    }

    public ResultActions transfer(String token, String trip, Object member) throws Exception {
        return send(post(path(ApiPaths.TRIP_OWNERSHIP_TRANSFER, trip, null)), token,
                "{\"memberId\":\"" + member + "\"}");
    }

    public ResultActions mine(String path, String token) throws Exception {
        return mvc.perform(authed(get(path), token));
    }

    /** Mời rồi nhận lời. @return id thành viên */
    public UUID joined(String ownerToken, String trip, String token, UUID who, String role) throws Exception {
        String invitation = read(invite(ownerToken, trip, who, role).andExpect(status().isCreated()), "$.data.id");
        accept(token, invitation).andExpect(status().isOk());
        return memberId(trip, who);
    }

    public UUID memberId(String trip, UUID who) {
        return jdbc.queryForObject("SELECT id FROM trip_member WHERE trip_id = ? AND account_id = ?", UUID.class,
                UUID.fromString(trip), who);
    }

    public int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM " + sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
