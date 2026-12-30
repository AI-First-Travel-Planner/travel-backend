package com.aitravelplanner.realtime.api;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.ErrorResponseWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.HttpRequestHandler;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;

import java.util.List;
import java.util.Map;

/**
 * Gắn WebSocket vào đúng một đường dẫn (TASK-202, ADR-E14). Không dùng {@code @EnableWebSocket}: nó thêm một
 * {@code TaskScheduler} rỗng, làm Boot không tạo bộ lịch chung của các job nền.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class RealtimeWebSocketConfig {

    private static final Logger log = LoggerFactory.getLogger(RealtimeWebSocketConfig.class);

    @Bean
    public WebSocketHttpRequestHandler realtimeUpgrade(RealtimeSocketHandler handler) {
        WebSocketHttpRequestHandler upgrade = new WebSocketHttpRequestHandler(handler);
        upgrade.setHandshakeInterceptors(List.of(handler));
        return upgrade;
    }

    @Bean
    public SimpleUrlHandlerMapping realtimeSocketMapping(WebSocketHttpRequestHandler realtimeUpgrade,
                                                         ErrorResponseWriter errors) {
        // Lỗi bắt tay của Spring mang cả URI có vé trong thông điệp, nên không để ra bộ xử lý lỗi chung.
        HttpRequestHandler safe = (request, response) -> {
            try {
                realtimeUpgrade.handleRequest(request, response);
            } catch (Exception e) {
                log.warn("realtime handshake failed error={}", e.getClass().getSimpleName());
                if (!response.isCommitted()) {
                    errors.write(response, ErrorCode.COMMON_INTERNAL_ERROR);
                }
            }
        };
        return new SimpleUrlHandlerMapping(Map.of(ApiPaths.REALTIME_SOCKET, safe), 1);
    }
}
