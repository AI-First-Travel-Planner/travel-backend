package com.aitravelplanner.costing.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Group expense entity
 */
@Entity
@Table(name = "group_expense")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Shared expense among group members")
public class GroupExpenseEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "trip_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Trip ID cannot be null")
    @Schema(description = "Associated trip ID")
    private UUID tripId;

    @Column(nullable = false)
    @Min(value = 0, message = "Amount must be positive")
    @Schema(description = "Total amount in VND")
    private Long amount;

    @Column(name = "paid_by_account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Paid by account ID cannot be null")
    @Schema(description = "Account ID of person who paid")
    private UUID paidByAccountId;

    @Column(columnDefinition = "TEXT")
    @Schema(description = "Expense description")
    private String description;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
