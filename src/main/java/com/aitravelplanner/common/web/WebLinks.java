package com.aitravelplanner.common.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Địa chỉ đầy đủ của trang web công khai do Backend phục vụ. */
@Component
public class WebLinks {

    private final String baseUrl;

    public WebLinks(@Value("${app.community.web-base-url:http://localhost:8080}") String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    public String shareUrl(String page, String token) {
        return baseUrl + page + "/" + token;
    }
}
