package com.aitravelplanner.chat;

import com.aitravelplanner.collab.CollabFixtures;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.community.CheckInFixtures;
import com.aitravelplanner.community.CommunityHideIT;
import com.aitravelplanner.community.persistence.CommunityMockSeeder;
import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.itinerary.api.ItineraryTestSupport.Act;
import com.aitravelplanner.realtime.application.RealtimeConnection;
import com.aitravelplanner.realtime.application.RealtimeSessions;
import com.aitravelplanner.realtime.application.RealtimeTickets;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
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
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static com.aitravelplanner.chat.ChatFixtures.USER_A;
import static com.aitravelplanner.chat.ChatFixtures.USER_B;
import static com.aitravelplanner.chat.ChatFixtures.id;
import static com.aitravelplanner.chat.ChatFixtures.read;
import static com.aitravelplanner.chat.ChatFixtures.text;
import static com.aitravelplanner.chat.ChatFixtures.together;
import static com.aitravelplanner.community.CheckInFixtures.ATTRACTION;
import static com.aitravelplanner.community.CheckInFixtures.DA_NANG;
import static com.aitravelplanner.community.CheckInFixtures.DA_NANG_PLACE;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_GOOGLE_NEW;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_B;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.createTrip;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertJob;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.insertOption;
import static com.aitravelplanner.itinerary.api.ItineraryTestSupport.select;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-214 · FR-BE-69 · {@code chat-api.md} v0.3 §1.5, §2.12. Trưởng nhóm là user A; B và C vào sau. */
@WebLayerTest
class TripGroupChatIT {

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
    RealtimeSessions sessions;

