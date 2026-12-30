package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.persistence.AssistantRepository.Message;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-206 TC-05: AI chỉ đọc phần trò chuyện liền mạch, không đọc tin từ lần nhắn trước đó quá 2 giờ. */
class CurrentSessionTest {

    static List<Long> kept(int... minutes) {
        List<Message> all = IntStream.range(0, minutes.length).mapToObj(i -> new Message(UUID.randomUUID(), null, i,
                "user", "completed", null, "a", null, null, null, Instant.EPOCH.plusSeconds(60L * minutes[i]), null))
                .toList();
        return ReplyRunner.currentSession(all).stream().map(Message::seq).toList();
    }

    @Test
    void cutsAtLatestLongGap() {
        assertThat(kept(0, 1, 200, 201)).containsExactly(2L, 3L);
        assertThat(kept(0, 200, 201, 500)).containsExactly(3L);
        assertThat(kept(0, 120, 240)).containsExactly(0L, 1L, 2L);
        assertThat(kept(5)).containsExactly(0L);
    }
}
