package com.aitravelplanner.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Nhận hoặc sinh {@code X-Correlation-Id} ({@code _conventions.md} §5, rule 04):
 * trả lại trong header response, gắn MDC để mọi dòng log có id, và {@link #current()} cho envelope lỗi.
 * Chạy trước mọi filter khác (kể cả Spring Security) để lỗi xác thực cũng có id.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";

    private static final Pattern ACCEPTED = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = resolve(request.getHeader(HEADER));
        MDC.put(MDC_KEY, id);
        response.setHeader(HEADER, id);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /** Id của request đang xử lý; ngoài request (job nền, test thuần) sinh id mới. */
    public static String current() {
        String id = MDC.get(MDC_KEY);
        return id != null ? id : generate();
    }

    static String resolve(String incoming) {
        if (incoming != null && ACCEPTED.matcher(incoming).matches()) {
            return incoming;
        }
        return generate();
    }

    static String generate() {
        return "c-" + UUID.randomUUID();
    }
}
