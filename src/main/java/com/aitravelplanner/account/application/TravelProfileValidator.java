package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.TravelProfile;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.common.domain.TravelStyle;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Bộ kiểm hồ sơ du lịch — hàm thuần, không I/O (rule 03 luật 2). Trả về mọi lỗi trường cùng lúc
 * để App báo tại từng trường (AC-F01.3, {@code account-api.md} §3.4).
 */
public final class TravelProfileValidator {

    /** ⏳ CQ-AC-05 đường 1: đối tượng 18+ (F-GD1-39). Đường 2 chỉ chặn số âm. */
    static final int MIN_AGE = 18;
    static final int MAX_AGE = 120;
    static final int MAX_INTERESTS = Interest.values().length;

    public sealed interface Result permits Valid, Invalid {
    }

    public record Valid(TravelProfile profile) implements Result {
    }

    public record Invalid(List<FieldErrorItem> fieldErrors) implements Result {
    }

    private TravelProfileValidator() {
    }

    public static Result validate(Integer age, List<String> interests, String travelStyle, Long usualBudgetVnd,
                                  String preferredTransport) {
        List<FieldErrorItem> errors = new ArrayList<>();

        if (age != null && (age < MIN_AGE || age > MAX_AGE)) {
            errors.add(error("age", ErrorCode.ACCOUNT_PROFILE_AGE_OUT_OF_RANGE));
        }

        List<Interest> parsedInterests = parseInterests(interests, errors);

        TravelStyle style = null;
        if (travelStyle != null) {
            Optional<TravelStyle> parsed = TravelStyle.parse(travelStyle);
            if (parsed.isEmpty()) {
                errors.add(error("travelStyle", ErrorCode.ACCOUNT_PROFILE_ENUM_INVALID));
            } else {
                style = parsed.get();
            }
        }

        if (usualBudgetVnd != null && usualBudgetVnd <= 0) {
            errors.add(error("usualBudgetVnd", ErrorCode.ACCOUNT_PROFILE_BUDGET_NOT_POSITIVE));
        }

        TransportMode transport = null;
        if (preferredTransport != null) {
            Optional<TransportMode> parsed = TransportMode.parse(preferredTransport);
            if (parsed.isEmpty()) {
                errors.add(error("preferredTransport", ErrorCode.ACCOUNT_PROFILE_ENUM_INVALID));
            } else {
                transport = parsed.get();
            }
        }

        if (!errors.isEmpty()) {
            return new Invalid(List.copyOf(errors));
        }
        return new Valid(new TravelProfile(age, parsedInterests, style, usualBudgetVnd, transport, null));
    }

    /** {@code null} ⇒ trống. {@code []} ⇒ LIST_EMPTY. Phần tử lạ ⇒ ENUM_INVALID tại {@code interests[i]}. Trùng ⇒ bỏ. */
    private static List<Interest> parseInterests(List<String> interests, List<FieldErrorItem> errors) {
        if (interests == null) {
            return null;
        }
        if (interests.isEmpty()) {
            errors.add(error("interests", ErrorCode.ACCOUNT_PROFILE_LIST_EMPTY));
            return null;
        }
        Set<Interest> unique = new LinkedHashSet<>();
        boolean invalid = false;
        for (int i = 0; i < interests.size(); i++) {
            Optional<Interest> parsed = Interest.parse(interests.get(i));
            if (parsed.isEmpty()) {
                errors.add(error("interests[" + i + "]", ErrorCode.ACCOUNT_PROFILE_ENUM_INVALID));
                invalid = true;
            } else {
                unique.add(parsed.get());
            }
        }
        // Sau khi bỏ trùng, chỉ còn tối đa MAX_INTERESTS giá trị hợp lệ ⇒ giới hạn 1–8 luôn thoả khi không lỗi.
        return invalid ? null : List.copyOf(unique);
    }

    private static FieldErrorItem error(String field, ErrorCode code) {
        return new FieldErrorItem(field, code.name(), code.messageVi());
    }
}
