package com.aitravelplanner.trip.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DestinationRepository extends JpaRepository<DestinationEntity, UUID> {

    /** Thứ tự cố định của danh mục ({@code trip-api.md} §2.1). */
    List<DestinationEntity> findAllByOrderBySortOrderAsc();
}
