package com.aitravelplanner.analytics.application;

import com.aitravelplanner.analytics.persistence.ActivityLogEntity;
import com.aitravelplanner.analytics.persistence.ActivityLogRepository;
import com.aitravelplanner.common.id.UuidV7;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ghi sự kiện người dùng vào {@code activity_log} (vd. phản hồi về lịch trình). */
@Service
public class ActivityLogService {

    private final ActivityLogRepository repository;
    private final ObjectMapper objectMapper;

    public ActivityLogService(ActivityLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ActivityLogEntity record(UUID accountId, String action, String resourceType, UUID resourceId,
                                    Map<String, ?> details) {
        try {
            return repository.save(ActivityLogEntity.builder()
                    .id(UuidV7.next())
                    .accountId(accountId)
                    .action(action)
                    .resourceType(resourceType)
                    .resourceId(resourceId)
                    .details(details == null ? null : objectMapper.writeValueAsString(details))
                    .createdAt(LocalDateTime.now())
                    .build());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
