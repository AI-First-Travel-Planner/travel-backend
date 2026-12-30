package com.aitravelplanner.itinerary.domain;

import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Kiểm và tính thay đổi của một lần lưu sửa tay lịch trình ({@code itinerary-api.md} §2.8, TASK-025) — hàm thuần.
 * Request là danh sách đầy đủ hoạt động của mọi ngày: hoạt động vắng mặt bị xoá. Mọi lỗi được gom lại; có lỗi thì
 * không có thay đổi nào.
 */
public final class ActivityEdits {

    /** {@code HH:mm}, 00:00 → 23:59, đúng hai chữ số mỗi phần. */
    private static final Pattern HH_MM = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private static final Pattern YYYY_MM_DD = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private ActivityEdits() {
    }

    /** Hoạt động đang lưu. */
    public record Current(UUID id, LocalDate date, UUID placeId, LocalTime start, LocalTime end, boolean pinned,
                          boolean manuallyEdited) {
    }

    /** Một ngày của request; {@code date} giữ dạng chuỗi để báo đúng mã lỗi. */
    public record InDay(String date, List<InActivity> activities) {
    }

    /**
     * Một hoạt động của request; {@code id = null} ⇒ hoạt động mới; {@code isPinned = null} ⇒ giữ giá trị cũ;
     * {@code isManuallyEdited = null} ⇒ tự tính, khác {@code null} ⇒ lấy đúng giá trị đó. Hoạt động mới bỏ qua cờ này.
     * {@code extras} chỉ đọc khi {@code id = null} (hoàn tác xoá); hoạt động có sẵn luôn giữ giá trị đang lưu (TASK-189).
     */
    public record InActivity(UUID id, UUID placeId, String startTime, String endTime, Boolean isPinned,
                             Boolean isManuallyEdited, ActivityExtras extras) {

        public InActivity(UUID id, UUID placeId, String startTime, String endTime, Boolean isPinned,
                          Boolean isManuallyEdited) {
            this(id, placeId, startTime, endTime, isPinned, isManuallyEdited, ActivityExtras.NONE);
        }
    }

    public sealed interface Result permits Invalid, Plan {
    }

    public record Invalid(List<FieldErrorItem> fieldErrors) implements Result {
    }

    /** Hoạt động có sẵn sau khi sửa (chỉ những hoạt động có thay đổi). */
    public record Update(UUID id, LocalDate date, UUID placeId, LocalTime start, LocalTime end, boolean pinned,
                         boolean manuallyEdited) {
    }

    /** Hoạt động mới; luôn là sửa tay. */
    public record Create(LocalDate date, UUID placeId, LocalTime start, LocalTime end, boolean pinned,
                         ActivityExtras extras) {

        public Create(LocalDate date, UUID placeId, LocalTime start, LocalTime end, boolean pinned) {
            this(date, placeId, start, end, pinned, ActivityExtras.NONE);
        }
    }

    /**
     * @param introducedPlaceIds địa điểm vừa đưa vào lịch: của hoạt động mới và hoạt động có sẵn đổi địa điểm (TASK-026
     *                           dùng để bỏ khỏi "gợi ý chưa xếp giờ")
     */
    public record Plan(List<Update> updates, List<Create> creates, Set<UUID> deletes,
                       Set<UUID> introducedPlaceIds) implements Result {
    }

