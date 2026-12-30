package com.aitravelplanner.realtime.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.security.BearerTokenAuthenticationFilter;
import com.aitravelplanner.realtime.application.RealtimeTickets;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** {@code realtime-api.md} v0.1 §2.1: vé mở WebSocket (TASK-202). */
@RestController
public class RealtimeTicketController {

    private final RealtimeTickets tickets;
    private final String socketUrl;

    public RealtimeTicketController(RealtimeTickets tickets, @Value("${app.base-url}") String baseUrl) {
        this.tickets = tickets;
        this.socketUrl = socketUrl(baseUrl);
    }

    public record TicketRequest(JsonNode deviceId) {
    }

    public record TicketResponse(String ticket, long expiresInSeconds, String url) {

        @Override
        public String toString() {
            return "TicketResponse[]";
        }
    }

    @PostMapping(ApiPaths.REALTIME_TICKETS)
    public ApiResponse<TicketResponse> issue(@CurrentAccount AccountRef account,
                                             @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
                                             @RequestBody TicketRequest body) {
        UUID device = deviceId(body.deviceId());
        String ticket = tickets.issue(new RealtimeTickets.Grant(account.id(), device,
                BearerTokenAuthenticationFilter.bearerToken(authorization)));
        return ApiResponse.ok(new TicketResponse(ticket, RealtimeTickets.TTL.toSeconds(), socketUrl));
    }

    /** {@code https} thành {@code wss}, {@code http} (chỉ ở máy phát triển) thành {@code ws}. */
    static String socketUrl(String baseUrl) {
        return baseUrl.strip().replaceFirst("/+$", "").replaceFirst("^http", "ws") + ApiPaths.REALTIME_SOCKET;
    }

    private static UUID deviceId(JsonNode n) {
        try {
            if (n != null && n.isTextual()) {
                return UUID.fromString(n.textValue());
            }
        } catch (IllegalArgumentException malformed) {
            // báo lỗi trường ở dưới
        }
        ErrorCode code = ErrorCode.COMMON_VALIDATION_FAILED;
        throw new ApiException(code, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                List.of(new FieldErrorItem("deviceId", code.name(), code.messageVi()))));
    }
}
