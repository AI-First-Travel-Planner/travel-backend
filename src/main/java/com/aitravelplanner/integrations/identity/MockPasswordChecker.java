package com.aitravelplanner.integrations.identity;

/** Kiểm theo mật khẩu mà {@link MockIdentityProvider} đang giữ (TASK-044 FR-T044-12). */
public class MockPasswordChecker implements PasswordChecker {

    private final MockIdentityProvider identities;

    public MockPasswordChecker(MockIdentityProvider identities) {
        this.identities = identities;
    }

    @Override
    public boolean check(String email, String password) {
        return identities.checkPassword(email, password);
    }
}
