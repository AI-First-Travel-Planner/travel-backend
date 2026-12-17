package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.community.api.dto.ReportRequest;
import com.aitravelplanner.community.api.dto.ReportResponse;
import com.aitravelplanner.community.application.CommunityReportService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code community-api.md} v0.1.2 §2.4: {@code 201} báo cáo mới · {@code 200} đã báo trước đó. */
@RestController
public class CommunityReportController {

    private final CommunityReportService service;

    public CommunityReportController(CommunityReportService service) {
        this.service = service;
    }

    @PostMapping(ApiPaths.COMMUNITY_REPORTS)
    @Idempotent
    public ResponseEntity<ApiResponse<ReportResponse>> report(@CurrentAccount AccountRef account,
                                                              @RequestBody ReportRequest request) {
        CommunityReportService.Result r = service.report(account, request.targetType(), request.targetId(),
                request.reason());
        return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.ok(new ReportResponse(r.reportId(), r.createdAt())));
    }
}
