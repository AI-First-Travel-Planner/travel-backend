package com.aitravelplanner.common.security;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.integrations.identity.IdentityProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * API stateless: không session, không form/basic login, không CSRF (client là app Android gửi Bearer token).
 * Đường dẫn công khai liệt kê ở {@link #PUBLIC_PATHS}; còn lại cần ID token hợp lệ.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    static final String[] PUBLIC_PATHS = {
            ApiPaths.HEALTH,
            "/error",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            ApiPaths.WEB_V1 + "/**",
            ApiPaths.LEGAL_PAGES + "/**",
            ApiPaths.SHARE_LINK_PAGE + "/**",
            ApiPaths.JOIN_LINK_PAGE + "/**",
            // Kho ảnh giả nhận tệp như Cloudinary: không có Bearer, kiểm bằng chữ ký (TASK-070)
            ApiPaths.MOCK_MEDIA + "/**"
    };

    @Bean
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, IdentityProvider identityProvider,
                                                      ApiAuthenticationEntryPoint entryPoint,
                                                      org.springframework.beans.factory.ObjectProvider<SessionGuard> sessions) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .requestMatchers(HttpMethod.GET, ApiPaths.ACCOUNT_LEGAL).permitAll()
                        .requestMatchers(HttpMethod.POST, ApiPaths.ACCOUNT_PASSWORD_RESET_REQUESTS).permitAll()
                        .requestMatchers(HttpMethod.POST, ApiPaths.ACCOUNT_SESSIONS).permitAll()
                        // Bắt tay WebSocket không gửi được Bearer: kiểm bằng vé một lần (realtime-api.md §2.2, TASK-202)
                        .requestMatchers(HttpMethod.GET, ApiPaths.REALTIME_SOCKET).permitAll()
                        .anyRequest().authenticated())
                .addFilterBefore(new BearerTokenAuthenticationFilter(identityProvider, sessions.getIfAvailable(() -> SessionGuard.NONE)),
                        AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
