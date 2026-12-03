package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.PageData;
import com.aitravelplanner.common.api.SensitiveJsonSanitizer;
import com.aitravelplanner.itinerary.application.RecommendationLogService;
import com.aitravelplanner.itinerary.persistence.RecommendationLogEntity;
import com.aitravelplanner.social.api.dto.RecommendationLogDetailResponse;
import com.aitravelplanner.social.api.dto.RecommendationLogSummaryResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Lịch sử gợi ý của chính tài khoản đang đăng nhập — không nhận accountId từ query (contract v3.0). */
@RestController
@RequestMapping(ApiPaths.RECOMMENDATION_LOGS)
@Validated
@Tag(name = "Recommendation Logs", description = "Lịch sử gợi ý của tài khoản đang đăng nhập")
public class RecommendationLogController {

    private final RecommendationLogService service;
    private final ObjectMapper objectMapper;

    public RecommendationLogController(RecommendationLogService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    @Operation(summary = "API-20: Lịch sử gợi ý của tài khoản (phân trang, mới nhất trước)")
    public ApiResponse<PageData<RecommendationLogSummaryResponse>> list(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @Parameter(description = "createdAt,desc (mặc định) hoặc createdAt,asc")
            @RequestParam(defaultValue = "createdAt,desc") @Pattern(regexp = "createdAt,(asc|desc)") String sort) {
        Sort.Direction direction = sort.endsWith(",asc") ? Sort.Direction.ASC : Sort.Direction.DESC;
        return ApiResponse.ok(PageData.of(service.listMine(account.id(), page, size, direction),
                RecommendationLogController::toSummary));
    }

    @GetMapping("/{id}")
    @Operation(summary = "API-21: Chi tiết một lượt gợi ý (chỉ chủ log; request/response đã lọc dữ liệu nhạy cảm)")
    public ApiResponse<RecommendationLogDetailResponse> get(@CurrentAccount AccountRef account,
                                                            @PathVariable UUID id) {
        RecommendationLogEntity l = service.getMine(id, account.id());
        return ApiResponse.ok(new RecommendationLogDetailResponse(l.getId(), l.getAccountId(), l.getTripId(),
                l.getRecommendationType(), sanitized(l.getRequest()), sanitized(l.getResponse()), l.getScore(),
                l.getModelName(), l.getLatencyMs(), l.getCreatedAt()));
    }

    private static RecommendationLogSummaryResponse toSummary(RecommendationLogEntity l) {
        return new RecommendationLogSummaryResponse(l.getId(), l.getTripId(), l.getRecommendationType(), l.getScore(),
                l.getModelName(), l.getLatencyMs(), l.getCreatedAt());
    }

    private JsonNode sanitized(String json) {
        if (json == null) {
            return null;
        }
        try {
            return SensitiveJsonSanitizer.sanitize(objectMapper.readTree(json));
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
