package io.unieats.notification;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.*;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.*;
import org.springframework.http.server.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.web.socket.handler.*;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

@Configuration
@EnableWebSocket
@EnableScheduling
public class Sockets extends TextWebSocketHandler implements WebSocketConfigurer, HandshakeInterceptor {
    private final ConcurrentMap<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final Notifications events;
    private final StringRedisTemplate redis;

    Sockets(Notifications events, StringRedisTemplate redis) {
        this.events = events;
        this.redis = redis;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // A short-lived, single-use ticket authenticates browsers and native clients.
        registry.addHandler(this, "/ws").addInterceptors(this).setAllowedOriginPatterns("*");
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest req, ServerHttpResponse res, WebSocketHandler handler,
            Map<String, Object> attrs) {
        String ticket = UriComponentsBuilder.fromUri(req.getURI()).build().getQueryParams().getFirst("ticket");
        if (ticket == null || !ticket.matches("[0-9a-f-]{36}"))
            return deny(res);
        String identity = redis.opsForValue().getAndDelete(Notifications.TICKET + ticket);
        if (identity == null)
            return deny(res);
        String[] parts = identity.split("/");
        attrs.put("role", parts[0]);
        attrs.put("user", Long.parseLong(parts[1]));
        attrs.put("shop", Long.parseLong(parts[2]));
        attrs.put("end", System.currentTimeMillis() + 3600000);
        return true;
    }

    private boolean deny(ServerHttpResponse res) {
        res.setStatusCode(org.springframework.http.HttpStatus.UNAUTHORIZED);
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest r, ServerHttpResponse s, WebSocketHandler h, Exception e) {
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 5000, 65536));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session.getId());
    }

    @Scheduled(fixedDelay = 60000)
    void expire() {
        sessions.values().forEach(s -> {
            if ((long) s.getAttributes().get("end") < System.currentTimeMillis())
                close(s);
        });
    }

    private void close(WebSocketSession s) {
        sessions.remove(s.getId());
        try {
            s.close();
        } catch (java.io.IOException ignored) {
        }
    }

    @Bean
    RedisMessageListenerContainer subscriptions(RedisConnectionFactory factory) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener((message, pattern) -> {
            String body = new String(message.getBody(), StandardCharsets.UTF_8);
            var e = events.read(body);
            sessions.values().forEach(s -> {
                var a = s.getAttributes();
                boolean deliver = "MERCHANT".equals(a.get("role"))
                        ? e.toMerchant() && (long) a.get("shop") == e.shopId()
                        : e.toStudent() && (long) a.get("user") == e.userId();
                if (deliver) {
                    try {
                        s.sendMessage(new TextMessage(body));
                    } catch (Exception failure) {
                        close(s);
                    }
                }
            });
        }, new ChannelTopic(Notifications.CHANNEL));
        return container;
    }
}
