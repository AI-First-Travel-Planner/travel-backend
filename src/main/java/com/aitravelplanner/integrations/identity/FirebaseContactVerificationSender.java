package com.aitravelplanner.integrations.identity;

import org.springframework.web.client.RestClient;

import java.time.Duration;

/** Khung cho test TASK-185; phần xử lý ở commit sau. */
public class FirebaseContactVerificationSender implements ContactVerificationSender {

    static final String PATH = "/v1/accounts:signInWithCustomToken";
    static final Duration CONNECT_TIMEOUT = Duration.ZERO;
    static final Duration READ_TIMEOUT = Duration.ZERO;

    public FirebaseContactVerificationSender(RestClient.Builder http, String apiKey) {
    }

    @Override
    public void send(String customToken) {
    }
}
