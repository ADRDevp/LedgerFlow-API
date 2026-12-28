package com.adrdevp.ledgerflow.security;

import com.adrdevp.ledgerflow.common.ClientIpResolver;
import com.adrdevp.ledgerflow.common.exception.GlobalExceptionHandler;
import com.adrdevp.ledgerflow.config.LedgerFlowProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RateLimitingFilter extends OncePerRequestFilter {

    private static final String HEADER_LIMIT = "X-RateLimit-Limit";
    private static final String HEADER_REMAINING = "X-RateLimit-Remaining";

    private final RateLimiterService rateLimiterService;
    private final ClientIpResolver clientIpResolver;
    private final LedgerFlowProperties properties;
    private final ObjectMapper objectMapper;

    public RateLimitingFilter(
            RateLimiterService rateLimiterService,
            ClientIpResolver clientIpResolver,
            LedgerFlowProperties properties,
            ObjectMapper objectMapper
    ) {
        this.rateLimiterService = rateLimiterService;
        this.clientIpResolver = clientIpResolver;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        if (!isEnabled() || !shouldLimit(request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        String clientIp = clientIpResolver.resolve(request);
        String ipKey = clientIp != null ? clientIp : "unknown";

        String bucketKey;
        int limit;
        if (path.startsWith("/api/v1/auth/")) {
            bucketKey = "rl:auth:" + ipKey;
            limit = properties.rateLimit().authRequestsPerMinute() > 0
                    ? properties.rateLimit().authRequestsPerMinute()
                    : 15;
        } else {
            String identity = resolveAuthenticatedUserIdOrIp(ipKey);
            bucketKey = "rl:api:" + identity;
            limit = properties.rateLimit().generalRequestsPerMinute() > 0
                    ? properties.rateLimit().generalRequestsPerMinute()
                    : 100;
        }

        RateLimiterService.RateLimitDecision decision = rateLimiterService.check(bucketKey, limit);
        response.setHeader(HEADER_LIMIT, String.valueOf(decision.limit()));
        response.setHeader(HEADER_REMAINING, String.valueOf(decision.remaining()));

        if (!decision.allowed()) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(decision.retryAfterSeconds()));
            ProblemDetail problem = GlobalExceptionHandler.buildProblem(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too Many Requests",
                    "Rate limit exceeded. Please retry after " + decision.retryAfterSeconds() + " seconds.",
                    "RATE_LIMIT_EXCEEDED",
                    request
            );
            problem.setProperty("retryAfterSeconds", decision.retryAfterSeconds());
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), problem);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean shouldLimit(String path) {
        return path != null && path.startsWith("/api/v1/") && !"/api/v1/health".equals(path);
    }

    private String resolveAuthenticatedUserIdOrIp(String fallbackIp) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return user.id().toString();
        }
        return fallbackIp;
    }

    private boolean isEnabled() {
        return properties.rateLimit() == null || properties.rateLimit().enabled();
    }
}
