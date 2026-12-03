package com.aitravelplanner.account.application;

import com.aitravelplanner.account.persistence.FileAssetEntity;
import com.aitravelplanner.account.persistence.FileAssetRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Đọc {@code file_asset} cho module khác (rule 03 luật 4: không đọc thẳng bảng của module khác). */
@Service
public class FileAssetService {

    private final FileAssetRepository repository;

    public FileAssetService(FileAssetRepository repository) {
        this.repository = repository;
    }

    /** File của chính người gọi. Không có / của người khác ⇒ cùng 404 (không cho dò id). */
    @Transactional(readOnly = true)
    public FileAssetEntity requireOwned(UUID fileAssetId, UUID accountId) {
        return repository.findById(fileAssetId)
                .filter(f -> f.getOwnerAccountId().equals(accountId))
                .orElseThrow(() -> new ApiException(ErrorCode.COMMON_NOT_FOUND));
    }
}
