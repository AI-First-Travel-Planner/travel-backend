package com.aitravelplanner.assistant.application;

import com.aitravelplanner.assistant.domain.TripDraft;
import com.aitravelplanner.integrations.ai.AssistantModel;
import com.aitravelplanner.integrations.ai.AssistantModel.Intent;
import com.aitravelplanner.integrations.ai.AssistantModel.Outcome;
import com.aitravelplanner.integrations.ai.AssistantModel.Plan;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-205 §10 TC-06, TC-07: từ điều AI đọc được tới câu trả lời của cuộc hỏi chung. */
class TripPlanningTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 31);
    static final UUID HUE = UUID.randomUUID();

    static Plan plan(Intent intent, List<String> stops, Integer days, Long budget) {
        return new Plan(intent, stops, false, null, null, days, budget, null, null, null, List.of(), null, null);
    }

    static ReplyContent judge(TripDraft known, Outcome outcome, String text, Plan plan) {
        return ReplyJudge.judge(new AssistantModel.Reply(outcome, text, List.of(), List.of(), plan), null, Map.of(),
                TODAY.atTime(9, 0), new TripPlanning(known, Map.of(HUE, "Huế"), TODAY));
    }

    @Test
    void tc06_planning_dropsModelQuestions_asksOne() {
        ReplyContent c = judge(null, Outcome.ANSWER, "Huế 3 ngày nghe vui đó! Bạn đi mấy người? Ngân sách bao nhiêu?",
                plan(Intent.PLAN, List.of("huế"), 3, null));
        assertThat(c.text()).isEqualTo("Huế 3 ngày nghe vui đó! Bạn định đi 3 ngày từ ngày nào?");
        assertThat(c.tripDraft().destinations()).containsExactly(new TripDraft.Stop(HUE, "Huế"));
    }

    @Test
    void tc06_nameOutsideCatalog_isUnknownDestination() {
        ReplyContent c = judge(null, Outcome.ANSWER, "Đi thôi!", plan(Intent.PLAN, List.of("Paris"), 3, null));
        assertThat(c.text()).startsWith("Mình chưa lên lịch được ở nơi đó.").contains("Huế");
        assertThat(c.tripDraft().destinations()).isEmpty();
        assertThat(c.tripDraft().dayCount()).isEqualTo(3);
    }

    @Test
    void tc07_generalQuestion_noDraft_evenWhilePlanning() {
        assertThat(judge(null, Outcome.ANSWER, "Chào bạn! Bạn muốn đi đâu?", plan(Intent.NONE, List.of(), null, null)))
                .satisfies(c -> assertThat(c.text()).isEqualTo("Chào bạn! Bạn muốn đi đâu?"))
                .satisfies(c -> assertThat(c.tripDraft()).isNull());
        TripDraft known = judge(null, Outcome.ANSWER, "", plan(Intent.PLAN, List.of("Huế"), 3, null)).tripDraft();
        assertThat(judge(known, Outcome.ANSWER, "Huế mưa nhiều vào tháng 10.", plan(Intent.NONE, List.of(), null,
                null)).tripDraft()).isNull();
        assertThat(judge(known, Outcome.ANSWER, "Ok bạn.", plan(Intent.NONE, List.of(), null, 5_000_000L))
                .tripDraft().budgetVnd()).isEqualTo(5_000_000L);
    }

    @Test
    void tc06_budgetNotSentToAi() {
        TripDraft known = judge(null, Outcome.ANSWER, "", plan(Intent.PLAN, List.of("Huế"), 3, 5_000_000L)).tripDraft();
        AssistantModel.Draft sent = new TripPlanning(known, Map.of(HUE, "Huế"), TODAY).input();
        assertThat(sent.known().destinations()).containsExactly("Huế");
        assertThat(sent.known().budgetVnd()).isNull();
    }

    @Test
    void tc07_cancel_closesDraft_onlyWhenPlanning() {
        TripDraft known = judge(null, Outcome.ANSWER, "", plan(Intent.PLAN, List.of("Huế"), 3, null)).tripDraft();
        ReplyContent c = judge(known, Outcome.ANSWER, "", plan(Intent.CANCEL, List.of(), null, null));
        assertThat(c.tripDraft().isActive()).isFalse();
        assertThat(c.text()).isNotBlank();
        assertThat(judge(null, Outcome.ANSWER, "Ừ.", plan(Intent.CANCEL, List.of(), null, null)).tripDraft()).isNull();
    }

    @Test
    void tc07_unsupported_staysUnsupported() {
        assertThat(judge(null, Outcome.UNSUPPORTED, "", plan(Intent.NONE, List.of(), null, null)).reason()).isNotNull();
    }
}