    ChatFixtures fx;
    CollabFixtures people;
    UUID c;
    String trip;
    private final List<RealtimeConnection> connections = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        fx = new ChatFixtures(mvc, jdbc, (MockMediaStorage) storage);
        reset();
        fx.posts.loadPlaces();
        people = new CollabFixtures(mvc, jdbc);
        c = CommunityHideIT.register(mvc, C);
        trip = createTrip(mvc, A);
    }

    @AfterEach
    void reset() {
        connections.forEach(RealtimeConnection::closedByPeer);
        jdbc.update("DELETE FROM notification");
        fx.reset(seeder);
    }

    private ResultActions group(String token) throws Exception {
        return fx.perform(post(ApiPaths.CHAT_TRIP_GROUP.replace("{tripId}", trip)), token);
    }

    /** A, B, C cùng chuyến. @return nhóm */
    private UUID three() throws Exception {
        people.joined(A, trip, B, USER_B, "viewer");
        people.joined(A, trip, C, c, "viewer");
        return id(group(A).andExpect(status().isOk()));
    }

    private static void error(ResultActions r, int status, String code) throws Exception {
        r.andExpect(status().is(status)).andExpect(jsonPath("$.error.code").value(code));
    }

    // TC-01
    @Test
    void open_alone_once_outsiderGets404() throws Exception {
        error(group(B), 404, "TRIP_NOT_FOUND");
        List<UUID> ids = together(List.of(() -> id(group(A)), () -> id(group(A)), () -> id(group(A))));
        assertThat(new HashSet<>(ids)).hasSize(1);
        group(A).andExpect(status().isOk()).andExpect(jsonPath("$.data.kind").value("trip_group"))
                .andExpect(jsonPath("$.data.tripId").value(trip))
                .andExpect(jsonPath("$.data.title").value("Đà Nẵng"))
                .andExpect(jsonPath("$.data.participants", empty()))
                .andExpect(jsonPath("$.data.coverPhoto").hasJsonPath())
                .andExpect(jsonPath("$.data.canSend").value(true))
                .andExpect(jsonPath("$.data.lastMessage").value(nullValue()));
        fx.sent(A, ids.getFirst(), text("Ghi chú cho mình"));
    }

    // TC-01, AC 1
    @Test
    void secondMember_createsGroup_forEveryone() throws Exception {
        people.addNamed(A, trip, "Bé Na").andExpect(status().isCreated());
        people.joined(A, trip, B, USER_B, "viewer");
        for (String token : List.of(A, B)) {
            fx.conversations(token, "").andExpect(jsonPath("$.data", hasSize(1)))
                    .andExpect(jsonPath("$.data[0].kind").value("trip_group"))
                    .andExpect(jsonPath("$.data[0].participants", hasSize(1)));
        }
        fx.conversations(C, "").andExpect(jsonPath("$.data", empty()));
        fx.openRaw(A, USER_B.toString()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("direct"))
                .andExpect(jsonPath("$.data.tripId").value(nullValue()));
    }

    // TC-02
    @Test
    void threePeople_sendReadHeartRecallMute() throws Exception {
        UUID g = three();
        UUID m = fx.sent(A, g, text("7h xuất phát nhé"));
        for (String token : List.of(B, C)) {
            fx.conversations(token, "").andExpect(jsonPath("$.data[0].unreadCount").value(1))
                    .andExpect(jsonPath("$.data[0].lastMessage.preview").value("7h xuất phát nhé"))
                    .andExpect(jsonPath("$.data[0].participants[*].accountId", containsInAnyOrder(
                            USER_A.toString(), (token.equals(B) ? c : USER_B).toString())));
            fx.messages(token, g, "").andExpect(jsonPath("$.data.messages[0].text").value("7h xuất phát nhé"))
                    .andExpect(jsonPath("$.data.messages[0].hiddenByBlock").value(false));
        }
        fx.read(B, g, "1").andExpect(jsonPath("$.data.unreadCount").value(0));
        fx.conversations(C, "").andExpect(jsonPath("$.data[0].unreadCount").value(1));
        fx.heart(B, g, m, true).andExpect(status().isOk());
        fx.heart(C, g, m, true).andExpect(jsonPath("$.data.heartCount").value(2));
        fx.messages(C, g, "?since=1").andExpect(jsonPath("$.data.messages[*].id", contains(m.toString())))
                .andExpect(jsonPath("$.data.latestSyncSeq").value(3));
        fx.sent(C, g, text("Ok") + ",\"replyToMessageId\":\"" + m + "\"");
        error(fx.recall(B, g, m), 403, "CHAT_NOT_MESSAGE_AUTHOR");
        fx.recall(A, g, m).andExpect(jsonPath("$.data.recalled").value(true));
        fx.mute(B, g, "true").andExpect(jsonPath("$.data.isMuted").value(true));
        fx.conversations(C, "").andExpect(jsonPath("$.data[0].isMuted").value(false));
    }

    // TC-03, AC 3, AC 4
    @Test
    void joinLater_leave_rejoin_removed() throws Exception {
        people.joined(A, trip, B, USER_B, "viewer");
        UUID g = id(group(A));
        UUID old = fx.sent(A, g, text("Chuyện cũ"));
        UUID member = people.joined(A, trip, C, c, "viewer");
        fx.conversations(C, "").andExpect(jsonPath("$.data[0].unreadCount").value(0))
                .andExpect(jsonPath("$.data[0].lastMessage").value(nullValue()));
        fx.messages(C, g, "").andExpect(jsonPath("$.data.messages", empty()));
        fx.messages(C, g, "?since=0").andExpect(jsonPath("$.data.messages", empty()));
        error(fx.heart(C, g, old, true), 404, "CHAT_MESSAGE_NOT_FOUND");
        error(fx.send(C, g, text("x") + ",\"replyToMessageId\":\"" + old + "\""), 404, "CHAT_REPLY_NOT_FOUND");
        search(C, "chuyen cu").andExpect(jsonPath("$.data.messages", empty()));
        fx.sent(B, g, text("Trả lời") + ",\"replyToMessageId\":\"" + old + "\"");
        fx.messages(C, g, "").andExpect(jsonPath("$.data.messages", hasSize(1)))
                .andExpect(jsonPath("$.data.messages[0].replyTo").value(nullValue()));
        fx.messages(A, g, "").andExpect(jsonPath("$.data.messages[1].replyTo.preview").value("Chuyện cũ"));

        people.leave(C, trip).andExpect(status().is2xxSuccessful());
        error(fx.messages(C, g, ""), 404, "CHAT_CONVERSATION_NOT_FOUND");
        error(fx.send(C, g, text("x")), 404, "CHAT_CONVERSATION_NOT_FOUND");
        fx.conversations(C, "").andExpect(jsonPath("$.data", empty()));
        fx.sent(A, g, text("Lúc vắng"));
        member = people.joined(A, trip, C, c, "viewer");
        fx.messages(C, g, "").andExpect(jsonPath("$.data.messages", empty()));
        fx.sent(A, g, text("Chào lại"));
        fx.conversations(C, "").andExpect(jsonPath("$.data[0].unreadCount").value(1));
        people.remove(A, trip, member).andExpect(status().is2xxSuccessful());
        error(fx.messages(C, g, ""), 404, "CHAT_CONVERSATION_NOT_FOUND");
    }

    // TC-04, AC 5
    @Test
    void blocked_coversBothWays_groupStays() throws Exception {
        UUID g = three();
        UUID shown = fx.sent(A, g, text("Tin của A"));
        UUID secret = fx.sent(B, g, text("Bí mật của B"));
        jdbc.update("DELETE FROM notification");
        fx.posts.block(c, USER_B);
        UUID again = fx.sent(B, g, text("Bí mật nữa") + ",\"replyToMessageId\":\"" + secret + "\"");
        fx.sent(A, g, text("Đáp lại") + ",\"replyToMessageId\":\"" + secret + "\"");
        jdbc.update("DELETE FROM chat_heart");

        String seen = fx.messages(C, g, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages", hasSize(4)))
                .andExpect(jsonPath("$.data.messages[1].hiddenByBlock").value(true))
                .andExpect(jsonPath("$.data.messages[1].text").value(nullValue()))
                .andExpect(jsonPath("$.data.messages[2].id").value(again.toString()))
                .andExpect(jsonPath("$.data.messages[2].replyTo").value(nullValue()))
                .andExpect(jsonPath("$.data.messages[3].replyTo.preview").value("Tin nhắn từ người bạn đã chặn"))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(seen).doesNotContain("Bí mật");
        fx.conversations(C, "").andExpect(jsonPath("$.data[0].unreadCount").value(2))
                .andExpect(jsonPath("$.data[0].lastMessage.preview").value("Đáp lại"));
        search(C, "bi mat").andExpect(jsonPath("$.data.messages", empty()));
        search(A, "bi mat").andExpect(jsonPath("$.data.messages", hasSize(2)))
                .andExpect(jsonPath("$.data.messages[0].conversationTitle").value("Đà Nẵng"));
        error(fx.send(C, g, text("x") + ",\"replyToMessageId\":\"" + secret + "\""), 404, "CHAT_REPLY_NOT_FOUND");
        error(fx.heart(C, g, secret, true), 404, "CHAT_MESSAGE_NOT_FOUND");
        // C chỉ được báo tin của A; A được báo tin của B.
        assertThat(messagesTold(c)).isEqualTo(1);
        assertThat(messagesTold(USER_A)).isEqualTo(1);

        // Chiều ngược lại: B cũng không thấy tin của C.
        fx.sent(C, g, text("C nói riêng"));
        fx.messages(B, g, "?before=6").andExpect(jsonPath("$.data.messages[4].hiddenByBlock").value(true));
        fx.messages(A, g, "?before=6").andExpect(jsonPath("$.data.messages[4].text").value("C nói riêng"));
        fx.messages(A, g, "").andExpect(jsonPath("$.data.messages[0].id").value(shown.toString()));
    }

    @Test
    void replayAfterLeaving_gives404() throws Exception {
        UUID g = three();
        String key = UUID.randomUUID().toString();
        UUID clientId = UUID.randomUUID();
        fx.send(C, g, key, clientId, text("Trước khi rời")).andExpect(status().isCreated());
        people.leave(C, trip).andExpect(status().is2xxSuccessful());
        error(fx.send(C, g, key, clientId, text("Trước khi rời")), 404, "CHAT_CONVERSATION_NOT_FOUND");
    }

    // TC-04
    @Test
    void search_findsGroupByDestination() throws Exception {
        UUID g = three();
        search(B, "da nang").andExpect(jsonPath("$.data.conversations[*].id", contains(g.toString())));
        search(B, "khong co").andExpect(jsonPath("$.data.conversations", empty()));
    }

    // TC-05
    @Test
    void sendPlace_fromItinerary_custom_other() throws Exception {
        UUID g = three();
        error(fx.send(B, g, place(DA_NANG_PLACE)), 422, "CHAT_SHARE_NOT_ALLOWED");
        UUID job = insertJob(jdbc, trip, "succeeded");
        UUID option = insertOption(jdbc, job, 1, "valid", List.of(Act.of(1, DA_NANG_PLACE.toString(), "09:00",
                "10:00")));
        mvc.perform(select(trip, A, UUID.randomUUID().toString(), job, option)).andExpect(status().isCreated());
        UUID own = UUID.randomUUID();
        jdbc.update("INSERT INTO itinerary_custom_place (id, trip_id, destination_id, origin, kind, name, created_at) "
                + "VALUES (?, ?, ?, 'user_manual', 'dining', 'Quán của Lan', now())", own, UUID.fromString(trip),
                UUID.fromString(DA_NANG));

        fx.send(B, g, place(DA_NANG_PLACE)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.place.placeId").value(DA_NANG_PLACE.toString()));
        UUID sent = id(fx.send(B, g, place(own)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.kind").value("place"))
                .andExpect(jsonPath("$.data.place.placeId").value(own.toString()))
                .andExpect(jsonPath("$.data.place.name").value("Quán của Lan"))
                .andExpect(jsonPath("$.data.place.type").value("dining"))
                .andExpect(jsonPath("$.data.place.destinationName").value("Đà Nẵng")));
        fx.conversations(C, "").andExpect(jsonPath("$.data[0].lastMessage.preview").value("Đã gửi Quán của Lan"));
        fx.recall(B, g, sent).andExpect(jsonPath("$.data.place").value(nullValue()));
        error(fx.send(B, g, place(ATTRACTION)), 422, "CHAT_SHARE_NOT_ALLOWED");
        // Nơi tự thêm chỉ gửi được trong nhóm của chuyến đó.
        error(fx.send(B, fx.open(B, USER_A), place(own)), 404, "CHAT_SHARE_ITEM_NOT_FOUND");
    }

    // TC-06
    @Test
    void notificationAndRealtime_reachMembersOnly() throws Exception {
        people.joined(A, trip, B, USER_B, "viewer");
        UUID g = id(group(A));
        BlockingQueue<String> toB = connect(USER_B, B);
        BlockingQueue<String> toC = connect(c, C);
        fx.sent(A, g, text("Chỉ có B"));
        assertThat(JsonPath.<String>read(next(toB, "chat.message.created"), "$.data.message.text"))
                .isEqualTo("Chỉ có B");
        fx.perform(get(ApiPaths.NOTIFICATION_NOTIFICATIONS), B)
                .andExpect(jsonPath("$.data[0].type").value("chat.message.received"))
                .andExpect(jsonPath("$.data[0].target.conversationId").value(g.toString()))
                .andExpect(jsonPath("$.data[0].target.available").value(true))
                .andExpect(jsonPath("$.data[0].target.accountId").value(nullValue()));
        assertThat(messagesTold(c)).isZero();
        assertThat(messagesTold(USER_A)).isZero();

        people.joined(A, trip, C, c, "viewer");
        assertThat(JsonPath.<String>read(next(toC, "chat.conversation.changed"), "$.data.reason")).isEqualTo("joined");
        fx.posts.block(c, USER_A);
        fx.sent(A, g, text("Chữ bị che"));
        String covered = next(toC, "chat.message.created");
        assertThat(JsonPath.<Boolean>read(covered, "$.data.message.hiddenByBlock")).isTrue();
        assertThat(covered).doesNotContain("Chữ bị che");
        next(toB, "chat.message.created");

        people.leave(C, trip).andExpect(status().is2xxSuccessful());
        assertThat(JsonPath.<String>read(next(toC, "chat.conversation.changed"), "$.data.reason")).isEqualTo("left");
        fx.sent(A, g, text("Sau khi C rời"));
        next(toB, "chat.message.created");
        assertThat(toC.poll(300, TimeUnit.MILLISECONDS)).isNull();
    }

    // TC-07
    @Test
    void deleteAccount_keepsText_deleteTrip_dropsGroup() throws Exception {
        UUID g = three();
        fx.sent(C, g, text("Tin của người đi"));
        UUID photo = fx.posts.photo(USER_B, "chat_image", "ready", null);
        fx.sent(B, g, "\"mediaId\":\"" + photo + "\"");
        jdbc.update("DELETE FROM account WHERE id = ?", c);
        fx.messages(A, g, "").andExpect(jsonPath("$.data.messages[0].text").value("Tin của người đi"))
                .andExpect(jsonPath("$.data.messages[0].sender").value(nullValue()));
        fx.conversations(A, "").andExpect(jsonPath("$.data[0].participants", hasSize(1)));

        fx.perform(delete(ApiPaths.TRIP_TRIP_BY_ID.replace("{tripId}", trip)), A).andExpect(status().is2xxSuccessful());
        assertThat(fx.posts.count("SELECT count(*) FROM chat_conversation")).isZero();
        assertThat(fx.posts.count("SELECT count(*) FROM chat_message")).isZero();
        assertThat(fx.posts.count("SELECT count(*) FROM media WHERE id = ?", photo)).isEqualTo(1);
        error(fx.messages(B, g, ""), 404, "CHAT_CONVERSATION_NOT_FOUND");
    }

    // §6: người vào đúng lúc có tin đang gửi vẫn có mốc nhất quán
    @Test
    void joinWhileSending_markMatchesHistory() throws Exception {
        people.joined(A, trip, B, USER_B, "viewer");
        UUID g = id(group(A));
        String invitation = read(people.invite(A, trip, c, "viewer"), "$.data.id");
        together(List.of(() -> people.accept(C, invitation).andReturn(),
                () -> fx.send(A, g, text("a1")).andReturn(), () -> fx.send(B, g, text("b1")).andReturn()));
        Long mark = jdbc.queryForObject("SELECT joined_seq FROM chat_member WHERE conversation_id = ? AND account_id = ?",
                Long.class, g, c);
        fx.messages(C, g, "").andExpect(jsonPath("$.data.messages", hasSize((int) (2 - mark))));
        fx.conversations(C, "").andExpect(jsonPath("$.data[0].unreadCount").value((int) (2 - mark)));
    }

    private ResultActions search(String token, String q) throws Exception {
        return fx.perform(get(ApiPaths.CHAT_SEARCH).param("q", q), token);
    }

    private static String place(UUID id) {
        return "\"placeId\":\"" + id + "\"";
    }

    private int messagesTold(UUID who) {
        Integer n = jdbc.queryForObject("SELECT COALESCE(sum(message_count), 0) FROM notification WHERE recipient_id = ? "
                + "AND type = 'chat.message.received'", Integer.class, who);
        return n == null ? 0 : n;
    }

    private BlockingQueue<String> connect(UUID account, String token) throws Exception {
        BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        connections.add(sessions.open(new RealtimeTickets.Grant(account, UUID.randomUUID(), token),
                new RealtimeConnection.Socket() {
                    @Override
                    public void send(String frame) {
                        frames.add(frame);
                    }

                    @Override
                    public void close(int code) {
                        frames.add("{\"type\":\"close-" + code + "\"}");
                    }
                }));
        next(frames, "hello");
        return frames;
    }

    private static String next(BlockingQueue<String> frames, String type) throws InterruptedException {
        String frame = frames.poll(10, TimeUnit.SECONDS);
        assertThat(frame).as("frame " + type).isNotNull();
        assertThat(JsonPath.<String>read(frame, "$.type")).isEqualTo(type);
        return frame;
    }
}
