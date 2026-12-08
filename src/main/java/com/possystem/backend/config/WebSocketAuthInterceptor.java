package com.possystem.backend.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.lang.NonNull;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Enforces JWT authentication and staff role authorization on STOMP CONNECT and SUBSCRIBE frames.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private final CustomJwtDecoder customJwtDecoder;
    private final JwtAuthenticationConverter jwtAuthenticationConverter;

    @Override
    public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        if (StompCommand.CONNECT.equals(accessor.getCommand())) {
            String rawToken = resolveBearerToken(accessor);
            if (rawToken == null || rawToken.isBlank()) {
                throw new AccessDeniedException("Missing WebSocket JWT authorization token");
            }
            try {
                Jwt jwt = customJwtDecoder.decode(rawToken);
                AbstractAuthenticationToken auth = jwtAuthenticationConverter.convert(jwt);
                if (!hasStaffAuthority(auth)) {
                    throw new AccessDeniedException("Insufficient privileges for POS WebSocket connection");
                }
                accessor.setUser(auth);
            } catch (AccessDeniedException ex) {
                throw ex;
            } catch (Exception ex) {
                log.warn("Rejected unauthenticated STOMP CONNECT: {}", ex.getMessage());
                throw new AccessDeniedException("Invalid or expired WebSocket JWT token");
            }
        } else if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())
                || StompCommand.SEND.equals(accessor.getCommand())) {
            if (!(accessor.getUser() instanceof Authentication auth) || !auth.isAuthenticated()) {
                throw new AccessDeniedException("Unauthenticated STOMP frame rejected");
            }
            String destination = accessor.getDestination();
            if (destination != null && (destination.startsWith("/topic/")
                    || destination.startsWith("/queue/")
                    || destination.startsWith("/app/")
                    || destination.startsWith("/user/"))) {
                if (!hasStaffAuthority(auth)) {
                    throw new AccessDeniedException("Insufficient privileges for POS WebSocket destination");
                }
            }
        }

        return message;
    }

    private boolean hasStaffAuthority(Authentication auth) {
        if (auth == null || auth.getAuthorities() == null) {
            return false;
        }
        return auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> "ROLE_ADMIN".equals(a)
                        || "ROLE_MANAGE".equals(a)
                        || "ROLE_EMPLOYEE".equals(a)
                        || "ADMIN".equals(a)
                        || "MANAGE".equals(a)
                        || "EMPLOYEE".equals(a));
    }

    private String resolveBearerToken(StompHeaderAccessor accessor) {
        String authHeader = firstNativeHeader(accessor, "authorization", "Authorization");
        if (authHeader != null && !authHeader.isBlank()) {
            return authHeader.regionMatches(true, 0, "Bearer ", 0, 7)
                    ? authHeader.substring(7).trim()
                    : authHeader.trim();
        }
        String passcode = firstNativeHeader(accessor, "passcode");
        if (passcode != null && !passcode.isBlank()) {
            return passcode.regionMatches(true, 0, "Bearer ", 0, 7)
                    ? passcode.substring(7).trim()
                    : passcode.trim();
        }
        return null;
    }

    private String firstNativeHeader(StompHeaderAccessor accessor, String... names) {
        for (String name : names) {
            List<String> values = accessor.getNativeHeader(name);
            if (values != null && !values.isEmpty()) {
                return values.get(0);
            }
        }
        return null;
    }
}
