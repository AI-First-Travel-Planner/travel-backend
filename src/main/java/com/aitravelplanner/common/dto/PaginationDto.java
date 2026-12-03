package com.aitravelplanner.common.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Phân trang dùng chung: query parameter {@code limit} và {@code offset}.
 * Theo convention {@code _conventions.md} §3.3.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Thông tin phân trang")
public class PaginationDto {

    @Min(1)
    @Schema(description = "Số lượng bản ghi trên một trang", example = "10", minimum = "1")
    private int limit;

    @Min(0)
    @Schema(description = "Vị trí bắt đầu (offset)", example = "0", minimum = "0")
    private int offset;

    /**
     * Giá trị mặc định cho limit (10 bản ghi/trang).
     */
    public static final int DEFAULT_LIMIT = 10;

    /**
     * Giá trị mặc định cho offset (0).
     */
    public static final int DEFAULT_OFFSET = 0;

    /**
     * Giá trị limit tối đa (1000 bản ghi/trang).
     */
    public static final int MAX_LIMIT = 1000;

    /**
     * Factory method để tạo PaginationDto mặc định.
     *
     * @return PaginationDto với limit = 10, offset = 0
     */
    public static PaginationDto defaults() {
        return new PaginationDto(DEFAULT_LIMIT, DEFAULT_OFFSET);
    }

    /**
     * Chuẩn hóa limit về khoảng [1, MAX_LIMIT].
     * Nếu limit <= 0 thì dùng DEFAULT_LIMIT.
     * Nếu limit > MAX_LIMIT thì dùng MAX_LIMIT.
     */
    public void normalize() {
        if (this.limit <= 0) {
            this.limit = DEFAULT_LIMIT;
        } else if (this.limit > MAX_LIMIT) {
            this.limit = MAX_LIMIT;
        }

        if (this.offset < 0) {
            this.offset = DEFAULT_OFFSET;
        }
    }
}
