package com.aitravelplanner.itinerary.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Một lượt gợi ý (API-16 → 19 ghi, API-20/21 đọc). {@code request}/{@code response} là JSON đã bỏ dữ liệu cá nhân
 * và toạ độ trước khi lưu. Cột {@code recommendation_source}/{@code recommendations} là cột cũ, giữ để không mất dữ liệu.
 */
@Entity
@Table(name = "recommendation_log")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Log of recommendations")
public class RecommendationLogEntity {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "account_id", columnDefinition = "uuid")
    private UUID accountId;

    /** Null khi gợi ý không gắn chuyến (vd. theo điểm đến). */
    @Column(name = "trip_id", columnDefinition = "uuid")
    private UUID tripId;

    @Column(name = "recommendation_type", length = 50)
    private String recommendationType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "request", columnDefinition = "jsonb")
    private String request;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response", columnDefinition = "jsonb")
    private String response;

    /** Null = chưa có mô hình chấm điểm. */
    @Column(name = "score")
    private Double score;

    /** Null = gợi ý tính bằng code, không qua model. */
    @Column(name = "model_name", length = 100)
    private String modelName;

    @Column(name = "latency_ms")
    private Long latencyMs;

    @Column(name = "recommendation_source", length = 100)
    private String recommendationSource;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "recommendations", columnDefinition = "jsonb")
    private String recommendations;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    private LocalDateTime createdAt;
}
