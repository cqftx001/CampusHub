package com.campushub.messaging.controller;

import com.campushub.messaging.dto.OpenConversationRequest;
import com.campushub.messaging.dto.SendMessageRequest;
import com.campushub.messaging.service.ChatService;
import com.campushub.messaging.vo.ChatMessagePageView;
import com.campushub.messaging.vo.ChatMessageView;
import com.campushub.messaging.vo.ConversationPageView;
import com.campushub.messaging.vo.ConversationView;
import com.campushub.shared.base.ResponseResult;
import com.campushub.shared.security.AuthenticatedAccount;
import com.campushub.shared.utils.RequestUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ChatService chatService;

    public ConversationController(ChatService chatService) {
        this.chatService = chatService;
    }

    /** Buyer taps "contact seller". Idempotent: returns the existing conversation if there is one. */
    @PostMapping
    public ResponseEntity<ResponseResult<ConversationView>> open(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @Valid @RequestBody OpenConversationRequest request,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);
        ConversationView view = chatService.openConversation(account.accountId(), request.listingId());

        return ResponseEntity.status(HttpStatus.OK).body(ResponseResult.success(view, requestId));
    }

    @GetMapping
    public ResponseEntity<ResponseResult<ConversationPageView>> list(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "Page must not be negative") int page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "Page size must be positive")
            @Max(value = 50, message = "Page size cannot exceed 50") int size,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);

        return ResponseEntity.ok(ResponseResult.success(
                chatService.listConversations(account.accountId(), page, size), requestId));
    }

    /**
     * History with cursor pagination.
     * {@code before}: scroll up to older messages. {@code after}: catch up after a reconnect.
     */
    @GetMapping("/{conversationId}/messages")
    public ResponseEntity<ResponseResult<ChatMessagePageView>> messages(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @PathVariable UUID conversationId,
            @RequestParam(required = false) UUID before,
            @RequestParam(required = false) UUID after,
            @RequestParam(defaultValue = "30")
            @Min(value = 1, message = "Size must be positive")
            @Max(value = 100, message = "Size cannot exceed 100") int size,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);

        return ResponseEntity.ok(ResponseResult.success(
                chatService.getMessages(account.accountId(), conversationId, before, after, size), requestId));
    }

    /** REST fallback for sending (same service path as STOMP). */
    @PostMapping("/{conversationId}/messages")
    public ResponseEntity<ResponseResult<ChatMessageView>> send(
            @AuthenticationPrincipal AuthenticatedAccount account,
            @PathVariable UUID conversationId,
            @Valid @RequestBody SendMessageRequest request,
            HttpServletRequest servletRequest
    ) {
        String requestId = RequestUtils.getOrCreateRequestId(servletRequest);
        ChatMessageView message = chatService.sendMessage(account.accountId(), conversationId, request);

        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseResult.success(message, requestId));
    }
}
