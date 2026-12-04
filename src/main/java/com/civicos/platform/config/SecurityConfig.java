package com.civicos.platform.config;

import com.civicos.platform.common.security.RateLimitFilter;
import com.civicos.platform.common.security.RateLimiter;
import com.civicos.platform.common.security.SecurityErrorWriter;
import com.civicos.platform.common.security.TokenAuthenticationFilter;
import com.civicos.platform.domain.account.application.AccountService;
import com.civicos.platform.domain.account.domain.Role;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.List;

/** Deny by default: a route is reachable only if it is listed here. */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_GET = {
            "/api/v1/status",
            "/api/v1/incidents/**",
            "/api/v1/departments/**",
            "/api/v1/news/latest",
            "/api/v1/news/edition/today",
            "/api/v1/projects/**",
            "/api/v1/fiscal-health/**",
            "/api/v1/report-categories",
            "/api/v1/wards",
            "/actuator/health/**",
            "/actuator/info",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/v3/api-docs/**"
    };

    private static final String[] PUBLIC_POST = {
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/rti/generate"
    };

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http,
                                           AccountService accountService,
                                           SecurityErrorWriter errorWriter,
                                           RateLimiter rateLimiter,
                                           @Value("${civicos.rate-limit.login:10}") int loginLimit,
                                           @Value("${civicos.rate-limit.register:5}") int registerLimit,
                                           @Value("${civicos.rate-limit.rti:5}") int rtiLimit,
                                           @Value("${civicos.rate-limit.report:5}") int reportLimit) throws Exception {
        RateLimitFilter rateLimitFilter = new RateLimitFilter(rateLimiter, errorWriter, List.of(
                RateLimitFilter.Limit.onPost("/api/v1/auth/login", loginLimit),
                RateLimitFilter.Limit.onPost("/api/v1/auth/register", registerLimit),
                RateLimitFilter.Limit.onPost("/api/v1/rti/generate", rtiLimit),
                RateLimitFilter.Limit.onPost("/api/v1/reports", reportLimit)));

        http
                // Callers authenticate with a bearer header, never a cookie, so CSRF does not apply
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                // After CORS, so the browser can read a 429; before any token or password work
                .addFilterAfter(rateLimitFilter, CorsFilter.class)
                .addFilterBefore(new TokenAuthenticationFilter(accountService), AnonymousAuthenticationFilter.class)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(errorWriter)
                        .accessDeniedHandler(errorWriter))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, PUBLIC_GET).permitAll()
                        .requestMatchers(HttpMethod.POST, PUBLIC_POST).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/me").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/logout").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/reports").hasRole(Role.CITIZEN.name())
                        .requestMatchers(HttpMethod.GET, "/api/v1/reports/mine").hasRole(Role.CITIZEN.name())
                        .requestMatchers(HttpMethod.GET, "/api/v1/reports/*").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/news/fetch", "/api/v1/news/edition/generate")
                        .hasRole(Role.ADMIN.name())
                        .requestMatchers("/api/v1/staff/**").hasAnyRole(Role.OFFICER.name(), Role.ADMIN.name())
                        .requestMatchers("/api/v1/admin/**", "/actuator/**").hasRole(Role.ADMIN.name())
                        .requestMatchers("/error").permitAll()
                        .anyRequest().denyAll());
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${civicos.cors.allowed-origins:http://localhost:5173}") List<String> allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE"));
        config.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, "X-Trace-Id",
                "Idempotency-Key"));
        config.setExposedHeaders(List.of("X-Trace-Id"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
