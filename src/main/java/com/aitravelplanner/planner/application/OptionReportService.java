package com.aitravelplanner.planner.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.planner.domain.PlanJob;
import com.aitravelplanner.planner.persistence.PlanOptionEntity;
import com.aitravelplanner.planner.persistence.PlanOptionReportEntity;
import com.aitravelplanner.planner.persistence.PlanOptionReportRepository;
import com.aitravelplanner.planner.persistence.PlanOptionRepository;
import com.aitravelplanner.trip.application.TripService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Báo phương án không phù hợp ({@code itinerary-api.md} v0.4 §2.5; TASK-019 FR-T019-1 → 5). Lưu kèm chuyến đi, job và
 * bản chụp phương án lúc báo; không đổi phương án, job hay lịch trình. Lý do không vào log, không gửi AI.
 */
@Service
public class OptionReportService {

    private static final Logger log = LoggerFactory.getLogger(OptionReportService.class);

    /** ⏳ CQ-IT-01 — tạm 1.000 ký tự (Bình chốt tạm 03/12/2026), khớp cột {@code varchar(1000)}. */
    static final int REASON_MAX_CODE_POINTS = 1000;

    private final PlanJobService jobs;
    private final TripService trips;
    private final PlanOptionService planOptions;
    private final PlanOptionRepository options;
    private final PlanOptionReportRepository reports;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;

