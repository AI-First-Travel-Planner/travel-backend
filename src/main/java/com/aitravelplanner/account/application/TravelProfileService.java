package com.aitravelplanner.account.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.account.domain.TravelProfile;
import com.aitravelplanner.account.persistence.TravelProfileEntity;
import com.aitravelplanner.account.persistence.TravelProfileRepository;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * Đọc/lưu hồ sơ du lịch (FR-BE-07). Lưu hồ sơ không đụng chuyến đi hay lịch trình (AC-F12.2).
 * Cũng là nguồn hồ sơ cho phân tích yêu cầu (FR-BE-20) — module khác gọi {@link #get(AccountRef)}, không đọc bảng.
 */
@Service
public class TravelProfileService {

    private final TravelProfileRepository repository;
    private final TransactionTemplate tx;

    public TravelProfileService(TravelProfileRepository repository, TransactionTemplate tx) {
        this.repository = repository;
        this.tx = tx;
    }

    public TravelProfile get(AccountRef account) {
        return tx.execute(s -> repository.findById(account.id())
                .map(TravelProfileEntity::toDomain)
                .orElseGet(TravelProfile::empty));
    }

    /** @throws ApiException {@code ACCOUNT_PROFILE_INVALID} kèm mọi lỗi trường; không ghi gì khi lỗi */
    public TravelProfile replace(AccountRef account, Integer age, List<String> interests, String travelStyle,
                                 Long usualBudgetVnd, String preferredTransport) {
        TravelProfileValidator.Result result = TravelProfileValidator.validate(age, interests, travelStyle,
                usualBudgetVnd, preferredTransport);
        if (result instanceof TravelProfileValidator.Invalid invalid) {
            throw new ApiException(ErrorCode.ACCOUNT_PROFILE_INVALID,
                    Map.of(ApiError.DETAIL_FIELD_ERRORS, invalid.fieldErrors()));
        }
        TravelProfile profile = ((TravelProfileValidator.Valid) result).profile();
        try {
            return save(account, profile);
        } catch (DataIntegrityViolationException concurrentInsert) {
            // Hai PUT đầu tiên cùng lúc đều thấy chưa có dòng ⇒ lần chèn sau vướng PK; dòng đã có, ghi đè lại.
            return save(account, profile);
        }
    }

    private TravelProfile save(AccountRef account, TravelProfile profile) {
        return tx.execute(s -> {
            TravelProfileEntity entity = repository.findById(account.id())
                    .orElseGet(() -> TravelProfileEntity.create(account.id()));
            entity.replaceWith(profile, Instant.now().truncatedTo(ChronoUnit.MILLIS));
            return repository.saveAndFlush(entity).toDomain();
        });
    }
}
