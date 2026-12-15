package com.aitravelplanner.social.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Report entity
 */
@Entity
@Table(name = "report")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "User report")
public class ReportEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Reporter account ID")
    private UUID accountId;

    @Column(name = "reported_account_id", columnDefinition = "uuid")
    @Schema(description = "Reported account ID (if applicable)")
    private UUID reportedAccountId;

    @Column(name = "report_type", nullable = false, length = 50)
    @NotBlank(message = "Report type cannot be blank")
    @Schema(description = "Report type (SPAM, INAPPROPRIATE, HARASSMENT, FRAUD, OTHER)")
    private String reportType;

    @Column(columnDefinition = "TEXT")
    @Schema(description = "Report content/description")
    private String content;

    @Column(nullable = false, length = 32)
    @Builder.Default
    @Schema(description = "Report status (PENDING, UNDER_REVIEW, RESOLVED, REJECTED)")
    private String status = "PENDING";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;

    @Column(name = "resolved_at", columnDefinition = "timestamp")
    @Schema(description = "When report was resolved")
    private LocalDateTime resolvedAt;
}