    public OptionReportService(PlanJobService jobs, TripService trips, PlanOptionService planOptions,
                               PlanOptionRepository options,
                               PlanOptionReportRepository reports, TransactionTemplate tx, ObjectMapper json,
                               Clock clock) {
        this.jobs = jobs;
        this.trips = trips;
        this.planOptions = planOptions;
        this.options = options;
        this.reports = reports;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    /** Báo cáo đã lưu; {@code created} = vừa ghi lần này ({@code 201}), ngược lại đã có từ trước ({@code 200}). */
    public record Report(UUID id, UUID tripId, UUID optionId, Instant createdAt, boolean created) {
    }

    /**
     * Thứ tự kiểm theo TASK-019 §6: lý do ({@code 422}) → báo cáo có sẵn ⇒ {@code 200} → job và quyền ({@code 404}) →
     * khoá chia sẻ chuyến đi → trạng thái job, phương án còn hay không ({@code 404}/{@code 410}) → ghi ⇒ {@code 201}.
     * Chạy trong giao dịch của người gọi nếu có (chốt {@code Idempotency-Key} cùng giao dịch).
     */
    public Report report(AccountRef account, String jobId, String optionId, JsonNode reasonNode) {
        String reason = reason(reasonNode);
        UUID jobUuid = uuidOrNotFound(jobId);
        UUID optionUuid = uuidOrNotFound(optionId);
        return tx.execute(s -> {
            PlanOptionReportEntity existing = reports.findByAccountIdAndOptionId(account.id(), optionUuid).orElse(null);
            if (existing != null) {
                return existingFor(existing, jobUuid);
            }
            PlanJob job = ownedJob(account, jobId);
            lockTrip(account, job);
            if (job.status() == PlanJob.Status.CANCELLED) {
                throw new ApiException(ErrorCode.PLANNER_OPTIONS_DISCARDED);
            }
            if (job.status() != PlanJob.Status.SUCCEEDED) {
                throw new ApiException(ErrorCode.PLANNER_OPTION_NOT_FOUND);
            }
            List<PlanOptionEntity> all = options.findByJobIdOrderByRankAsc(job.id());
            if (all.isEmpty()) {
                throw new ApiException(ErrorCode.PLANNER_OPTIONS_DISCARDED);
            }
            PlanOptionEntity option = all.stream().filter(o -> o.getId().equals(optionUuid)).findFirst()
                    .orElseThrow(() -> new ApiException(ErrorCode.PLANNER_OPTION_NOT_FOUND));
            UUID id = UuidV7.next();
            reports.insertIfAbsent(id, account.id(), job.tripId(), job.id(), optionUuid,
                    snapshot(option), reason, clock.instant().truncatedTo(ChronoUnit.MICROS));
            PlanOptionReportEntity saved = reports.findByAccountIdAndOptionId(account.id(), optionUuid)
                    .orElseThrow(() -> new IllegalStateException("plan option report missing after insert"));
            if (!saved.getId().equals(id)) {
                // Request khác cùng tài khoản, cùng phương án đã ghi trước (AC-T019-4).
                return existingFor(saved, jobUuid);
            }
            log.info("plan option reported reportId={} optionId={}", id, optionUuid);
            return toReport(saved, true);
        });
    }

    /** Báo cáo có sẵn chỉ trả khi {@code jobId} trên path đúng job đã báo; sai ⇒ {@code 404}, không lộ báo cáo. */
    private static Report existingFor(PlanOptionReportEntity existing, UUID jobId) {
        if (!existing.getJobId().equals(jobId)) {
            throw new ApiException(ErrorCode.PLANNER_OPTION_NOT_FOUND);
        }
        return toReport(existing, false);
    }

    private static Report toReport(PlanOptionReportEntity e, boolean created) {
        return new Report(e.getId(), e.getTripId(), e.getOptionId(), e.getCreatedAt(), created);
    }

    /**
     * Khoá chia sẻ dòng chuyến đi tới hết giao dịch: chọn phương án (giữ khoá ghi, xoá {@code plan_option}) và xoá chuyến
     * đi, xoá tài khoản phải chờ báo cáo commit, hoặc báo cáo chờ chúng. Không khoá ⇒ báo lần đầu có thể nhận {@code 201}
     * cho phương án vừa bị bỏ, hoặc vướng FK {@code trip_id} khi chuyến đi vừa bị xoá ⇒ {@code 500} (review TASK-019).
     * Chuyến đi đã mất ⇒ {@code 404}.
     */
    private void lockTrip(AccountRef account, PlanJob job) {
        try {
            trips.lockForOwnerRead(account, job.tripId().toString());
        } catch (ApiException e) {
            if (e.code() == ErrorCode.TRIP_NOT_FOUND) {
                throw new ApiException(ErrorCode.PLANNER_OPTION_NOT_FOUND);
            }
            throw e;
        }
    }

    /** Job không có, id hỏng, thuộc người khác ⇒ {@code PLANNER_OPTION_NOT_FOUND} (contract §2.5 chỉ có mã này). */
    private PlanJob ownedJob(AccountRef account, String jobId) {
        try {
            return jobs.get(account, jobId);
        } catch (ApiException e) {
            if (e.code() == ErrorCode.PLANNER_JOB_NOT_FOUND) {
                throw new ApiException(ErrorCode.PLANNER_OPTION_NOT_FOUND);
            }
            throw e;
        }
    }

    private String snapshot(PlanOptionEntity option) {
        try {
            return json.writeValueAsString(planOptions.toPlanOption(option));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize plan option snapshot " + option.getId(), e);
        }
    }

    private static UUID uuidOrNotFound(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.PLANNER_OPTION_NOT_FOUND);
        }
    }

    /**
     * FR-T019-3: thiếu, {@code null}, rỗng hoặc chỉ khoảng trắng ⇒ {@code null}; cắt khoảng trắng hai đầu rồi đếm theo
     * code point; quá giới hạn hoặc không phải chuỗi ⇒ {@code 422 PLANNER_REPORT_INVALID} kèm lỗi tại {@code reason}.
     */
    static String reason(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (!node.isTextual()) {
            throw invalid(ErrorCode.PLANNER_REPORT_INVALID);
        }
        String text = node.textValue().strip();
        if (text.isEmpty()) {
            return null;
        }
        if (text.codePointCount(0, text.length()) > REASON_MAX_CODE_POINTS) {
            throw invalid(ErrorCode.PLANNER_REPORT_REASON_TOO_LONG);
        }
        return text;
    }

    private static ApiException invalid(ErrorCode fieldCode) {
        return new ApiException(ErrorCode.PLANNER_REPORT_INVALID, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                List.of(new FieldErrorItem("reason", fieldCode.name(), fieldCode.messageVi()))));
    }
}
