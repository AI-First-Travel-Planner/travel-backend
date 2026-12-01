package com.aitravelplanner.integrations.identity;

/** IdP không thực hiện được thao tác quản trị (xoá danh tính) — lỗi mạng hoặc lỗi phía IdP. Không chứa dữ liệu người dùng. */
public class IdentityUnavailableException extends RuntimeException {

    public IdentityUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
