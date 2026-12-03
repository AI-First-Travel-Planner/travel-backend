package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.domain.RecommendationType;
import com.aitravelplanner.itinerary.persistence.RecommendationLogEntity;
import com.aitravelplanner.itinerary.persistence.RecommendationLogRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nhật ký gợi ý theo tài khoản (API-20/21 đọc, API-16 → 19 ghi). Tài khoản luôn lấy từ token, không nhận từ query.
 * Người gọi chịu trách nhiệm không đưa toạ độ, email, prompt vào {@code request}/{@code response}.
 */
@Service
public class RecommendationLogService {

    private final RecommendationLogRepository repository;
    private final ObjectMapper objectMapper;

    public RecommendationLogService(RecommendationLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public RecommendationLogEntity record(UUID accountId, UUID tripId, RecommendationType type, Object request,
                                          Object response, long latencyMs) {
        return repository.save(RecommendationLogEntity.builder()
                .id(UuidV7.next())
                .accountId(accountId)
                .tripId(tripId)
                .recommendationType(type.name())
                .request(writeJson(request))
                .response(writeJson(response))
                .latencyMs(Math.max(0, latencyMs))
                .createdAt(LocalDateTime.now())
                .build());
    }

    @Transactional(readOnly = true)
    public Page<RecommendationLogEntity> listMine(UUID accountId, int page, int size, Sort.Direction direction) {
        return repository.findByAccountId(accountId,
                PageRequest.of(page, size, Sort.by(direction, "createdAt").and(Sort.by(direction, "id"))));
    }

    /** Log của người khác và log không tồn tại ⇒ cùng 404 (không cho dò id). */
    @Transactional(readOnly = true)
    public RecommendationLogEntity getMine(UUID id, UUID accountId) {
        return repository.findByIdAndAccountId(id, accountId)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMON_NOT_FOUND));
    }

    private String writeJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
