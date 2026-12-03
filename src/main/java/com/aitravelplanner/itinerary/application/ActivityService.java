package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.itinerary.persistence.CheckInEntity;
import com.aitravelplanner.itinerary.persistence.CheckInRepository;
import com.aitravelplanner.itinerary.persistence.ItineraryActivityRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ActivityService {

    private final ItineraryActivityRepository activityRepository;
    private final CheckInRepository checkInRepository;

    @Transactional
    public CheckInEntity checkInActivity(UUID activityId, UUID accountId) {
        if (!activityRepository.existsById(activityId)) {
            throw new ApiException(ErrorCode.ACTIVITY_NOT_FOUND);
        }
        if (checkInRepository.findByActivityIdAndAccountId(activityId, accountId).isPresent()) {
            throw new ApiException(ErrorCode.DUPLICATE_CHECKIN);
        }
        LocalDateTime now = LocalDateTime.now();
        CheckInEntity checkIn = CheckInEntity.builder()
                .id(UuidV7.next())
                .activityId(activityId)
                .accountId(accountId)
                .checkedInAt(now)
                .createdAt(now)
                .build();
        return checkInRepository.save(checkIn);
    }

    @Transactional(readOnly = true)
    public Page<CheckInEntity> getActivityCheckIns(UUID activityId, Pageable pageable) {
        return checkInRepository.findByActivityIdOrderByCheckedInAtDesc(activityId, pageable);
    }
}
