package io.unieats.common;

import jakarta.servlet.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
public class RequestIdentity implements WebMvcConfigurer {
    private final Tokens tokens;
    private final byte[] internalKey;

    public RequestIdentity(@Value("${JWT_SECRET}") String jwtSecret, @Value("${SERVICE_KEY}") String serviceKey) {
        this.tokens = new Tokens(jwtSecret);
        this.internalKey = serviceKey.getBytes(StandardCharsets.UTF_8);
        if (internalKey.length < 32)
            throw new IllegalArgumentException("SERVICE_KEY requires at least 32 bytes");
    }

    @Bean
    public Tokens tokens() {
        return tokens;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AsyncHandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                Actor.clear();
                try {
                    Actor.bind(tokens.verifyBearer(request.getHeader("Authorization")));
                } catch (IllegalArgumentException ex) {
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, ex.getMessage());
                }
                return true;
            }

            @Override
            public void afterCompletion(HttpServletRequest r, HttpServletResponse s, Object h, Exception e) {
                Actor.clear();
            }

            @Override
            public void afterConcurrentHandlingStarted(HttpServletRequest r, HttpServletResponse s, Object h) {
                Actor.clear();
            }
        }).addPathPatterns("/api/**").excludePathPatterns("/api/auth/login", "/api/auth/wechat", "/api/auth/register",
                "/api/orders/payments/wechat/notify");
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                String supplied = request.getHeader("X-Service-Key");
                if (supplied == null
                        || !MessageDigest.isEqual(internalKey, supplied.getBytes(StandardCharsets.UTF_8)))
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "内部服务身份无效");
                return true;
            }
        }).addPathPatterns("/internal/**");
    }
}
