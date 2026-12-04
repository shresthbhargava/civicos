package com.civicos.platform.common.security;

import com.civicos.platform.common.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Limits how often one client address may call a route.
 * Not a component: it belongs only to the security chain.
 */
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter rateLimiter;
    private final SecurityErrorWriter errorWriter;
    private final List<Limit> limits;

    /** A POST route and the attempts one client address may make on it each minute. */
    public record Limit(String path, RequestMatcher matcher, int perMinute) {

        // Matches the decoded path as Spring MVC does, so an encoded spelling counts too
        public static Limit onPost(String path, int perMinute) {
            return new Limit(path,
                    PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, path),
                    perMinute);
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        for (Limit limit : limits) {
            // Behind a proxy, server.forward-headers-strategy makes this the client's address
            if (limit.matcher().matches(request)
                    && !rateLimiter.tryAcquire(limit.path() + " " + request.getRemoteAddr(), limit.perMinute())) {
                errorWriter.write(request, response, ErrorCode.RATE_LIMITED);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }
}
