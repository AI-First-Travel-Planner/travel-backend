package com.aitravelplanner.community.domain;

import com.aitravelplanner.media.domain.MediaRef;

import java.util.UUID;

/** {@code PostCard} ({@code chat-api.md} v0.1 §3.3): bài gửi trong tin nhắn, như một người xem cụ thể thấy. */
public record PostCard(UUID id, String kind, String title, MediaRef photo, ProfileSummary author) {
}
