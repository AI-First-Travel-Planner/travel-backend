package com.aitravelplanner.realtime.api;

import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.ErrorResponseWriter;
import com.aitravelplanner.realtime.application.RealtimeConnection;
import com.aitravelplanner.realtime.application.RealtimeSessionCheck;
import com.aitravelplanner.realtime.application.RealtimeSessions;
import com.aitravelplanner.realtime.application.RealtimeTickets;
import com.aitravelplanner.realtime.application.RealtimeTickets.Grant;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.websocket.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.adapter.NativeWebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

/**
 * Bắt tay và nhận khung của App ({@code realtime-api.md} v0.1 §2.2, §3, TASK-202). Vé được đổi và phiên được kiểm trước
 * {@code 101}. App chỉ gửi {@code ping}; khung khác bị bỏ qua. Không log vé, URI hay khung; {@code WebSocketSession} in
 * ra có URI nên cũng không log.
 */
@Component
public class RealtimeSocketHandler extends TextWebSocketHandler implements HandshakeInterceptor {

    static final String TICKET = "ticket";
    private static final String GRANT = RealtimeSocketHandler.class.getName() + ".GRANT";
    private static final String CONNECTION = RealtimeSocketHandler.class.getName() + ".CONNECTION";
    private static final String TOMCAT_SEND_TIMEOUT = "org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT";
    private static final long SEND_TIMEOUT_MS = 5_000;
    private static final int RETRY_AFTER_SECONDS = 10;
    private static final int MAX_PING_CHARS = 256;
    private static final Logger log = LoggerFactory.getLogger(RealtimeSocketHandler.class);

    private final RealtimeTickets tickets;
    private final RealtimeSessionCheck check;
    private final RealtimeSessions sessions;
    private final ErrorResponseWriter errors;
    private final ObjectMapper json;

    public RealtimeSocketHandler(RealtimeTickets tickets, RealtimeSessionCheck check, RealtimeSessions sessions,
                                 ErrorResponseWriter errors, ObjectMapper json) {
        this.tickets = tickets;
        this.check = check;
        this.sessions = sessions;
        this.errors = errors;
        this.json = json;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                                   Map<String, Object> attributes) throws IOException {
        HttpServletResponse http = ((ServletServerHttpResponse) response).getServletResponse();
        Optional<Grant> redeemed = tickets.redeem(
                ((ServletServerHttpRequest) request).getServletRequest().getParameter(TICKET));
        if (redeemed.isEmpty()) {
            return refuse(http, ErrorCode.AUTH_TOKEN_INVALID);
        }
        Grant grant = redeemed.get();
        switch (check.stateOf(grant.token(), grant.accountId())) {
            case SESSION_ENDED -> {
                return refuse(http, ErrorCode.AUTH_SESSION_REVOKED);
            }
            case ACCOUNT_GONE -> {
                return refuse(http, ErrorCode.ACCOUNT_NOT_REGISTERED);
            }
            case UNKNOWN -> {
                return refuse(http, ErrorCode.COMMON_SERVICE_UNAVAILABLE);
            }
            case ACTIVE -> { }
        }
        if (!sessions.hold(grant.accountId(), grant.deviceId())) {
            http.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(RETRY_AFTER_SECONDS));
            return refuse(http, ErrorCode.COMMON_RATE_LIMITED);
        }
        attributes.put(GRANT, grant);
        return true;
    }

    private boolean refuse(HttpServletResponse http, ErrorCode code) throws IOException {
        errors.write(http, code);
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler handler,
                               Exception exception) {
        // Bắt tay hỏng thì chỗ đã giữ tự hết hạn.
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(RealtimeConnection.MAX_FRAME_BYTES);
        Session tomcat = ((NativeWebSocketSession) session).getNativeSession(Session.class);
        if (tomcat != null) {
            tomcat.getUserProperties().put(TOMCAT_SEND_TIMEOUT, SEND_TIMEOUT_MS);
        }
        session.getAttributes().put(CONNECTION,
                sessions.open((Grant) session.getAttributes().remove(GRANT), new Wire(session)));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        RealtimeConnection connection = connection(session);
        if (connection == null) {
            return;
        }
        connection.seen();
        if (isPing(message.getPayload())) {
            connection.pong();
        }
    }

    private boolean isPing(String payload) {
        try {
            return payload.length() <= MAX_PING_CHARS && "ping".equals(json.readTree(payload).path("type").textValue());
        } catch (JsonProcessingException malformed) {
            return false;
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.debug("realtime transport error={}", exception.getClass().getSimpleName());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        RealtimeConnection connection = connection(session);
        if (connection != null) {
            connection.closedByPeer();
        }
    }

    private static RealtimeConnection connection(WebSocketSession session) {
        return (RealtimeConnection) session.getAttributes().get(CONNECTION);
    }

    private record Wire(WebSocketSession session) implements RealtimeConnection.Socket {

        @Override
        public void send(String frame) throws IOException {
            session.sendMessage(new TextMessage(frame));
        }

        @Override
        public void close(int code) {
            try {
                session.close(new CloseStatus(code));
            } catch (IOException | RuntimeException e) {
                log.debug("realtime close failed error={}", e.getClass().getSimpleName());
            }
        }
    }
}
