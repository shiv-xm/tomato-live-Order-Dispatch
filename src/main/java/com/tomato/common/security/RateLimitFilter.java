package com.tomato.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.common.response.ApiErrorResponse;
import com.tomato.config.TomatoProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Optional fixed-window Redis rate limiter (enabled via RATE_LIMIT_ENABLED=true).
 * Registered solely inside Spring Security's filter chain (not as a servlet @Component)
 * so it runs exactly once per request, after JWT authentication.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final TomatoProperties.RateLimit config;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(
            TomatoProperties properties,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper
    ) {
        this.config = properties.rateLimit();
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (config == null || !config.enabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        String method = request.getMethod();
        int limit = resolveLimit(method, path);
        if (limit <= 0) {
            filterChain.doFilter(request, response);
            return;
        }

        String bucketKey = buildKey(request, path);
        try {
            Long count = redisTemplate.opsForValue().increment(bucketKey);
            if (count != null && count == 1L) {
                redisTemplate.expire(bucketKey, Duration.ofSeconds(65));
            }
            if (count != null && count > limit) {
                response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setHeader("Retry-After", "60");
                objectMapper.writeValue(response.getOutputStream(), ApiErrorResponse.of(
                        HttpStatus.TOO_MANY_REQUESTS.value(),
                        "RATE_LIMIT_EXCEEDED",
                        "Too many requests; please retry shortly",
                        path,
                        List.of()
                ));
                return;
            }
        } catch (Exception e) {
            // Fail open on Redis blips so rate limiting never causes a full outage
            log.warn("Rate limiter check failed on {}: {}", path, e.getMessage());
        }

        filterChain.doFilter(request, response);
    }

    private int resolveLimit(String method, String path) {
        if ("POST".equalsIgnoreCase(method) && path.startsWith("/api/auth/")) {
            return config.authPerMinute();
        }
        if ("POST".equalsIgnoreCase(method) && "/api/orders".equals(path)) {
            return config.ordersPerMinute();
        }
        if ("POST".equalsIgnoreCase(method) && path.matches("^/api/riders/[^/]+/location$")) {
            return config.locationPerMinute();
        }
        return 0;
    }

    private String buildKey(HttpServletRequest request, String path) {
        long minuteWindow = Instant.now().getEpochSecond() / 60;
        String subject = resolveSubject(request);
        String bucket = path.startsWith("/api/auth/") ? "auth"
                : "/api/orders".equals(path) ? "orders" : "location";
        return "rl:" + bucket + ":" + subject + ":" + minuteWindow;
    }

    private String resolveSubject(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId().toString();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
