package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.TravelProfile;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.domain.TravelStyle;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** TASK-004 · AC-BE-07.4, 07.5 · bộ kiểm là hàm thuần (rule 03 luật 2). */
class TravelProfileValidatorTest {

    @Test
    void allNull_isValidEmptyProfile() {
        TravelProfile p = valid(null, null, null, null, null);
        assertThat(p.age()).isNull();
        assertThat(p.interests()).isNull();
        assertThat(p.travelStyle()).isNull();
        assertThat(p.usualBudgetVnd()).isNull();
        assertThat(p.preferredTransport()).isNull();
    }

    @Test
    void fullValidProfile_isParsed() {
        TravelProfile p = valid(29, List.of("food", "beach"), "balanced", 8_000_000L, "motorbike");
        assertThat(p.age()).isEqualTo(29);
        assertThat(p.interests()).containsExactly(Interest.FOOD, Interest.BEACH);
        assertThat(p.travelStyle()).isEqualTo(TravelStyle.BALANCED);
        assertThat(p.usualBudgetVnd()).isEqualTo(8_000_000L);
        assertThat(p.preferredTransport()).isEqualTo(TransportMode.MOTORBIKE);
    }

    @Test
    void budgetZeroOrNegative_isNotPositive() {
        assertThat(errors(null, null, null, 0L, null))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("usualBudgetVnd", "ACCOUNT_PROFILE_BUDGET_NOT_POSITIVE"));
        assertThat(errors(null, null, null, -1L, null)).hasSize(1);
        valid(null, null, null, 1L, null);
    }

    @Test
    void emptyInterests_isListEmpty() {
        assertThat(errors(null, List.of(), null, null, null))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("interests", "ACCOUNT_PROFILE_LIST_EMPTY"));
    }

    @Test
    void unknownInterest_reportsIndexedPath() {
        assertThat(errors(null, Arrays.asList("food", "skiing", null), null, null, null))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(
                        tuple("interests[1]", "ACCOUNT_PROFILE_ENUM_INVALID"),
                        tuple("interests[2]", "ACCOUNT_PROFILE_ENUM_INVALID"));
    }

    @Test
    void unknownStyleOrTransport_isEnumInvalid() {
        assertThat(errors(null, null, "luxury", null, "boat"))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(
                        tuple("travelStyle", "ACCOUNT_PROFILE_ENUM_INVALID"),
                        tuple("preferredTransport", "ACCOUNT_PROFILE_ENUM_INVALID"));
        // So khớp đúng chữ, không đoán: "BALANCED" không phải "balanced".
        assertThat(errors(null, null, "BALANCED", null, null)).hasSize(1);
    }

    @Test
    void ageBoundaries_followCqAc05Path1() {
        assertThat(errors(17, null, null, null, null))
                .extracting(FieldErrorItem::field, FieldErrorItem::code)
                .containsExactly(tuple("age", "ACCOUNT_PROFILE_AGE_OUT_OF_RANGE"));
        assertThat(errors(121, null, null, null, null)).hasSize(1);
        valid(18, null, null, null, null);
        valid(120, null, null, null, null);
    }

    @Test
    void manyInvalidFields_areAllReportedAtOnce() {
        assertThat(errors(5, List.of(), "x", 0L, "y"))
                .extracting(FieldErrorItem::field)
                .containsExactly("age", "interests", "travelStyle", "usualBudgetVnd", "preferredTransport");
    }

    @Test
    void fieldErrors_carryContractMessages() {
        assertThat(errors(null, null, null, 0L, null).get(0).messageVi()).isEqualTo("Ngân sách phải lớn hơn 0.");
    }

    @Test
    void duplicateInterests_areDroppedKeepingFirstOrder() {
        TravelProfile p = valid(null, List.of("beach", "food", "beach", "food"), null, null, null);
        assertThat(p.interests()).containsExactly(Interest.BEACH, Interest.FOOD);
    }

    @Test
    void allEightInterests_areAccepted() {
        List<String> all = Arrays.stream(Interest.values()).map(Interest::value).toList();
        assertThat(valid(null, all, null, null, null).interests()).hasSize(8);
    }

    private static TravelProfile valid(Integer age, List<String> interests, String style, Long budget, String mode) {
        TravelProfileValidator.Result r = TravelProfileValidator.validate(age, interests, style, budget, mode);
        assertThat(r).isInstanceOf(TravelProfileValidator.Valid.class);
        return ((TravelProfileValidator.Valid) r).profile();
    }

    private static List<FieldErrorItem> errors(Integer age, List<String> interests, String style, Long budget,
                                               String mode) {
        TravelProfileValidator.Result r = TravelProfileValidator.validate(age, interests, style, budget, mode);
        assertThat(r).isInstanceOf(TravelProfileValidator.Invalid.class);
        return ((TravelProfileValidator.Invalid) r).fieldErrors();
    }
}
