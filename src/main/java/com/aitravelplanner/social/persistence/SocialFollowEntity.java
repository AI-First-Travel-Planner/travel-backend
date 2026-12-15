package com.aitravelplanner.social.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "social_follow")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SocialFollowEntity {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "follower_id", columnDefinition = "uuid", nullable = false)
    private UUID followerId;

    @Column(name = "following_id", columnDefinition = "uuid", nullable = false)
    private UUID followingId;

    @Column(name = "created_at", nullable = false, columnDefinition = "timestamp")
    private LocalDateTime createdAt;
}
