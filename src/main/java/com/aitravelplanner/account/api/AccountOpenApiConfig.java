package com.aitravelplanner.account.api;

import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Configuration;

/**
 * Ẩn tham số {@link CurrentAccount} khỏi tài liệu OpenAPI: tài khoản luôn tra từ token, không phải tham số
 * client gửi (R-03), nên Swagger UI không được hiện ô nhập cho nó.
 */
@Configuration
public class AccountOpenApiConfig {

    static {
        SpringDocUtils.getConfig().addAnnotationsToIgnore(CurrentAccount.class);
    }
}
