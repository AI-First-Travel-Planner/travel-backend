package com.aitravelplanner.assistant.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.assistant.api.dto.AssistantMessageResponse;
import com.aitravelplanner.assistant.application.AssistantRules;
import com.aitravelplanner.assistant.application.AssistantService;
import com.aitravelplanner.assistant.application.AssistantService.ConversationView;
import com.aitravelplanner.assistant.application.AssistantService.Quota;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code assistant-api.md} v0.1 (TASK-073). Chỉ map request ↔ DTO; luật nằm ở {@link AssistantService}. */
@RestController
public class AssistantController {

    private static final int MAX_LIMIT = 50;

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
    @GetMapping(ApiPaths.ASSISTANT_CONVERSATIONS)
    public ApiResponse<List<ConversationView>> list(@CurrentAccount AccountRef account,
                                                    @RequestParam(required = false) String tripId,
                                                    @RequestParam(required = false) String limit,
                                                    @RequestParam(required = false) String offset) {
        AssistantService.Page page = service.list(account, uuid("tripId", tripId),
                integer("limit", limit, 20, 1, MAX_LIMIT), integer("offset", offset, 0, 0, Integer.MAX_VALUE));
        return ApiResponse.page(page.items(), new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    /** §2.4. */
    @GetMapping(ApiPaths.ASSISTANT_CONVERSATION)
    public ApiResponse<ConversationResponse> open(@CurrentAccount AccountRef account,
                                                  @PathVariable String conversationId,
                                                  @RequestParam(required = false) String limit,
                                                  @RequestParam(required = false) String before) {
        AssistantService.OpenConversation c = service.open(account, conversationId, uuid("before", before),
                integer("limit", limit, 30, 1, MAX_LIMIT));
        return ApiResponse.ok(new ConversationResponse(c.conversation(),
                c.messages().stream().map(AssistantMessageResponse::from).toList(), c.hasMore()));
    }

    /** §2.5. */
    @DeleteMapping(ApiPaths.ASSISTANT_CONVERSATION)
    public ApiResponse<DeletedResponse> delete(@CurrentAccount AccountRef account,
                                               @PathVariable String conversationId) {
        Instant restorableUntil = service.delete(account, conversationId);
        return ApiResponse.ok(new DeletedResponse(UUID.fromString(conversationId), restorableUntil));
    }

    /** §2.6. */
    @PostMapping(ApiPaths.ASSISTANT_CONVERSATION_RESTORE)
    public ApiResponse<ConversationView> restore(@CurrentAccount AccountRef account,
                                                 @PathVariable String conversationId) {
        return ApiResponse.ok(service.restore(account, conversationId));
    }

    /** §2.7. */
    @GetMapping(ApiPaths.ASSISTANT_QUOTA)
    public ApiResponse<Quota> quota(@CurrentAccount AccountRef account) {
        return ApiResponse.ok(service.quota(account));
    }

    public record SentResponse(UUID conversationId, UUID userMessageId, PendingReply reply, Quota quota) {
    }

    public record PendingReply(UUID id, String status) {
    }

    public record ConversationResponse(ConversationView conversation, List<AssistantMessageResponse> messages,
                                       boolean hasMore) {
    }

    public record DeletedResponse(UUID id, Instant restorableUntil) {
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

    private static UUID uuid(String field, String raw) {
        try {
            return raw == null ? null : UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw AssistantService.invalid(field);
        }
    }

    private static int integer(String field, String raw, int defaultValue, int min, int max) {
        try {
            int value = raw == null ? defaultValue : Integer.parseInt(raw);
            if (value >= min && value <= max) {
                return value;
            }
        } catch (NumberFormatException e) {
            // rơi xuống lỗi chung
        }
        throw AssistantService.invalid(field);
    }
}
