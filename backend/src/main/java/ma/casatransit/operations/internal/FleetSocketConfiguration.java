package ma.casatransit.operations.internal;

import jakarta.servlet.http.HttpSession;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.socket.EnableWebSocketSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.messaging.access.intercept.MessageMatcherDelegatingAuthorizationManager;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
@EnableWebSocketSecurity
class FleetSocketConfiguration implements WebSocketMessageBrokerConfigurer {
    private static final String STAFF_SESSION = "casatransit.staff-session";
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final UserDetailsService staff;

    FleetSocketConfiguration(UserDetailsService staff) {
        this.staff = staff;
    }

    @Bean
    AuthorizationManager<Message<?>> fleetMessageAuthorization(MessageMatcherDelegatingAuthorizationManager.Builder inbound,
                                                                LiveFleet fleet) {
        return inbound
            .simpTypeMatchers(SimpMessageType.CONNECT).hasAuthority("RUN_READ")
            .simpTypeMatchers(SimpMessageType.DISCONNECT, SimpMessageType.UNSUBSCRIBE, SimpMessageType.HEARTBEAT).authenticated()
            .simpSubscribeDestMatchers(LiveFleet.TOPIC_PREFIX + "{runId}" + LiveFleet.TOPIC_SUFFIX)
            .access((authentication, message) -> {
                String destination = SimpMessageHeaderAccessor.getDestination(message.getMessage().getHeaders());
                boolean allowed = false;
                if (hasRunRead(authentication.get()) && destination != null) {
                    try {
                        String id = destination.substring(LiveFleet.TOPIC_PREFIX.length(),
                            destination.length() - LiveFleet.TOPIC_SUFFIX.length());
                        allowed = fleet.isActive(UUID.fromString(id));
                    } catch (IllegalArgumentException invalid) {
                        allowed = false;
                    }
                }
                return new org.springframework.security.authorization.AuthorizationDecision(allowed);
            })
            .anyMessage().denyAll()
            .build();
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOriginPatterns("*").addInterceptors(new HandshakeInterceptor() {
            @Override
            public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                           WebSocketHandler handler, Map<String, Object> attributes) {
                if (!(request instanceof ServletServerHttpRequest servlet)) return false;
                HttpSession session = servlet.getServletRequest().getSession(false);
                if (session == null) return false;
                attributes.put(STAFF_SESSION, session);
                return true;
            }

            @Override
            public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler handler, Exception failure) {}
        });
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic/staff/runs");
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration transport) {
        transport.setSendTimeLimit(5000).setSendBufferSizeLimit(256 * 1024).setMessageSizeLimit(8192)
            .addDecoratorFactory(delegate -> new WebSocketHandlerDecorator(delegate) {
                @Override
                public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                    sessions.put(session.getId(), session);
                    try {
                        super.afterConnectionEstablished(session);
                    } catch (Exception failure) {
                        sessions.remove(session.getId());
                        throw failure;
                    }
                }

                @Override
                public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
                    sessions.remove(session.getId());
                    super.afterConnectionClosed(session, status);
                }
            });
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) return message;
                WebSocketSession socket = sessions.get(SimpMessageHeaderAccessor.getSessionId(message.getHeaders()));
                if (socket != null && mayReceive(socket)) return message;
                if (socket != null) {
                    try {
                        socket.close(CloseStatus.POLICY_VIOLATION);
                    } catch (java.io.IOException closed) {
                        sessions.remove(socket.getId());
                    }
                }
                return null;
            }
        });
    }

    private boolean mayReceive(WebSocketSession socket) {
        try {
            HttpSession session = (HttpSession) socket.getAttributes().get(STAFF_SESSION);
            if (session == null || !(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
                    instanceof SecurityContext context) || !hasRunRead(context.getAuthentication())) return false;
            var current = staff.loadUserByUsername(context.getAuthentication().getName());
            return current.isEnabled() && current.getAuthorities().stream().anyMatch(role -> "RUN_READ".equals(role.getAuthority()));
        } catch (IllegalStateException | org.springframework.security.core.userdetails.UsernameNotFoundException
                 | org.springframework.dao.DataAccessException unavailable) {
            return false;
        }
    }

    private static boolean hasRunRead(Authentication auth) {
        return auth != null && auth.isAuthenticated()
            && auth.getAuthorities().stream().anyMatch(authority -> "RUN_READ".equals(authority.getAuthority()));
    }
}
