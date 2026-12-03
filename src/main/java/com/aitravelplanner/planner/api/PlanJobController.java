package com.aitravelplanner.planner.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.planner.api.dto.OptionReportRequest;
import com.aitravelplanner.planner.api.dto.OptionReportResponse;
import com.aitravelplanner.planner.api.dto.PlanJobResponse;
import com.aitravelplanner.planner.application.OptionReportService;
import com.aitravelplanner.planner.application.PlanJobService;
import com.aitravelplanner.planner.application.PlanOptionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code itinerary-api.md} §2.1, §2.2 (TASK-015), §2.4 (TASK-012), §2.5 (TASK-019). Mọi endpoint cần tài khoản ATP
 * (guard chung {@code /api/app}).
 */
@RestController
public class PlanJobController {

    private final PlanJobService jobs;
    private final PlanOptionService options;
    private final OptionReportService reports;
    private final IdempotentExecution idempotent;

    public PlanJobController(PlanJobService jobs, PlanOptionService options, OptionReportService reports,
                             IdempotentExecution idempotent) {
        this.jobs = jobs;
        this.options = options;
        this.reports = reports;
        this.idempotent = idempotent;
    }

    /** Body {@code {}} — mọi đầu vào lấy từ chuyến đi đã lưu và hồ sơ du lịch; field lạ bị bỏ qua. */
    @PostMapping(ApiPaths.PLANNER_TRIP_PLAN_JOBS)
    @Idempotent
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<PlanJobResponse> create(@CurrentAccount AccountRef account, @PathVariable String tripId) {
        // Tạo job và chốt Idempotency-Key trong cùng một giao dịch; job giao thread pool sau commit (BUG-003).
        return idempotent.run(HttpStatus.ACCEPTED, () -> ApiResponse.ok(PlanJobResponse.from(jobs.create(account, tripId))));
    }

    /** {@code itinerary-api.md} §2.4 (TASK-012). {@code limit}/{@code offset} ngoài khoảng ⇒ {@code 422}. */
    @GetMapping(ApiPaths.PLANNER_PLAN_JOB_OPTIONS)
    public ApiResponse<java.util.List<java.util.Map<String, Object>>> options(
            @CurrentAccount AccountRef account, @PathVariable String jobId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "3")
            @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(3) int limit,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0")
            @jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(2) int offset) {
        PlanOptionService.Page page = options.list(account, jobId, limit, offset);
        return ApiResponse.page(page.items(), new ApiResponse.Pagination(limit, offset, page.total()));
    }

    /**
     * {@code itinerary-api.md} v0.4 §2.5 (TASK-019): báo lần đầu ⇒ {@code 201}, đã báo phương án này ⇒ {@code 200} cùng
     * báo cáo. Ghi báo cáo và chốt {@code Idempotency-Key} trong một giao dịch. Body thiếu ⇒ như {@code {}}.
     */
    @PostMapping(ApiPaths.PLANNER_PLAN_JOB_OPTION_REPORT)
    @Idempotent
    public ResponseEntity<ApiResponse<OptionReportResponse>> report(
            @CurrentAccount AccountRef account, @PathVariable String jobId, @PathVariable String optionId,
            @RequestBody(required = false) OptionReportRequest body) {
        return idempotent.runEntity(() -> {
            OptionReportService.Report r = reports.report(account, jobId, optionId, body == null ? null : body.reason());
            return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK)
                    .body(ApiResponse.ok(OptionReportResponse.from(r)));
        });
    }

    @GetMapping(ApiPaths.PLANNER_PLAN_JOB_BY_ID)
    public ApiResponse<PlanJobResponse> get(@CurrentAccount AccountRef account, @PathVariable String jobId) {
        return ApiResponse.ok(PlanJobResponse.from(jobs.get(account, jobId)));
    }
}
