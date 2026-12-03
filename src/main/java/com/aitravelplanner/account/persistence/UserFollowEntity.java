package com.aitravelplanner.account.persistence;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * User follow relationship entity
 */
@Entity
@Table(name = "user_follow")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Represents a follow relationship between users")
public class UserFollowEntity {

    @Id
    @Column(columnDefinition = "uuid")
    @Schema(description = "Unique identifier")
    private UUID id;

    @Column(name = "follower_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Follower ID cannot be null")
    @Schema(description = "ID of the user who is following")
    private UUID followerId;

    @Column(name = "following_id", columnDefinition = "uuid", nullable = false)
    @NotNull(message = "Following ID cannot be null")
    @Schema(description = "ID of the user being followed")
    private UUID followingId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    @Schema(description = "Creation timestamp")
    private LocalDateTime createdAt;
}
