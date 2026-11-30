package com.aitravelplanner.common.api;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Khai báo Bearer token cho Swagger UI để thử API cần đăng nhập (nút "Authorize").
 * Ở chế độ {@code INTEGRATION_IDENTITY=mock}, nhập magic token như {@code mock:user-a} ({@code account-api.md} §5).
 * Chỉ ảnh hưởng tài liệu OpenAPI; quyền truy cập thật do {@code SecurityConfig} quyết định.
 */
@Configuration
public class OpenApiConfig {

    public static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI apiDocs() {
        return new OpenAPI()
                .components(new Components().addSecuritySchemes(BEARER_SCHEME, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .description("Firebase ID token. Chế độ mock: mock:user-a, mock:user-b, mock:google-new")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME));
    }
}