    /**
     * @param current         hoạt động đang lưu của lịch trình
     * @param itineraryDates  tập ngày của lịch trình
     * @param allowedPlaceIds địa điểm được phép cho hoạt động mới hoặc đổi địa điểm: dữ liệu điểm đến hiện tại của chuyến
     *                        đi (FR-T025-3) và "gợi ý chưa xếp giờ" của lịch trình (FR-T026-1)
     * @param allowedBackupIds nơi được nhận làm dự phòng của hoạt động mới (hoàn tác xoá, TASK-191)
     * @param days            request
     */
    public static Result evaluate(List<Current> current, List<LocalDate> itineraryDates, Set<UUID> allowedPlaceIds,
                                  Set<UUID> allowedBackupIds, List<InDay> days) {
        Map<UUID, Current> byId = new HashMap<>();
        current.forEach(c -> byId.put(c.id(), c));
        List<FieldErrorItem> errors = new ArrayList<>();

        List<LocalDate> dates = parseDates(days);
        if (dates == null || dates.size() != new HashSet<>(dates).size()
                || !new HashSet<>(dates).equals(new HashSet<>(itineraryDates))) {
            errors.add(error("days", ErrorCode.ITINERARY_DAYS_MISMATCH));
        }

        Set<UUID> seen = new LinkedHashSet<>();
        List<Update> updates = new ArrayList<>();
        List<Create> creates = new ArrayList<>();
        Set<UUID> introduced = new LinkedHashSet<>();
        for (int d = 0; d < days.size(); d++) {
            InDay day = days.get(d);
            LocalDate date = dates == null ? null : dates.get(d);
            for (int i = 0; i < day.activities().size(); i++) {
                InActivity in = day.activities().get(i);
                String at = "days[" + d + "].activities[" + i + "].";
                Current old = null;
                if (in.id() != null) {
                    old = byId.get(in.id());
                    if (old == null) {
                        errors.add(error(at + "id", ErrorCode.ITINERARY_ACTIVITY_NOT_FOUND));
                        continue;
                    }
                    if (!seen.add(in.id())) {
                        errors.add(error(at + "id", ErrorCode.ITINERARY_ACTIVITY_DUPLICATED));
                        continue;
                    }
                }
                LocalTime start = time(in.startTime(), at + "startTime", errors);
                LocalTime end = time(in.endTime(), at + "endTime", errors);
                if (start != null && end != null && !start.isBefore(end)) {
                    // ⏳ CQ-IT-02: bằng nhau cũng chặn (CHECK end_time > start_time, TASK-025 §6)
                    errors.add(error(at + "startTime", ErrorCode.ITINERARY_ACTIVITY_TIME_INVALID));
                }
                boolean placeChanged = old == null || !old.placeId().equals(in.placeId());
                if (placeChanged && (in.placeId() == null || !allowedPlaceIds.contains(in.placeId()))) {
                    errors.add(error(at + "placeId", ErrorCode.ITINERARY_PLACE_NOT_ALLOWED));
                }
                if (old == null) {
                    errors.addAll(in.extras().errors(at));
                    UUID backup = in.extras().backupPlaceId();
                    if (backup != null && (backup.equals(in.placeId()) || !allowedBackupIds.contains(backup))) {
                        errors.add(error(at + "backupPlaceId", ErrorCode.ITINERARY_BACKUP_NOT_ALLOWED));
                    }
                }
                if (!errors.isEmpty() || date == null) {
                    continue;
                }
                if (placeChanged) {
                    introduced.add(in.placeId());
                }
                if (old == null) {
                    creates.add(new Create(date, in.placeId(), start, end, Boolean.TRUE.equals(in.isPinned()),
                            in.extras()));
                    continue;
                }
                boolean edited = !old.date().equals(date) || placeChanged || !old.start().equals(start)
                        || !old.end().equals(end);
                boolean pinned = in.isPinned() == null ? old.pinned() : in.isPinned();
                boolean manuallyEdited = in.isManuallyEdited() == null ? old.manuallyEdited() || edited
                        : in.isManuallyEdited();
                if (edited || pinned != old.pinned() || manuallyEdited != old.manuallyEdited()) {
                    updates.add(new Update(old.id(), date, in.placeId(), start, end, pinned, manuallyEdited));
                }
            }
        }
        if (!errors.isEmpty()) {
            return new Invalid(List.copyOf(errors));
        }
        Set<UUID> deletes = new LinkedHashSet<>();
        current.stream().map(Current::id).filter(id -> !seen.contains(id)).forEach(deletes::add);
        return new Plan(List.copyOf(updates), List.copyOf(creates), Set.copyOf(deletes), Set.copyOf(introduced));
    }

    /** Không có nơi dự phòng nào được nhận. */
    public static Result evaluate(List<Current> current, List<LocalDate> itineraryDates, Set<UUID> allowedPlaceIds,
                                  List<InDay> days) {
        return evaluate(current, itineraryDates, allowedPlaceIds, Set.of(), days);
    }

    /** {@code null} khi có ngày sai định dạng. */
    private static List<LocalDate> parseDates(List<InDay> days) {
        List<LocalDate> out = new ArrayList<>();
        for (InDay day : days) {
            if (day.date() == null || !YYYY_MM_DD.matcher(day.date()).matches()) {
                return null;
            }
            try {
                out.add(LocalDate.parse(day.date()));
            } catch (DateTimeParseException e) {
                return null;
            }
        }
        return out;
    }

    private static LocalTime time(String value, String field, List<FieldErrorItem> errors) {
        if (value == null || !HH_MM.matcher(value).matches()) {
            errors.add(error(field, ErrorCode.ITINERARY_TIME_FORMAT_INVALID));
            return null;
        }
        return LocalTime.parse(value);
    }

    private static FieldErrorItem error(String field, ErrorCode code) {
        return new FieldErrorItem(field, code.name(), Objects.requireNonNull(code.messageVi()));
    }
}
