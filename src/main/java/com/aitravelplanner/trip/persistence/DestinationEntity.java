package com.aitravelplanner.trip.persistence;

import com.aitravelplanner.trip.domain.Destination;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/** Bảng {@code destination} (V5): 6 dòng seed, chỉ đọc lúc chạy. */
@Entity
@Table(name = "destination")
public class DestinationEntity {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(nullable = false, length = 16)
    private String code;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false, length = 64)
    private String timezone;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder;

    protected DestinationEntity() {
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public static DestinationEntity create(UUID id, String code, String name, String timezone, int sortOrder) {
        DestinationEntity e = new DestinationEntity();
        e.id = id;
        e.code = code;
        e.name = name;
        e.timezone = timezone;
        e.sortOrder = sortOrder;
        return e;
    }

    public Destination toDomain() {
        return new Destination(id, code, name, timezone);
    }
}
