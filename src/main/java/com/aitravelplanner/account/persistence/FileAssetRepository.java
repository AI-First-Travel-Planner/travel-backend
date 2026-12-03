package com.aitravelplanner.account.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface FileAssetRepository extends JpaRepository<FileAssetEntity, UUID> {

    /**
     * Find file assets by owner account with pagination, ordered by creation date descending
     */
    Page<FileAssetEntity> findByOwnerAccountIdOrderByCreatedAtDesc(UUID ownerAccountId, Pageable pageable);

    /**
     * Find all file assets by owner account
     */
    List<FileAssetEntity> findByOwnerAccountId(UUID ownerAccountId);
}