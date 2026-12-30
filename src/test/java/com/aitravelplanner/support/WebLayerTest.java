package com.aitravelplanner.support;

import com.aitravelplanner.TravelBackendApplication;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Nạp toàn bộ ứng dụng qua MockMvc (filter, Spring Security, interceptor, advice) với Postgres/PostGIS thật
 * trong Testcontainers. Identity và AI luôn ở chế độ mock, tài khoản mock được seed lúc khởi động.
 * Cần Docker đang chạy. Mọi test dùng annotation này chung một context và một container.
 *
 * <p>TASK-003 thay cách loại CSDL của TASK-002: từ TASK-003 tầng web phụ thuộc bảng {@code account}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(classes = {TravelBackendApplication.class, PostgisContainerConfig.class})
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.integration.identity.mode=mock",
        "app.integration.ai.mode=mock",
        "app.legal.terms-version=mock-1",
        // TASK-069: đẩy giả; bộ gửi chạy một lần lúc khởi động rồi nghỉ, test gọi PushDispatcher.dispatch() trực tiếp
        "app.integration.push.mode=mock",
        "app.notification.push-dispatch-delay-ms=3600000",
        // TASK-070: kho ảnh và kiểm nội dung giả; bộ hỏi, bộ xoá, bộ dọn nghỉ, test gọi trực tiếp với mốc thời gian
        "app.integration.media.mode=mock",
        "app.integration.media.moderation=mock",
        "app.media.moderation-poll-delay-ms=3600000",
        "app.media.store-deletion-delay-ms=3600000",
        "app.media.cleanup-delay-ms=3600000",
        // TASK-184: bộ xoá danh tính nghỉ, test gọi trực tiếp với mốc thời gian
        "app.account.identity-deletion-delay-ms=3600000",
        // TASK-073: bộ quét quá hạn và bộ dọn của La Cà nghỉ, test gọi trực tiếp với mốc thời gian
        "app.assistant.sweep-delay-ms=3600000",
        "app.assistant.cleanup-delay-ms=3600000"
})
public @interface WebLayerTest {
}
