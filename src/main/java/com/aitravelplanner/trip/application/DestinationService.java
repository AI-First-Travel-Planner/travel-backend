package com.aitravelplanner.trip.application;

import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.persistence.DestinationEntity;
import com.aitravelplanner.trip.persistence.DestinationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Danh mục điểm đến lúc ra mắt (FR-BE-14). Đọc từ DB, không hardcode — {@code id} cố định nằm ở migration V5.
 * Module khác cần danh mục gọi qua service này (rule 03 luật 4).
 */
@Service
public class DestinationService {

    private final DestinationRepository repository;

    public DestinationService(DestinationRepository repository) {
        this.repository = repository;
    }

    /** Toàn bộ danh mục theo thứ tự cố định ({@code trip-api.md} §2.1). */
    @Transactional(readOnly = true)
    public List<Destination> all() {
        return repository.findAllByOrderBySortOrderAsc().stream().map(DestinationEntity::toDomain).toList();
    }

    public record Page(List<Destination> items, int limit, int offset, long total) {
    }

    /** Danh mục chỉ có 6 dòng ⇒ cắt trang trong bộ nhớ. {@code offset} vượt tổng ⇒ trang rỗng. */
    public Page page(int limit, int offset) {
        List<Destination> all = all();
        int from = Math.min(offset, all.size());
        int to = Math.min(from + limit, all.size());
        return new Page(all.subList(from, to), limit, offset, all.size());
    }
}
