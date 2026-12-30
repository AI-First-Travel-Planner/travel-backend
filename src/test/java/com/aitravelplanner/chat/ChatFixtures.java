package com.aitravelplanner.chat;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.CheckInFixtures;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.aitravelplanner.community.CommunityBlockIT.authed;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Gọi API nhắn riêng cho test (TASK-193, TASK-194). */
public final class ChatFixtures {

    public static final UUID USER_A = CheckInFixtures.USER_A;
    public static final UUID USER_B = CheckInFixtures.USER_B;

    public final CheckInFixtures posts;
    public final JdbcTemplate jdbc;
    private final MockMvc mvc;

    public ChatFixtures(MockMvc mvc, JdbcTemplate jdbc, MockMediaStorage store) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.posts = new CheckInFixtures(mvc, jdbc, store);
    }

    public void reset(CommunityMockSeeder seeder) {
        jdbc.update("DELETE FROM chat_conversation");
        posts.reset(seeder);
    }

    public ResultActions openRaw(String token, String accountId) throws Exception {
        return mvc.perform(authed(post(ApiPaths.CHAT_DIRECT), token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"accountId\":\"" + accountId + "\"}"));
    }

    public UUID open(String token, UUID other) throws Exception {
        return id(openRaw(token, other.toString()).andExpect(status().is2xxSuccessful()));
    }

    public static String text(String text) {
        return "\"text\":\"" + text + "\"";
    }

    public ResultActions send(String token, UUID conversation, String key, UUID clientId, String fields) throws Exception {
        return mvc.perform(authed(post(path(ApiPaths.CHAT_MESSAGES, conversation, null)), token)
                .header(IdempotencyInterceptor.HEADER, key).contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientMessageId\":\"" + clientId + "\"" + (fields.isEmpty() ? "" : "," + fields) + "}"));
    }

    public ResultActions send(String token, UUID conversation, String fields) throws Exception {
        return send(token, conversation, UUID.randomUUID().toString(), UUID.randomUUID(), fields);
    }

    /** Gửi được một tin, trả id tin. */
    public UUID sent(String token, UUID conversation, String fields) throws Exception {
        return id(send(token, conversation, fields).andExpect(status().isCreated()));
    }

    public ResultActions conversations(String token, String query) throws Exception {
        return perform(get(ApiPaths.CHAT_CONVERSATIONS + query), token);
    }

    public ResultActions messages(String token, UUID conversation, String query) throws Exception {
        return perform(get(path(ApiPaths.CHAT_MESSAGES, conversation, null) + query), token);
    }

    public ResultActions recall(String token, UUID conversation, UUID message) throws Exception {
        return perform(delete(path(ApiPaths.CHAT_MESSAGE, conversation, message)), token);
    }

    public ResultActions heart(String token, UUID conversation, UUID message, boolean on) throws Exception {
        String url = path(ApiPaths.CHAT_MESSAGE_HEART, conversation, message);
        return perform(on ? put(url) : delete(url), token);
    }

    public ResultActions read(String token, UUID conversation, String upToSeq) throws Exception {
        return perform(post(path(ApiPaths.CHAT_READ, conversation, null)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"upToSeq\":" + upToSeq + "}"), token);
    }

    public ResultActions mute(String token, UUID conversation, String muted) throws Exception {
        return perform(put(path(ApiPaths.CHAT_MUTE, conversation, null)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"isMuted\":" + muted + "}"), token);
    }

    public ResultActions perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(authed(request, token));
    }

    private static String path(String template, UUID conversation, UUID message) {
        return template.replace("{conversationId}", conversation.toString())
                .replace("{messageId}", String.valueOf(message));
    }

    public static UUID id(ResultActions r) throws Exception {
        return UUID.fromString(read(r, "$.data.id"));
    }

    public static <T> T read(ResultActions r, String path) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8),
                path);
    }

    /** Chạy cùng lúc, chờ hết, giữ thứ tự. */
    public static <T> List<T> together(List<Callable<T>> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(work.size());
        try {
            CyclicBarrier start = new CyclicBarrier(work.size());
            List<Future<T>> running = new ArrayList<>();
            for (Callable<T> w : work) {
                running.add(pool.submit(() -> {
                    start.await();
                    return w.call();
                }));
            }
            List<T> out = new ArrayList<>();
            for (Future<T> f : running) {
                out.add(f.get());
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }
}
