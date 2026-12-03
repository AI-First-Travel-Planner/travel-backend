package com.aitravelplanner.costing.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Expense entity
 */
@Entity
@Table(name = "expense")
@Schema(description = "Trip expense")
public class ExpenseEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "trip_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Trip ID cannot be null")
    @Schema(description = "Associated trip ID")
    private UUID tripId;

    @Column(name = "account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Account ID cannot be null")
    @Schema(description = "Account ID of person recording expense")
    private UUID accountId;

    @Column(nullable = false, length = 50)
    @NotBlank(message = "Category cannot be blank")
    @Schema(description = "Expense category (TRANSPORT, ACCOMMODATION, FOOD, ACTIVITY, SHOPPING, OTHER)")
    private String category;

    @Column(nullable = false)
    @Min(value = 0, message = "Amount must be positive")
    @Schema(description = "Expense amount in VND")
    private Long amount;

    @Column(name = "paid_by_account_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Paid by account ID cannot be null")
    @Schema(description = "Account ID of person who paid")
    private UUID paidByAccountId;

    @Column(name = "trip_date", columnDefinition = "date")
    @Schema(description = "Date of expense")
    private LocalDate tripDate;

    @Column(name = "description", columnDefinition = "TEXT")
    @Schema(description = "Expense description")
    private String description;

    @Column(name = "receipt_url", length = 1024)
    @Schema(description = "URL to receipt image")
    private String receiptUrl;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Last update timestamp")
    private LocalDateTime updatedAt;

    public ExpenseEntity() {
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getTripId() {
        return tripId;
    }

    public void setTripId(UUID tripId) {
        this.tripId = tripId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public void setAccountId(UUID accountId) {
        this.accountId = accountId;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public Long getAmount() {
        return amount;
    }

    public void setAmount(Long amount) {
        this.amount = amount;
    }

    public UUID getPaidByAccountId() {
        return paidByAccountId;
    }

    public void setPaidByAccountId(UUID paidByAccountId) {
        this.paidByAccountId = paidByAccountId;
    }

    public LocalDate getTripDate() {
        return tripDate;
    }

    public void setTripDate(LocalDate tripDate) {
        this.tripDate = tripDate;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getReceiptUrl() {
        return receiptUrl;
    }

    public void setReceiptUrl(String receiptUrl) {
        this.receiptUrl = receiptUrl;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
