package com.campushub.messaging.realtime;

import com.campushub.shared.security.AuthenticatedAccount;
import com.campushub.shared.security.BearerTokenAuthenticator;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.security.Principal;

/**
 * WebSocket security lives at the STOMP layer:
 * <ul>
 *   <li>CONNECT must carry {@code Authorization: Bearer <token>}; the same JWT +
 *       Redis registry check as REST, so a revoked session cannot connect.</li>
 *   <li>SUBSCRIBE is only allowed to the caller's own {@code /user/queue/**}.
 *       Spring rewrites it to a session-specific queue, so nobody can listen to
 *       another user's messages by guessing a topic name.</li>
 *   <li>SEND is only allowed to {@code /app/**} (application handlers that
 *       re-check conversation membership), never straight to the broker.</li>
 * </ul>
 */
@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final BearerTokenAuthenticator authenticator;

    public StompAuthChannelInterceptor(BearerTokenAuthenticator authenticator) {
        this.authenticator = authenticator;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        switch (command) {
            case CONNECT, STOMP -> accessor.setUser(authenticate(accessor));
            case SUBSCRIBE -> requireDestination(accessor, "/user/queue/");
            case SEND -> requireDestination(accessor, "/app/");
            default -> {
                // DISCONNECT / UNSUBSCRIBE / ACK etc. need no checks
            }
        }
        return message;
    }

    private Principal authenticate(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            throw new MessageDeliveryException("Missing bearer token");
        }

        AuthenticatedAccount account = authenticator.authenticate(header.substring(BEARER_PREFIX.length()))
                .orElseThrow(() -> new MessageDeliveryException("Invalid access token"));

        // getName() == accountId，SimpMessagingTemplate.convertAndSendToUser 按它路由
        return new UsernamePasswordAuthenticationToken(
                account,
                null,
                account.roles().stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList()
        );
    }

    private static void requireDestination(StompHeaderAccessor accessor, String prefix) {
        if (accessor.getUser() == null) {
            throw new MessageDeliveryException("Not authenticated");
        }
        String destination = accessor.getDestination();
        if (destination == null || !destination.startsWith(prefix)) {
            throw new MessageDeliveryException("Destination not allowed: " + destination);
        }
    }
}
