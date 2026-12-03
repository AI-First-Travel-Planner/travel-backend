package com.aitravelplanner.common.entity;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Lớp cơ sở cho mọi entity: cung cấp ID khóa chính.
 * Mọi entity sử dụng Long ID với IDENTITY strategy.
 */
@MappedSuperclass
@Data
@NoArgsConstructor
public abstract class BaseEntity {

    /**
     * Khóa chính duy nhất, tự động tăng từ cơ sở dữ liệu.
     * Sử dụng {@link GenerationType#IDENTITY} cho PostgreSQL.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    @Schema(description = "ID duy nhất của entity", example = "1")
    private Long id;

    /**
     * Constructor dùng để set ID cho các trường hợp cần thiết (test, migration).
     *
     * @param id ID của entity
     */
    protected BaseEntity(Long id) {
        this.id = id;
    }

    /**
     * Kiểm tra xem entity đã được lưu vào database chưa (id != null).
     *
     * @return true nếu entity đã có id, false nếu entity mới (chưa lưu)
     */
    public boolean isNew() {
        return id == null;
    }

    /**
     * Kiểm tra xem entity đã được lưu vào database (id != null).
     *
     * @return true nếu entity đã được lưu, false nếu entity mới
     */
    public boolean isPersisted() {
        return id != null;
    }
}
