package com.aitravelplanner.collab.api.dto;

import java.util.UUID;

/** Thân request của {@code collab-api.md} §2. Có tên người, mã: không đưa vào log. */
public final class CollabRequests {

    private CollabRequests() {
    }

    public record Invite(UUID accountId, String username, String role) {

        @Override
        public String toString() {
            return "Invite[]";
        }
    }

    public record AddNamed(String name) {

        @Override
        public String toString() {
            return "AddNamed[]";
        }
    }

    public record ChangeRole(String role) {
    }

    /** {@code role} vắng ⇒ Người xem. */
    public record Approve(String role) {
    }

    public record Transfer(String memberId) {
    }

    public record GetCode(Boolean renew) {
    }

    public record Join(String code) {

        @Override
        public String toString() {
            return "Join[]";
        }
    }
}
