package com.aitravelplanner.assistant.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.assistant.api.dto.AssistantMessageResponse;
import com.aitravelplanner.assistant.api.dto.TripConversationResponse;
import com.aitravelplanner.assistant.api.dto.TripHistoryResponse;
import com.aitravelplanner.assistant.application.AssistantRules;
import com.aitravelplanner.assistant.application.AssistantService;
import com.aitravelplanner.assistant.application.AssistantService.Quota;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** {@code assistant-api.md} v0.1 (TASK-073). Chỉ map request ↔ DTO; luật nằm ở {@link AssistantService}. */
@RestController
public class AssistantController {

    private final AssistantService service;
    private final IdempotentExecution idempotent;

    public AssistantController(AssistantService service, IdempotentExecution idempotent) {
        this.service = service;
        this.idempotent = idempotent;
    }

    /** §2.1. Response không có chữ người dùng gõ, nên bản ghi idempotency cũng không có. */
    @PostMapping(ApiPaths.ASSISTANT_MESSAGES)
    @Idempotent
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<SentResponse> send(@CurrentAccount AccountRef account,
                                          @RequestBody(required = false) JsonNode body) {
        String conversationId = optionalText(body, "conversationId");
        String tripId = optionalText(body, "tripId");
        if (conversationId != null && tripId != null) {
            throw AssistantService.invalid("tripId");
        }
        JsonNode raw = body == null ? null : body.get("text");
        String text = raw == null || !raw.isTextual() ? "" : raw.textValue().strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > AssistantRules.MAX_TEXT
                || text.indexOf('\0') >= 0) {
            throw AssistantService.invalid("text");
        }
        return idempotent.run(HttpStatus.ACCEPTED, () -> {
            AssistantService.Sent sent = service.send(account, conversationId, tripId, text);
            return ApiResponse.ok(new SentResponse(sent.conversationId(), sent.userMessageId(),
                    new PendingReply(sent.replyId(), "pending"), sent.quota()));
        });
    }

    /** §2.2. */
    @GetMapping(ApiPaths.ASSISTANT_MESSAGE)
    public ApiResponse<AssistantMessageResponse> message(@CurrentAccount AccountRef account,
                                                         @PathVariable String messageId) {
        return ApiResponse.ok(AssistantMessageResponse.from(service.message(account, messageId)));
    }

    /** §2.3. */
    @GetMapping(ApiPaths.ASSISTANT_QUOTA)
    public ApiResponse<Quota> quota(@CurrentAccount AccountRef account) {
        return ApiResponse.ok(service.quota(account));
    }

    /** §2.4. */
    @GetMapping(ApiPaths.ASSISTANT_TRIPS)
    public ApiResponse<List<TripConversationResponse>> tripConversations(@CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        AssistantService.TripConversationPage page = service.tripConversations(account, limit, offset);
        return ApiResponse.page(page.items().stream().map(TripConversationResponse::from).toList(),
                new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    /** §2.5. */
    @GetMapping(ApiPaths.ASSISTANT_TRIP_MESSAGES)
    public ApiResponse<TripHistoryResponse> tripHistory(@CurrentAccount AccountRef account,
                                                        @PathVariable String tripId,
                                                        @RequestParam(required = false) String before,
                                                        @RequestParam(defaultValue = "30") @Min(1) @Max(50) int limit) {
        return ApiResponse.ok(TripHistoryResponse.from(service.tripHistory(account, tripId, before, limit)));
    }

    public record SentResponse(UUID conversationId, UUID userMessageId, PendingReply reply, Quota quota) {
    }

    public record PendingReply(UUID id, String status) {
    }

    private static String optionalText(JsonNode body, String field) {
        JsonNode value = body == null ? null : body.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw AssistantService.invalid(field);
        }
        return value.textValue();
    }
}
