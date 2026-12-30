package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Những gì người dùng gắn vào một hoạt động ({@code itinerary-api.md} §2.9, CR-022); {@code null} là chưa có. Ghi chú có thể
 * chứa thông tin cá nhân nên không in ở {@link #toString()}.
 *
 * @param note      ghi chú đã qua {@link #cleanNote}
 * @param budgetVnd tiền dự kiến của cả nhóm
 * @param backupPlaceId nơi dự phòng, kiểm ở người gọi vì cần dữ liệu địa điểm
 */
public record ActivityExtras(String note, Long budgetVnd, UUID backupPlaceId) {

    public static final ActivityExtras NONE = new ActivityExtras(null, null, null);

    private static final int MAX_NOTE = 500;
    private static final long MAX_BUDGET = 10_000_000_000L;

    public ActivityExtras(String note, Long budgetVnd) {
        this(note, budgetVnd, null);
    }

    public boolean isEmpty() {
        return equals(NONE);
    }

    public ActivityExtras withNote(String value) {
        return new ActivityExtras(value, budgetVnd, backupPlaceId);
    }

    public ActivityExtras withBudgetVnd(Long value) {
        return new ActivityExtras(note, value, backupPlaceId);
    }

    public ActivityExtras withBackupPlaceId(UUID value) {
        return new ActivityExtras(note, budgetVnd, value);
    }

    /**
     * Bỏ ký tự PostgreSQL không lưu được (ký tự rỗng, nửa cặp thay thế) rồi bỏ khoảng trắng hai đầu, kể cả khoảng trắng không
     * ngắt; giữ xuống dòng. Không còn gì ⇒ {@code null}.
     */
    public static String cleanNote(String raw) {
        if (raw == null) {
            return null;
        }
        int[] kept = raw.codePoints().filter(c -> c != 0
                && (c < Character.MIN_SURROGATE || c > Character.MAX_SURROGATE)).toArray();
        int from = 0;
        int to = kept.length;
        while (from < to && isSpace(kept[from])) {
            from++;
        }
        while (to > from && isSpace(kept[to - 1])) {
            to--;
        }
        return from == to ? null : new String(kept, from, to - from);
    }

    /** Lỗi của từng giá trị; độ dài đếm theo mã Unicode như {@code varchar(n)}. {@code at} là tiền tố của {@code field}. */
    public List<FieldErrorItem> errors(String at) {
        List<FieldErrorItem> out = new ArrayList<>();
        if (note != null && note.codePointCount(0, note.length()) > MAX_NOTE) {
            out.add(error(at + "note", ErrorCode.ITINERARY_NOTE_TOO_LONG));
        }
        if (budgetVnd != null && (budgetVnd < 1 || budgetVnd > MAX_BUDGET)) {
            out.add(error(at + "budgetVnd", ErrorCode.ITINERARY_BUDGET_OUT_OF_RANGE));
        }
        return out;
    }

    private static boolean isSpace(int c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    private static FieldErrorItem error(String field, ErrorCode code) {
        return new FieldErrorItem(field, code.name(), code.messageVi());
    }

    @Override
    public String toString() {
        return "ActivityExtras[hasNote=" + (note != null) + ", hasBudget=" + (budgetVnd != null)
                + ", backupPlaceId=" + backupPlaceId + "]";
    }
}
