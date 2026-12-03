package com.aitravelplanner.costing.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Expense split entity for tracking splits of shared expenses
 */
@Entity
@Table(name = "expense_split")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Split of a group expense")
public class ExpenseSplitEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "group_expense_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Group expense ID cannot be null")
    @Schema(description = "Associated group expense ID")
    private UUID groupExpenseId;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Account ID of person owing")
    private UUID accountId;

    @Column(nullable = false)
    @Min(value = 0, message = "Amount must be positive")
    @Schema(description = "Amount owed in VND")
    private Long amount;

    @Column(name = "is_settled", nullable = false)
    @Builder.Default
    @Schema(description = "Whether this split is settled")
    private boolean isSettled = false;

    @Column(name = "settled_at", columnDefinition = "timestamp")
    @Schema(description = "When split was settled")
    private LocalDateTime settledAt;
}
