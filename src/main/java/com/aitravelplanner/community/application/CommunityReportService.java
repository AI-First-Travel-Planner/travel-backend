package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.community.domain.ReportReason;
import com.aitravelplanner.community.domain.ReportTargetType;
import com.aitravelplanner.community.persistence.CommunityReportRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Báo cáo vào hàng chờ quản trị (FR-BE-50, R-12.2, TASK-049). Cùng người, cùng đối tượng ⇒ một báo cáo; song song thì
 * {@code UNIQUE} quyết, request thua đọc lại. Không trả {@code reporter_id} ra ngoài. Log chỉ id.
 */
@Service
public class CommunityReportService {

    private final Map<ReportTargetType, ReportTarget> targets = new EnumMap<>(ReportTargetType.class);
    private final CommunityReportRepository reports;
    private final TransactionTemplate tx;

    public CommunityReportService(List<ReportTarget> targets, CommunityReportRepository reports,
                                  TransactionTemplate tx) {
        targets.forEach(t -> this.targets.put(t.type(), t));
        this.reports = reports;
        this.tx = tx;
    }

    public Result report(AccountRef caller, String rawType, String rawTargetId, String rawReason) {
        List<FieldErrorItem> errors = new ArrayList<>();
        Optional<ReportTargetType> type = ReportTargetType.parse(rawType);
        if (type.isEmpty()) {
            errors.add(fieldError("targetType"));
        }
        UUID targetId = parseUuid(rawTargetId);
        if (targetId == null) {
            errors.add(fieldError("targetId"));
        }
        Optional<ReportReason> reason = ReportReason.parse(rawReason);
        if (reason.isEmpty()) {
            errors.add(fieldError("reason"));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        ReportTarget resolver = targets.get(type.get());
        try {
            return tx.execute(s -> {
            UUID owner = Optional.ofNullable(resolver).flatMap(r -> r.ownerOf(targetId, caller.id()))
                    .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_REPORT_TARGET_NOT_FOUND));
            if (owner.equals(caller.id())) {
                throw new ApiException(ErrorCode.COMMUNITY_REPORT_SELF);
            }
            boolean created = reports.insertIfAbsent(UuidV7.next(), caller.id(), type.get(), targetId, owner,
                    reason.get(), Instant.now().truncatedTo(ChronoUnit.MILLIS));
            CommunityReportRepository.Saved saved = reports.find(caller.id(), type.get(), targetId).orElseThrow();
            return new Result(saved.id(), saved.createdAt(), created);
            });
        } catch (DataIntegrityViolationException targetAccountDeletedMeanwhile) {
            // Người bị báo xoá tài khoản giữa lúc kiểm và lúc ghi: khoá ngoại chặn, coi như không có.
            throw new ApiException(ErrorCode.COMMUNITY_REPORT_TARGET_NOT_FOUND);
        }
    }

    private static UUID parseUuid(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            UUID id = UUID.fromString(raw);
            return id.toString().equalsIgnoreCase(raw) ? id : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    public record Result(UUID reportId, Instant createdAt, boolean created) {
    }
}
