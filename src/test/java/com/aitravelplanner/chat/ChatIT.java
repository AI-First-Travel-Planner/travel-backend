package com.aitravelplanner.chat;

import com.aitravelplanner.chat.application.ChatPlaceUsage;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.CheckInFixtures;
import com.aitravelplanner.community.CommunityHideIT;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.place.application.PlaceUsagePort;
import com.aitravelplanner.support.WebLayerTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;

import static com.aitravelplanner.chat.ChatFixtures.USER_A;
import static com.aitravelplanner.chat.ChatFixtures.USER_B;
import static com.aitravelplanner.chat.ChatFixtures.id;
import static com.aitravelplanner.chat.ChatFixtures.read;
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
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-193 · FR-BE-67 · {@code chat-api.md} v0.1 §2.1, §2.2, §2.4 → §2.9. */
@WebLayerTest
class ChatIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CommunityMockSeeder seeder;

    @Autowired
    MediaStorage storage;

    @Autowired
    List<PlaceUsagePort> placeUsages;

    ChatFixtures fx;

    @BeforeEach
    void setUp() {
        fx = new ChatFixtures(mvc, jdbc, (MockMediaStorage) storage);
        fx.reset(seeder);
        fx.posts.loadPlaces();
    }

    @AfterEach
    void tearDown() {
        fx.reset(seeder);
    }

    // TC-01
    @Test
    void openDirect_createsOnce_sharedByBoth() throws Exception {
        ResultActions first = fx.openRaw(TOKEN_USER_A, USER_B.toString()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("direct"))
                .andExpect(jsonPath("$.data.title").value("Mock User 2"))
                .andExpect(jsonPath("$.data.participants", hasSize(1)))
                .andExpect(jsonPath("$.data.participants[0].accountId").value(USER_B.toString()))
                .andExpect(jsonPath("$.data.lastMessage").value(nullValue()))
                .andExpect(jsonPath("$.data.unreadCount").value(0))
                .andExpect(jsonPath("$.data.isMuted").value(false))
                .andExpect(jsonPath("$.data.canSend").value(true))
                .andExpect(jsonPath("$.data.latestSyncSeq").value(0));
        fx.openRaw(TOKEN_USER_A, USER_B.toString()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id(first).toString()));
        fx.openRaw(TOKEN_USER_B, USER_A.toString()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id(first).toString()))
                .andExpect(jsonPath("$.data.title").value("Một người dùng"));
    }

    @Test
    void openDirect_rejects() throws Exception {
        error(fx.openRaw(TOKEN_USER_A, USER_A.toString()), 422, "CHAT_SELF_TARGET");
        error(fx.openRaw(TOKEN_USER_A, UUID.randomUUID().toString()), 404, "COMMUNITY_PROFILE_NOT_FOUND");
        error(fx.openRaw(TOKEN_USER_A, "x"), 422, "COMMON_VALIDATION_FAILED");
        fx.posts.block(USER_B, USER_A);
        error(fx.openRaw(TOKEN_USER_A, USER_B.toString()), 404, "COMMUNITY_PROFILE_NOT_FOUND");
        assertThat(fx.posts.count("SELECT count(*) FROM chat_conversation")).isZero();
    }

    @Test
    void openDirect_bothAtOnce_oneConversation() throws Exception {
        List<UUID> ids = together(List.of(() -> fx.open(TOKEN_USER_A, USER_B), () -> fx.open(TOKEN_USER_B, USER_A),
                () -> fx.open(TOKEN_USER_A, USER_B), () -> fx.open(TOKEN_USER_B, USER_A)));
        assertThat(new HashSet<>(ids)).hasSize(1);
        assertThat(fx.posts.count("SELECT count(*) FROM chat_member")).isEqualTo(2);
    }

    // TC-02
    @Test
    void conversations_orderPreviewUnread() throws Exception {
        UUID c = CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        // Chưa có tin: chỉ người mở thấy.
        fx.conversations(TOKEN_USER_A, "").andExpect(jsonPath("$.data", hasSize(1)));
        fx.conversations(TOKEN_USER_B, "").andExpect(jsonPath("$.data", empty()))
                .andExpect(jsonPath("$.pagination.total").value(0));
        UUID ac = fx.open(TOKEN_USER_A, c);
        fx.sent(TOKEN_USER_A, ac, text("Chào"));
        fx.sent(TOKEN_USER_A, ab, text("Mai mấy giờ?"));
        UUID last = fx.sent(TOKEN_USER_A, ab, text("Đi sớm nhé"));

        fx.conversations(TOKEN_USER_B, "").andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].unreadCount").value(2))
                .andExpect(jsonPath("$.data[0].latestSyncSeq").value(2))
                .andExpect(jsonPath("$.data[0].lastMessage.id").value(last.toString()))
                .andExpect(jsonPath("$.data[0].lastMessage.preview").value("Đi sớm nhé"))
                .andExpect(jsonPath("$.data[0].lastMessage.senderId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data[0].lastMessage.isMine").value(false))
                .andExpect(jsonPath("$.data[0].lastMessage.recalled").value(false));
        fx.conversations(TOKEN_USER_A, "").andExpect(jsonPath("$.data[*].id", contains(ab.toString(), ac.toString())))
                .andExpect(jsonPath("$.data[0].unreadCount").value(0))
                .andExpect(jsonPath("$.data[0].lastMessage.isMine").value(true));
        fx.conversations(TOKEN_USER_A, "?limit=1&offset=1")
                .andExpect(jsonPath("$.data[*].id", contains(ac.toString())))
                .andExpect(jsonPath("$.pagination.total").value(2));
        // Ngoài cuối danh sách vẫn đúng tổng.
        fx.conversations(TOKEN_USER_A, "?offset=9").andExpect(jsonPath("$.pagination.total").value(2));

        fx.conversations(TOKEN_USER_A, "?unread=true").andExpect(jsonPath("$.data", empty()));
        fx.sent(TOKEN_USER_B, ab, text("a".repeat(100)));
        fx.conversations(TOKEN_USER_A, "?unread=true").andExpect(jsonPath("$.data[*].id", contains(ab.toString())))
                .andExpect(jsonPath("$.pagination.total").value(1))
                .andExpect(jsonPath("$.data[0].lastMessage.preview").value("a".repeat(79) + "…"));
    }

    /** Người kia mở trước từ lâu mà chưa nhắn: xếp theo lúc mình mở. */
    @Test
    void conversations_emptyOne_sortedByMyOpening() throws Exception {
        UUID c = CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        UUID ab = fx.open(TOKEN_USER_B, USER_A);
        jdbc.update("UPDATE chat_conversation SET created_at = now() - interval '7 days' WHERE id = ?", ab);
        UUID ac = fx.open(TOKEN_USER_A, c);
        fx.sent(TOKEN_USER_A, ac, text("a"));
        Thread.sleep(5);
        fx.open(TOKEN_USER_A, USER_B);
        fx.conversations(TOKEN_USER_A, "").andExpect(jsonPath("$.data[*].id", contains(ab.toString(), ac.toString())));
    }

    // TC-03
    @Test
    void send_text_image_place_post_reply() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID client = UUID.randomUUID();
        UUID first = id(fx.send(TOKEN_USER_A, ab, UUID.randomUUID().toString(), client, text("  Chào <b>bạn</b>  "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.text").value("Chào <b>bạn</b>"))
                .andExpect(jsonPath("$.data.kind").value("text"))
                .andExpect(jsonPath("$.data.seq").value(1)).andExpect(jsonPath("$.data.syncSeq").value(1))
                .andExpect(jsonPath("$.data.clientMessageId").value(client.toString()))
                .andExpect(jsonPath("$.data.isMine").value(true))
                .andExpect(jsonPath("$.data.sender.accountId").value(USER_A.toString()))
                .andExpect(jsonPath("$.data.image").value(nullValue()))
                .andExpect(jsonPath("$.data.recalled").value(false)));

        UUID photo = chatPhoto(USER_A);
        fx.send(TOKEN_USER_A, ab, "\"mediaId\":\"" + photo + "\"").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("image"))
                .andExpect(jsonPath("$.data.image.mediaId").value(photo.toString()))
                .andExpect(jsonPath("$.data.image.url").isNotEmpty());
        preview(TOKEN_USER_B, "Đã gửi một ảnh");

        savePlace(USER_A, ATTRACTION);
        ResultActions place = fx.send(TOKEN_USER_A, ab, "\"placeId\":\"" + ATTRACTION + "\"")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.kind").value("place"))
                .andExpect(jsonPath("$.data.place.placeId").value(ATTRACTION.toString()))
                .andExpect(jsonPath("$.data.place.destinationName").value("Hà Nội"));
        String placeName = read(place, "$.data.place.name");
        preview(TOKEN_USER_B, "Đã gửi " + placeName);

        UUID post = fx.posts.posted(TOKEN_USER_A, USER_A, ATTRACTION, "public");
        fx.send(TOKEN_USER_A, ab, "\"postId\":\"" + post + "\"," + text("Quán này nè")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("post"))
                .andExpect(jsonPath("$.data.text").value("Quán này nè"))
                .andExpect(jsonPath("$.data.post.kind").value("check_in"))
                .andExpect(jsonPath("$.data.post.title").value(placeName))
                .andExpect(jsonPath("$.data.post.photo.url").isNotEmpty())
                .andExpect(jsonPath("$.data.postUnavailable").value(false));
        fx.sent(TOKEN_USER_A, ab, "\"postId\":\"" + post + "\"");
        preview(TOKEN_USER_B, "Đã gửi bài ở " + placeName);
        ResultActions trip = fx.send(TOKEN_USER_A, ab, "\"postId\":\"" + CommunityMockSeeder.SHARED_TRIP_1 + "\"")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.post.kind").value("shared_trip"))
                .andExpect(jsonPath("$.data.post.photo").value(nullValue()));
        preview(TOKEN_USER_B, "Đã gửi chuyến " + read(trip, "$.data.post.title"));

        fx.send(TOKEN_USER_B, ab, "\"replyToMessageId\":\"" + first + "\"," + text("Chào"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.replyTo.messageId").value(first.toString()))
                .andExpect(jsonPath("$.data.replyTo.preview").value("Chào <b>bạn</b>"))
                .andExpect(jsonPath("$.data.replyTo.isMine").value(false));
        // Người kia không thấy mã của máy gửi.
        fx.messages(TOKEN_USER_B, ab, "").andExpect(jsonPath("$.data.messages", hasSize(7)))
                .andExpect(jsonPath("$.data.messages[0].clientMessageId").value(nullValue()));
    }

    @Test
    void send_rejects_writesNothing() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID c = CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        UUID bc = fx.open(TOKEN_USER_B, c);
        UUID other = fx.sent(TOKEN_USER_B, bc, text("riêng"));
        String x = "\"" + UUID.randomUUID() + "\"";
        invalid(ab, "", "text");
        invalid(ab, text("   "), "text");
        invalid(ab, text("a".repeat(2001)), "text");
        invalid(ab, "\"text\":5", "text");
        invalid(ab, text("a\\u0000b"), "text");
        invalid(ab, text("\\ud800"), "text");
        invalid(ab, "\"mediaId\":\"x\"", "mediaId");
        invalid(ab, "\"placeId\":" + x + ",\"postId\":" + x, "postId");
        invalid(ab, text("a") + ",\"replyToMessageId\":\"x\"", "replyToMessageId");
        error(fx.send(TOKEN_USER_A, ab, text("a") + ",\"replyToMessageId\":\"" + other + "\""), 404,
                "CHAT_REPLY_NOT_FOUND");
        error(fx.send(TOKEN_USER_A, ab, "\"placeId\":\"" + ATTRACTION + "\""), 422, "CHAT_SHARE_NOT_ALLOWED");
        error(fx.send(TOKEN_USER_A, ab, "\"placeId\":" + x), 404, "CHAT_SHARE_ITEM_NOT_FOUND");
        error(fx.send(TOKEN_USER_A, ab, "\"postId\":" + x), 404, "CHAT_SHARE_ITEM_NOT_FOUND");
        error(fx.send(TOKEN_USER_A, ab, "\"mediaId\":" + x), 404, "MEDIA_NOT_FOUND");
        error(fx.send(TOKEN_USER_A, ab, "\"mediaId\":\"" + chatPhoto(USER_B) + "\""), 404, "MEDIA_NOT_FOUND");
        error(fx.send(TOKEN_USER_A, ab, "\"mediaId\":\"" + fx.posts.photo(USER_A) + "\""), 422,
                "MEDIA_KIND_MISMATCH");
        UUID used = chatPhoto(USER_A);
        fx.sent(TOKEN_USER_A, ab, "\"mediaId\":\"" + used + "\"");
        error(fx.send(TOKEN_USER_A, ab, "\"mediaId\":\"" + used + "\""), 409, "MEDIA_IN_USE");
        // Cuộc của người khác.
        error(fx.send(TOKEN_USER_A, bc, text("a")), 404, "CHAT_CONVERSATION_NOT_FOUND");
        error(fx.messages(TOKEN_USER_A, bc, ""), 404, "CHAT_CONVERSATION_NOT_FOUND");
        error(fx.recall(TOKEN_USER_A, bc, other), 404, "CHAT_CONVERSATION_NOT_FOUND");
        error(fx.heart(TOKEN_USER_A, bc, other, true), 404, "CHAT_CONVERSATION_NOT_FOUND");
        error(fx.heart(TOKEN_USER_A, ab, other, true), 404, "CHAT_MESSAGE_NOT_FOUND");
        error(fx.read(TOKEN_USER_A, bc, "1"), 404, "CHAT_CONVERSATION_NOT_FOUND");
        error(fx.mute(TOKEN_USER_A, bc, "true"), 404, "CHAT_CONVERSATION_NOT_FOUND");
        // Lần hỏng không tốn số thứ tự (TC-14).
        fx.send(TOKEN_USER_A, ab, text("tiếp")).andExpect(jsonPath("$.data.seq").value(2));
    }

    // TC-04
    @Test
    void messages_latest_before_since() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        fx.messages(TOKEN_USER_A, ab, "").andExpect(jsonPath("$.data.messages", empty()))
                .andExpect(jsonPath("$.data.hasMore").value(false)).andExpect(jsonPath("$.data.latestSyncSeq").value(0));
        List<UUID> ids = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            ids.add(fx.sent(TOKEN_USER_A, ab, text("tin " + i)));
        }
        fx.messages(TOKEN_USER_B, ab, "?limit=2").andExpect(jsonPath("$.data.messages[*].seq", contains(4, 5)))
                .andExpect(jsonPath("$.data.hasMore").value(true)).andExpect(jsonPath("$.data.latestSyncSeq").value(5));
        fx.messages(TOKEN_USER_B, ab, "?limit=3&before=4")
                .andExpect(jsonPath("$.data.messages[*].seq", contains(1, 2, 3)))
                .andExpect(jsonPath("$.data.hasMore").value(false));

        fx.recall(TOKEN_USER_A, ab, ids.get(1)).andExpect(status().isOk());
        fx.heart(TOKEN_USER_B, ab, ids.get(0), true).andExpect(status().isOk());
        fx.sent(TOKEN_USER_B, ab, text("mới"));
        fx.messages(TOKEN_USER_B, ab, "?since=5").andExpect(jsonPath("$.data.messages[*].seq", contains(1, 2, 6)))
                .andExpect(jsonPath("$.data.messages[0].isHeartedByMe").value(true))
                .andExpect(jsonPath("$.data.messages[1].recalled").value(true))
                .andExpect(jsonPath("$.data.latestSyncSeq").value(8)).andExpect(jsonPath("$.data.hasMore").value(false));
        fx.messages(TOKEN_USER_B, ab, "?since=8").andExpect(jsonPath("$.data.messages", empty()));
        error(fx.messages(TOKEN_USER_B, ab, "?since=9"), 409, "CHAT_SYNC_TOO_OLD");
        fx.messages(TOKEN_USER_B, ab, "?since=1&before=3").andExpect(status().isUnprocessableEntity());
        fx.messages(TOKEN_USER_B, ab, "?limit=51").andExpect(status().is4xxClientError());

        jdbc.update("INSERT INTO chat_message (id, conversation_id, sender_id, client_message_id, seq, sync_seq, kind, "
                + "text, text_search, created_at) SELECT gen_random_uuid(), ?, ?, gen_random_uuid(), 100 + g, 100 + g, "
                + "'text', 'x', 'x', now() FROM generate_series(1, 200) g", ab, USER_A);
        jdbc.update("UPDATE chat_conversation SET last_seq = 300, last_sync_seq = 300 WHERE id = ?", ab);
        fx.messages(TOKEN_USER_B, ab, "?since=8").andExpect(jsonPath("$.data.messages", hasSize(200)));
        error(fx.messages(TOKEN_USER_B, ab, "?since=7"), 409, "CHAT_SYNC_TOO_OLD");
    }

    // TC-05
    @Test
    void send_retries_oneMessage() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        String key = UUID.randomUUID().toString();
        UUID client = UUID.randomUUID();
        UUID photo = chatPhoto(USER_A);
        String body = "\"mediaId\":\"" + photo + "\"";
        UUID sent = id(fx.send(TOKEN_USER_A, ab, key, client, body).andExpect(status().isCreated()));
        assertThat(jdbc.queryForList("SELECT response_body FROM idempotency_key", String.class))
                .noneMatch(b -> b != null && b.contains("url"));
        fx.send(TOKEN_USER_A, ab, key, client, body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(sent.toString()))
                .andExpect(jsonPath("$.data.image.url").isNotEmpty()).andExpect(jsonPath("$.success").value(true));
        fx.send(TOKEN_USER_A, ab, UUID.randomUUID().toString(), client, body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(sent.toString()));
        fx.recall(TOKEN_USER_A, ab, sent);
        fx.send(TOKEN_USER_A, ab, key, client, body).andExpect(jsonPath("$.data.recalled").value(true));
        assertThat(fx.posts.count("SELECT count(*) FROM chat_message")).isEqualTo(1);
    }

    @Test
    void send_sameClientIdAtOnce_oneMessage() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID client = UUID.randomUUID();
        Callable<UUID> send = () -> id(fx.send(TOKEN_USER_A, ab, UUID.randomUUID().toString(), client, text("a"))
                .andExpect(status().isCreated()));
        assertThat(new HashSet<>(together(List.of(send, send, send)))).hasSize(1);
        assertThat(fx.posts.count("SELECT count(*) FROM chat_message")).isEqualTo(1);
    }

    @Test
    void send_sameKeyAfterPhotoReady_isCreated() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID photo = fx.posts.photo(USER_A, "chat_image", "processing", null);
        String key = UUID.randomUUID().toString();
        UUID client = UUID.randomUUID();
        error(fx.send(TOKEN_USER_A, ab, key, client, "\"mediaId\":\"" + photo + "\""), 409, "MEDIA_NOT_READY");
        jdbc.update("UPDATE media SET status = 'ready', moderation = 'passed', ready_at = now() WHERE id = ?", photo);
        fx.send(TOKEN_USER_A, ab, key, client, "\"mediaId\":\"" + photo + "\"").andExpect(status().isCreated());
    }

    // TC-06
    @Test
    void parallelSends_syncNeverMisses() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        List<Callable<Set<Integer>>> work = new ArrayList<>();
        for (String token : List.of(TOKEN_USER_A, TOKEN_USER_B)) {
            for (int t = 0; t < 2; t++) {
                work.add(() -> {
                    for (int i = 0; i < 5; i++) {
                        fx.sent(token, ab, text("x"));
                    }
                    return Set.of();
                });
            }
        }
        work.add(() -> {
            Set<Integer> seen = new HashSet<>();
            int since = 0;
            for (int i = 0; i < 400 && since < 20; i++) {
                ResultActions r = fx.messages(TOKEN_USER_B, ab, "?since=" + since).andExpect(status().isOk());
                List<Integer> seqs = read(r, "$.data.messages[*].seq");
                seen.addAll(seqs);
                since = read(r, "$.data.latestSyncSeq");
            }
            return seen;
        });
        Set<Integer> seen = together(work).get(4);
        assertThat(seen).containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, 20).boxed().toList());
    }

    // TC-07
    @Test
    void send_thirtyFirstInAMinute_429() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID first = fx.sent(TOKEN_USER_A, ab, text("1"));
        jdbc.update("INSERT INTO chat_message (id, conversation_id, sender_id, client_message_id, seq, sync_seq, kind, "
                + "text, text_search, created_at) SELECT gen_random_uuid(), ?, ?, gen_random_uuid(), 100 + g, 100 + g, "
                + "'text', 'x', 'x', now() FROM generate_series(1, 28) g", ab, USER_A);
        jdbc.update("UPDATE chat_conversation SET last_seq = 200, last_sync_seq = 200 WHERE id = ?", ab);
        List<Integer> codes = together(List.of(
                () -> fx.send(TOKEN_USER_A, ab, text("a")).andReturn().getResponse().getStatus(),
                () -> fx.send(TOKEN_USER_A, ab, text("b")).andReturn().getResponse().getStatus()));
        assertThat(codes).containsExactlyInAnyOrder(201, 429);
        String key = UUID.randomUUID().toString();
        UUID client = UUID.randomUUID();
        error(fx.send(TOKEN_USER_A, ab, key, client, text("c")), 429, "COMMON_RATE_LIMITED")
                .andExpect(header().exists("Retry-After"));
        fx.sent(TOKEN_USER_B, ab, text("b vẫn gửi được"));
        jdbc.update("UPDATE chat_message SET created_at = now() - interval '2 minutes' WHERE id <> ?", first);
        fx.send(TOKEN_USER_A, ab, key, client, text("c")).andExpect(status().isCreated());
    }

    // TC-08
    @Test
    void recall_removesContent() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID photo = chatPhoto(USER_A);
        UUID m = fx.sent(TOKEN_USER_A, ab, "\"mediaId\":\"" + photo + "\"," + text("bí mật"));
        UUID reply = fx.sent(TOKEN_USER_B, ab, "\"replyToMessageId\":\"" + m + "\"," + text("ok"));
        fx.heart(TOKEN_USER_B, ab, m, true).andExpect(jsonPath("$.data.heartCount").value(1));
        error(fx.recall(TOKEN_USER_B, ab, m), 403, "CHAT_NOT_MESSAGE_AUTHOR");
        fx.recall(TOKEN_USER_A, ab, m).andExpect(status().isOk()).andExpect(jsonPath("$.data.recalled").value(true))
                .andExpect(jsonPath("$.data.kind").value("image")).andExpect(jsonPath("$.data.text").value(nullValue()))
                .andExpect(jsonPath("$.data.image").value(nullValue()))
                .andExpect(jsonPath("$.data.imageUnavailable").value(false))
                .andExpect(jsonPath("$.data.heartCount").value(0)).andExpect(jsonPath("$.data.syncSeq").value(4));
        fx.recall(TOKEN_USER_A, ab, m).andExpect(status().isOk()).andExpect(jsonPath("$.data.syncSeq").value(4));
        assertThat(fx.posts.count("SELECT count(*) FROM chat_message WHERE id = ? AND text IS NULL "
                + "AND text_search IS NULL AND media_id IS NULL", m)).isEqualTo(1);
        fx.perform(delete(ApiPaths.MEDIA_BY_ID.replace("{mediaId}", photo.toString())), TOKEN_USER_A)
                .andExpect(status().isOk());
        error(fx.heart(TOKEN_USER_B, ab, m, true), 409, "CHAT_MESSAGE_RECALLED");
        fx.heart(TOKEN_USER_B, ab, m, false).andExpect(status().isOk());
        fx.messages(TOKEN_USER_A, ab, "?before=3")
                .andExpect(jsonPath("$.data.messages[1].id").value(reply.toString()))
                .andExpect(jsonPath("$.data.messages[1].replyTo.recalled").value(true))
                .andExpect(jsonPath("$.data.messages[1].replyTo.preview").value("Tin nhắn đã thu hồi"));
        fx.recall(TOKEN_USER_B, ab, reply);
        preview(TOKEN_USER_A, "Tin nhắn đã thu hồi");
        fx.conversations(TOKEN_USER_A, "").andExpect(jsonPath("$.data[0].unreadCount").value(0));
    }

    @Test
    void heart_isIdempotent_perPerson() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID m = fx.sent(TOKEN_USER_A, ab, text("a"));
        fx.heart(TOKEN_USER_B, ab, m, true).andExpect(jsonPath("$.data.isHeartedByMe").value(true));
        fx.heart(TOKEN_USER_B, ab, m, true).andExpect(jsonPath("$.data.heartCount").value(1));
        fx.heart(TOKEN_USER_A, ab, m, true).andExpect(jsonPath("$.data.heartCount").value(2));
        fx.heart(TOKEN_USER_B, ab, m, false).andExpect(jsonPath("$.data.heartCount").value(1))
                .andExpect(jsonPath("$.data.isHeartedByMe").value(false));
        fx.heart(TOKEN_USER_B, ab, m, false).andExpect(status().isOk());
        // Chỉ ba lần đổi thật làm tăng mốc.
        fx.messages(TOKEN_USER_A, ab, "").andExpect(jsonPath("$.data.latestSyncSeq").value(4));
    }

    // TC-09
    @Test
    void postCard_followsReadersPermission() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID followersOnly = fx.posts.posted(TOKEN_USER_A, USER_A, ATTRACTION, "followers");
        fx.sent(TOKEN_USER_A, ab, "\"postId\":\"" + followersOnly + "\"");
        fx.messages(TOKEN_USER_A, ab, "").andExpect(jsonPath("$.data.messages[0].post.id")
                .value(followersOnly.toString()));
        fx.messages(TOKEN_USER_B, ab, "").andExpect(jsonPath("$.data.messages[0].post").value(nullValue()))
                .andExpect(jsonPath("$.data.messages[0].postUnavailable").value(true));
        preview(TOKEN_USER_B, "Đã gửi một bài viết");
        fx.posts.follow(USER_B, USER_A);
        fx.messages(TOKEN_USER_B, ab, "").andExpect(jsonPath("$.data.messages[0].postUnavailable").value(false));
        jdbc.update("DELETE FROM community_check_in WHERE id = ?", followersOnly);
        fx.messages(TOKEN_USER_A, ab, "").andExpect(jsonPath("$.data.messages[0].postUnavailable").value(true));
        // Không gửi được bài mình không xem được.
        UUID hidden = fx.posts.posted(TOKEN_USER_A, USER_A, ATTRACTION, "private");
        error(fx.send(TOKEN_USER_B, ab, "\"postId\":\"" + hidden + "\""), 404, "CHAT_SHARE_ITEM_NOT_FOUND");
    }

    // TC-10
    @Test
    void block_hidesBothSides_unblockRestores() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID m = fx.sent(TOKEN_USER_A, ab, text("a"));
        fx.posts.block(USER_B, USER_A);
        for (String token : List.of(TOKEN_USER_A, TOKEN_USER_B)) {
            fx.conversations(token, "").andExpect(jsonPath("$.data", empty()))
                    .andExpect(jsonPath("$.pagination.total").value(0));
            error(fx.messages(token, ab, ""), 404, "CHAT_CONVERSATION_NOT_FOUND");
            error(fx.send(token, ab, text("b")), 404, "CHAT_CONVERSATION_NOT_FOUND");
            error(fx.recall(token, ab, m), 404, "CHAT_CONVERSATION_NOT_FOUND");
            error(fx.read(token, ab, "1"), 404, "CHAT_CONVERSATION_NOT_FOUND");
        }
        jdbc.update("DELETE FROM community_block");
        fx.conversations(TOKEN_USER_B, "").andExpect(jsonPath("$.data[0].unreadCount").value(1));
        fx.messages(TOKEN_USER_B, ab, "").andExpect(jsonPath("$.data.messages", hasSize(1)));
    }

    // TC-11
    @Test
    void read_onlyForward_mute() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        for (int i = 0; i < 3; i++) {
            fx.sent(TOKEN_USER_A, ab, text("a"));
        }
        fx.read(TOKEN_USER_B, ab, "2").andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1));
        fx.read(TOKEN_USER_B, ab, "0").andExpect(jsonPath("$.data.unreadCount").value(1));
        fx.read(TOKEN_USER_B, ab, "999999999999").andExpect(jsonPath("$.data.unreadCount").value(0));
        fx.sent(TOKEN_USER_A, ab, text("sau"));
        fx.conversations(TOKEN_USER_B, "").andExpect(jsonPath("$.data[0].unreadCount").value(1));
        for (String bad : List.of("-1", "null", "\"1\"", "1.5")) {
            error(fx.read(TOKEN_USER_B, ab, bad), 422, "COMMON_VALIDATION_FAILED");
        }
        fx.mute(TOKEN_USER_B, ab, "true").andExpect(jsonPath("$.data.isMuted").value(true));
        fx.conversations(TOKEN_USER_B, "").andExpect(jsonPath("$.data[0].isMuted").value(true));
        fx.conversations(TOKEN_USER_A, "").andExpect(jsonPath("$.data[0].isMuted").value(false));
        error(fx.mute(TOKEN_USER_B, ab, "null"), 422, "COMMON_VALIDATION_FAILED");
        jdbc.update("INSERT INTO chat_message (id, conversation_id, sender_id, client_message_id, seq, sync_seq, kind, "
                + "text, text_search, created_at) SELECT gen_random_uuid(), ?, ?, gen_random_uuid(), 100 + g, 100 + g, "
                + "'text', 'x', 'x', now() FROM generate_series(1, 150) g", ab, USER_A);
        jdbc.update("UPDATE chat_conversation SET last_seq = 250, last_sync_seq = 250 WHERE id = ?", ab);
        fx.conversations(TOKEN_USER_B, "").andExpect(jsonPath("$.data[0].unreadCount").value(99));
    }

    // TC-12
    @Test
    void deleteAccount_keepsForOther_thenGone() throws Exception {
        UUID c = CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        UUID ac = fx.open(TOKEN_GOOGLE_NEW, USER_A);
        fx.sent(TOKEN_GOOGLE_NEW, ac, text("nhớ mang áo mưa"));
        fx.sent(TOKEN_GOOGLE_NEW, ac, "\"mediaId\":\"" + chatPhoto(c) + "\"");
        fx.perform(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW).andExpect(status().is2xxSuccessful());
        fx.conversations(TOKEN_USER_A, "").andExpect(jsonPath("$.data[0].title").value("Người dùng đã xoá"))
                .andExpect(jsonPath("$.data[0].participants", empty()))
                .andExpect(jsonPath("$.data[0].canSend").value(false))
                .andExpect(jsonPath("$.data[0].unreadCount").value(2));
        fx.messages(TOKEN_USER_A, ac, "").andExpect(jsonPath("$.data.messages[0].text").value("nhớ mang áo mưa"))
                .andExpect(jsonPath("$.data.messages[0].sender").value(nullValue()))
                .andExpect(jsonPath("$.data.messages[0].isMine").value(false))
                .andExpect(jsonPath("$.data.messages[1].image").value(nullValue()))
                .andExpect(jsonPath("$.data.messages[1].imageUnavailable").value(true));
        error(fx.send(TOKEN_USER_A, ac, text("a")), 409, "CHAT_RECIPIENT_UNAVAILABLE");
        assertThat(fx.posts.count("SELECT count(*) FROM media WHERE account_id = ?", c)).isZero();
    }

    @Test
    void lastMemberDeleted_removesConversation() throws Exception {
        CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        UUID ac = fx.open(TOKEN_GOOGLE_NEW, USER_A);
        fx.sent(TOKEN_GOOGLE_NEW, ac, text("a"));
        // Người kia đã xoá tài khoản trước đó.
        jdbc.update("UPDATE chat_conversation SET low_account_id = NULLIF(low_account_id, ?), "
                + "high_account_id = NULLIF(high_account_id, ?)", USER_A, USER_A);
        jdbc.update("DELETE FROM chat_member WHERE account_id = ?", USER_A);
        fx.perform(delete(ApiPaths.ACCOUNT_ME), TOKEN_GOOGLE_NEW).andExpect(status().is2xxSuccessful());
        assertThat(fx.posts.count("SELECT count(*) FROM chat_conversation")).isZero();
        assertThat(fx.posts.count("SELECT count(*) FROM chat_message")).isZero();
    }

    // TC-13
    @Test
    void messageHoldsPhotoAndPlace() throws Exception {
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID photo = chatPhoto(USER_A);
        fx.sent(TOKEN_USER_A, ab, "\"mediaId\":\"" + photo + "\"");
        error(fx.perform(delete(ApiPaths.MEDIA_BY_ID.replace("{mediaId}", photo.toString())), TOKEN_USER_A), 409,
                "MEDIA_IN_USE");
        savePlace(USER_A, ATTRACTION);
        fx.sent(TOKEN_USER_A, ab, "\"placeId\":\"" + ATTRACTION + "\"");
        jdbc.update("DELETE FROM community_saved_place");
        // Dữ liệu mẫu cũng dùng các nơi này, nên chỉ hỏi phần của tin nhắn.
        assertThat(placeUsages.stream().filter(ChatPlaceUsage.class::isInstance)
                .flatMap(u -> u.inUse(List.of(ATTRACTION, CheckInFixtures.DINING)).stream()))
                .containsExactly(ATTRACTION);
    }

    /** Bài đã gửi còn, người viết bài bị chặn với người đọc ⇒ không lộ. */
    @Test
    void messages_neverLeakPostOfBlockedAuthor() throws Exception {
        UUID c = CommunityHideIT.register(mvc, TOKEN_GOOGLE_NEW);
        UUID ab = fx.open(TOKEN_USER_A, USER_B);
        UUID post = fx.posts.posted(TOKEN_GOOGLE_NEW, c, ATTRACTION, "public");
        fx.sent(TOKEN_USER_A, ab, "\"postId\":\"" + post + "\"");
        fx.posts.block(c, USER_B);
        String body = fx.messages(TOKEN_USER_B, ab, "").andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(c.toString()).doesNotContain(post.toString());
        fx.messages(TOKEN_USER_A, ab, "").andExpect(jsonPath("$.data.messages[*].post.id",
                hasItem(post.toString()))).andExpect(jsonPath("$.data.messages[0].post.title", not(containsString("?"))));
    }

    private UUID chatPhoto(UUID account) {
        return fx.posts.photo(account, "chat_image", "ready", null);
    }

    private void savePlace(UUID account, UUID place) {
        jdbc.update("INSERT INTO community_saved_place (account_id, place_id, saved_at) VALUES (?, ?, now())", account,
                place);
    }

    private void preview(String token, String expected) throws Exception {
        fx.conversations(token, "").andExpect(jsonPath("$.data[0].lastMessage.preview").value(expected));
    }

    private void invalid(UUID conversation, String fields, String field) throws Exception {
        error(fx.send(TOKEN_USER_A, conversation, fields), 422, "CHAT_MESSAGE_INVALID")
                .andExpect(jsonPath("$.error.details.fieldErrors[*].field", hasItem(field)));
    }

    private static ResultActions error(ResultActions r, int status, String code) throws Exception {
        return r.andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(code));
    }
}
