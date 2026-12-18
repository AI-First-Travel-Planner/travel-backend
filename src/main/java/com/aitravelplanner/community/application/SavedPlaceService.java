package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.persistence.SavedPlaceRepository;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Lưu, bỏ lưu địa điểm ({@code community-api.md} v0.1.2 §2.10, TASK-061). Log chỉ id, không log ghi chú. */
@Service
public class SavedPlaceService {

    private static final Logger log = LoggerFactory.getLogger(SavedPlaceService.class);
    private static final int NOTE_MAX = 200;
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private final PlaceService places;
    private final SavedPlaceRepository saved;
    private final TransactionTemplate tx;

    public SavedPlaceService(PlaceService places, SavedPlaceRepository saved, TransactionTemplate tx) {
        this.places = places;
        this.saved = saved;
        this.tx = tx;
    }

    /**
     * FR-T061-1: nơi đang dùng, không ⇒ {@code 404 COMMUNITY_PLACE_NOT_FOUND}; {@code note} cắt khoảng trắng, ≤ 200
     * ký tự, rỗng hoặc vắng ⇒ {@code null}. Lưu lại ⇒ thay ghi chú, giữ {@code savedAt}.
     */
    public SavedPlace save(AccountRef viewer, String rawPlaceId, String rawNote) {
        UUID placeId = parse(rawPlaceId);
        String note = note(rawNote);
        Place place = places.activePlace(placeId)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND));
        SavedPlaceRepository.Row row;
        try {
            row = tx.execute(s -> saved.upsert(viewer.id(), placeId, note,
                    Instant.now().truncatedTo(ChronoUnit.MILLIS)));
        } catch (DataIntegrityViolationException e) {
            if (!(e.getMostSpecificCause() instanceof SQLException sql)
                    || !FOREIGN_KEY_VIOLATION.equals(sql.getSQLState())) {
                throw e;
            }
            // Nơi có trong nguồn địa điểm nhưng chưa nạp vào bảng place (chạy mock).
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
        log.info("place saved placeId={}", placeId);
        return new SavedPlace(place, row.note(), row.savedAt());
    }

    /** FR-T061-2: luôn {@code isSaved = false}; chưa lưu và nơi không có ⇒ {@code 404}. */
    public void unsave(AccountRef viewer, String rawPlaceId) {
        UUID placeId = parse(rawPlaceId);
        boolean removed = Boolean.TRUE.equals(tx.execute(s -> saved.delete(viewer.id(), placeId)));
        if (!removed && places.activePlace(placeId).isEmpty()) {
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
    }

    private static String note(String raw) {
        if (raw == null) {
            return null;
        }
        String note = raw.strip();
        if (note.isEmpty()) {
            return null;
        }
        if (note.codePointCount(0, note.length()) > NOTE_MAX || note.indexOf('\u0000') >= 0) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                    List.of(new FieldErrorItem("note", ErrorCode.COMMON_VALIDATION_FAILED.name(),
                            ErrorCode.COMMON_VALIDATION_FAILED.messageVi()))));
        }
        return note;
    }

    private static UUID parse(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            throw new ApiException(ErrorCode.COMMUNITY_PLACE_NOT_FOUND);
        }
    }

    public record SavedPlace(Place place, String note, Instant savedAt) {
    }
}
