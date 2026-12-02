package com.campushub.messaging.controller;

import com.campushub.messaging.dto.SendMessageRequest;
import com.campushub.messaging.service.ChatService;
import com.campushub.shared.error.BaseException;
import com.campushub.shared.security.AuthenticatedAccount;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.UUID;

/**
 * STOMP SEND /app/conversations/{id}/messages.
 * The handler returns nothing: the saved message comes back to every
 * participant (sender included) through /user/queue/messages after commit.
 */
@Controller
public class ChatStompController {

    private final ChatService chatService;

    public ChatStompController(ChatService chatService) {
        this.chatService = chatService;
    }

    @MessageMapping("/conversations/{conversationId}/messages")
    public void send(
            @DestinationVariable UUID conversationId,
            @Payload SendMessageRequest request,
            Principal principal
    ) {
        chatService.sendMessage(accountId(principal), conversationId, request);
    }

    /** Errors go only to the sender's own error queue, never as a broker ERROR frame that kills the connection. */
    @MessageExceptionHandler(BaseException.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public StompError handleBusinessError(BaseException exception) {
        return new StompError(exception.getErrorCode().getCode(), exception.getMessage());
    }

    @MessageExceptionHandler(IllegalArgumentException.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public StompError handleInvalidInput(IllegalArgumentException exception) {
        return new StompError("MESSAGING_1005", exception.getMessage());
    }

    private static UUID accountId(Principal principal) {
        if (principal instanceof UsernamePasswordAuthenticationToken token
                && token.getPrincipal() instanceof AuthenticatedAccount account) {
            return account.accountId();
        }
        throw new IllegalStateException("STOMP session is not authenticated");
    }

    public record StompError(String code, String message) {
    }
}
