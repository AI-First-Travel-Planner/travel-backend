package com.aitravelplanner.chat;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.community.CommunityHideIT;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static com.aitravelplanner.chat.ChatFixtures.USER_A;
import static com.aitravelplanner.chat.ChatFixtures.USER_B;
import static com.aitravelplanner.chat.ChatFixtures.text;
import static com.aitravelplanner.chat.ChatFixtures.together;
import static com.aitravelplanner.community.CheckInFixtures.ATTRACTION;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-194 · FR-BE-67 · {@code chat-api.md} v0.1 §2.3, §2.10, §2.11. */
@WebLayerTest
class ChatDiscoveryIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    @Autowired
    TransactionTemplate tx;

    ChatFixtures fx;
    UUID c;

    @BeforeEach
    void setUp() throws Exception {
        fx = new ChatFixtures(mvc, jdbc, (MockMediaStorage) storage);
        fx.reset(seeder);
        fx.posts.loadPlaces();
        c = CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        jdbc.update("UPDATE account SET display_name = 'Đà Nẵng Travel' WHERE id = ?", c);
    }

    @AfterEach
    void tearDown() {
        fx.reset(seeder);
    }

    // TC-01
    @Test
    void contacts_followingFollowersAndChats() throws Exception {
        contacts("").andExpect(jsonPath("$.data", empty())).andExpect(jsonPath("$.pagination.total").value(0));
        // Cuộc chưa có tin thì chưa phải người quen.
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        contacts("").andExpect(jsonPath("$.data", empty()));
        fx.sent(TOKEN_USER_A, ab, text("a"));
        fx.posts.follow(USER_A, USER_B);
        fx.posts.follow(c, USER_A);
        contacts("").andExpect(jsonPath("$.data[*].accountId", contains(c.toString(), USER_B.toString())))
                .andExpect(jsonPath("$.data[1].isFollowing").value(true));
        contacts("?limit=1&offset=1").andExpect(jsonPath("$.data[*].accountId", contains(USER_B.toString())))
                .andExpect(jsonPath("$.pagination.total").value(2));
        contacts("?q=da nang").andExpect(jsonPath("$.data[*].accountId", contains(c.toString())));
        contacts("?q=mock_user").andExpect(jsonPath("$.data[*].accountId", contains(USER_B.toString())));
        fx.posts.block(c, USER_A);
        contacts("").andExpect(jsonPath("$.data[*].accountId", contains(USER_B.toString())));
    }

    // TC-02
    @Test
    void search_ignoresAccents_onlyMine() throws Exception {
        UUID ac = fx.open(TOKEN_USER_A, c);
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID bc = fx.open(TOKEN_USER_B, c);
        UUID hit = fx.sent(TOKEN_USER_A, ab, text("x".repeat(100) + " đi Đà Nẵng nhé " + "y".repeat(100)));
        fx.sent(TOKEN_USER_B, bc, text("đà nẵng của người khác"));
        fx.sent(TOKEN_USER_A, ac, text("giảm 50% thôi"));
        UUID recalled = fx.sent(TOKEN_USER_A, ab, text("da nang thu hồi"));
        fx.recall(TOKEN_USER_A, ab, recalled);

        search("da nang").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversations[*].id", contains(ac.toString())))
                .andExpect(jsonPath("$.data.messages", hasSize(1)))
                .andExpect(jsonPath("$.data.messages[0].messageId").value(hit.toString()))
                .andExpect(jsonPath("$.data.messages[0].conversationTitle").value("Mock User 2"))
                .andExpect(jsonPath("$.data.messages[0].preview", containsString("Đà Nẵng")))
                .andExpect(jsonPath("$.data.messages[0].seq").value(1));
        search("ĐÀ NẴNG").andExpect(jsonPath("$.data.messages", hasSize(1)));
        search("50%").andExpect(jsonPath("$.data.messages", hasSize(1)));
        search("%%").andExpect(jsonPath("$.data.messages", empty()));
        search("__").andExpect(jsonPath("$.data.messages", empty()));
        search("\\\\").andExpect(jsonPath("$.data.messages", empty()));
        search(" a ").andExpect(status().isUnprocessableEntity());
        search("a".repeat(101)).andExpect(status().isUnprocessableEntity());
        fx.posts.block(c, USER_A);
        search("da nang").andExpect(jsonPath("$.data.conversations", empty()));
        search("giam").andExpect(jsonPath("$.data.messages", empty()));
    }

    // TC-03
    @Test
    void shares_eachPersonOnItsOwn() throws Exception {
        UUID shared = fx.posts.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        fx.posts.block(c, USER_A);
        String key = UUID.randomUUID().toString();
        String body = "{\"postId\":\"" + shared + "\",\"text\":\"Xem nè\",\"accountIds\":[\"" + USER_B + "\",\"" + c
                + "\",\"" + USER_A + "\"]}";
        for (int i = 0; i < 2; i++) {
            shares(key, body).andExpect(status().isOk()).andExpect(jsonPath("$.data.results", hasSize(3)))
                    .andExpect(jsonPath("$.data.results[0].accountId").value(USER_B.toString()))
                    .andExpect(jsonPath("$.data.results[0].isSent").value(true))
                    .andExpect(jsonPath("$.data.results[0].messageId").isNotEmpty())
                    .andExpect(jsonPath("$.data.results[1].isSent").value(false))
                    .andExpect(jsonPath("$.data.results[1].errorCode").value("COMMUNITY_PROFILE_NOT_FOUND"))
                    .andExpect(jsonPath("$.data.results[2].errorCode").value("CHAT_SELF_TARGET"));
        }
        fx.conversations(TOKEN_USER_B, "").andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].unreadCount").value(1))
                .andExpect(jsonPath("$.data[0].lastMessage.preview").value("Xem nè"));
        assertThat(fx.posts.count("SELECT count(*) FROM chat_conversation")).isEqualTo(1);
    }

    @Test
    void shares_rejectsWhole() throws Exception {
        String b = "\"accountIds\":[\"" + USER_B + "\"]";
        String place = "\"placeId\":\"" + ATTRACTION + "\"";
        reject("{" + place + "," + b + "}", 422, "CHAT_SHARE_NOT_ALLOWED");
        reject("{\"postId\":\"" + UUID.randomUUID() + "\"," + b + "}", 404, "CHAT_SHARE_ITEM_NOT_FOUND");
        reject("{" + b + "}", 422, "CHAT_MESSAGE_INVALID");
        reject("{" + place + ",\"accountIds\":[]}", 422, "CHAT_MESSAGE_INVALID");
        reject("{" + place + ",\"accountIds\":[\"" + USER_B + "\",\"" + USER_B + "\"]}", 422, "CHAT_MESSAGE_INVALID");
        String eleven = String.join(",", java.util.Collections.nCopies(11, "\"" + UUID.randomUUID() + "\""));
        reject("{" + place + ",\"accountIds\":[" + eleven + "]}", 422, "CHAT_MESSAGE_INVALID");
        reject("{" + place + "," + b + ",\"text\":\"" + "a".repeat(501) + "\"}", 422, "CHAT_MESSAGE_INVALID");
        assertThat(fx.posts.count("SELECT count(*) FROM chat_conversation")).isZero();
    }

    /** Chia sẻ từ màn khác không phải là đọc cuộc. */
    @Test
    void shares_keepMyUnread() throws Exception {
        UUID ab = fx.open(TOKEN_USER_B, USER_A);
        fx.sent(TOKEN_USER_B, ab, text("đọc chưa?"));
        UUID post = fx.posts.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        shares(UUID.randomUUID().toString(), "{\"postId\":\"" + post + "\",\"accountIds\":[\"" + USER_B + "\"]}")
                .andExpect(jsonPath("$.data.results[0].isSent").value(true));
        fx.conversations(TOKEN_USER_A, "?unread=true").andExpect(jsonPath("$.data[0].unreadCount").value(1));
    }

    /** Một người xoá tài khoản đúng lúc gửi: người khác vẫn nhận. */
    @Test
    void shares_personDeletedMeanwhile_othersStillGetIt() throws Exception {
        UUID post = fx.posts.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        String body = "{\"postId\":\"" + post + "\",\"accountIds\":[\"" + USER_B + "\",\"" + c + "\"]}";
        CountDownLatch deleted = new CountDownLatch(1);
        List<Object> done = together(List.of(() -> tx.execute(s -> {
            jdbc.update("DELETE FROM account WHERE id = ?", c);
            deleted.countDown();
            try {
                Thread.sleep(700);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return 1;
        }), () -> {
            deleted.await();
            return shares(UUID.randomUUID().toString(), body);
        }));
        ((ResultActions) done.get(1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results[0].isSent").value(true))
                .andExpect(jsonPath("$.data.results[1].errorCode").value("COMMUNITY_PROFILE_NOT_FOUND"));
    }

    // TC-04
    @Test
    void shares_toEachOtherAtOnce_noDeadlock() throws Exception {
        UUID a = fx.posts.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        String toBC = "{\"postId\":\"" + a + "\",\"accountIds\":[\"" + USER_B + "\",\"" + c + "\"]}";
        String toCA = "{\"postId\":\"" + a + "\",\"accountIds\":[\"" + c + "\",\"" + USER_A + "\"]}";
        String toAB = "{\"postId\":\"" + a + "\",\"accountIds\":[\"" + USER_A + "\",\"" + USER_B + "\"]}";
        for (int round = 0; round < 3; round++) {
            List<Integer> codes = together(List.of(() -> code(TOKEN_USER_A, toBC), () -> code(TOKEN_USER_B, toCA),
                    () -> code(TOKEN_GOOGLE_NEW, toAB)));
            assertThat(codes).containsOnly(200);
        }
        assertThat(fx.posts.count("SELECT count(*) FROM chat_conversation")).isEqualTo(3);
        assertThat(fx.posts.count("SELECT count(*) FROM chat_message")).isEqualTo(18);
    }

    private int code(String token, String body) throws Exception {
        return shares(token, UUID.randomUUID().toString(), body).andReturn().getResponse().getStatus();
    }

    private void reject(String body, int status, String code) throws Exception {
        shares(UUID.randomUUID().toString(), body).andExpect(status().is(status))
                .andExpect(jsonPath("$.error.code").value(code));
    }

    private ResultActions shares(String key, String body) throws Exception {
        return shares(TOKEN_USER_A, key, body);
    }

    private ResultActions shares(String token, String key, String body) throws Exception {
        return fx.perform(post(ApiPaths.CHAT_SHARES).header(IdempotencyInterceptor.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content(body), token);
    }

    private ResultActions contacts(String query) throws Exception {
        return fx.perform(get(ApiPaths.CHAT_CONTACTS + query), TOKEN_USER_A);
    }

    private ResultActions search(String q) throws Exception {
        return fx.perform(get(ApiPaths.CHAT_SEARCH).queryParam("q", q), TOKEN_USER_A);
    }
}
