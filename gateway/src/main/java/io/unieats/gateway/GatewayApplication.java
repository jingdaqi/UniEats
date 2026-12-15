package io.unieats.gateway;

import io.unieats.common.Tokens;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.*;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@SpringBootApplication
@RestController
public class GatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("service", "gateway", "status", "up");
    }

    @Bean
    RouteLocator routes(RouteLocatorBuilder builder, @Value("${USER_URL:http://localhost:8101}") String user,
            @Value("${MENU_URL:http://localhost:8102}") String menu,
            @Value("${ORDER_URL:http://localhost:8103}") String order,
            @Value("${NOTIFICATION_URL:http://localhost:8104}") String notifications) {
        return builder.routes().route("users", r -> r.path("/api/auth/**", "/api/user/**", "/media/**").uri(user))
                .route("menu", r -> r.path("/api/menu/**").uri(menu))
                .route("orders", r -> r.path("/api/orders", "/api/orders/**").uri(order))
                .route("notifications", r -> r.path("/api/notifications/**").uri(notifications))
                .route("sockets", r -> r.path("/ws").uri(notifications.replaceFirst("^http", "ws"))).build();
    }

    @Bean
    GlobalFilter authentication(@Value("${JWT_SECRET}") String secret) {
        var tokens = new Tokens(secret);
        var publicPaths = Set.of("/api/auth/login", "/api/auth/wechat", "/api/auth/register",
                "/api/orders/payments/wechat/notify");
        return (exchange, chain) -> {
            var request = exchange.getRequest();
            String path = request.getPath().value();
            boolean skip = (request.getMethod() == HttpMethod.GET && path.startsWith("/media/")) || path.equals("/ws")
                    || (request.getMethod() == HttpMethod.POST && publicPaths.contains(path));
            if (!skip) {
                try {
                    tokens.verifyBearer(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
                } catch (IllegalArgumentException ex) {
                    var response = exchange.getResponse();
                    response.setStatusCode(HttpStatus.UNAUTHORIZED);
                    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                    var bytes = "{\"message\":\"请重新登录\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    return response.writeWith(reactor.core.publisher.Mono.just(response.bufferFactory().wrap(bytes)));
                }
            }
            return chain
                    .filter(exchange.mutate().request(req -> req.headers(h -> h.remove("X-Service-Key"))).build());
        };
    }
}
