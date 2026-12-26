package com.aitravelplanner.integrations.places;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Tải ảnh qua HTTPS, không theo chuyển hướng. Trang nguồn báo gọi quá nhanh ({@code 429}, {@code 503}) ⇒ chờ theo
 * {@code Retry-After} (tối đa 60 giây) rồi thử lại.
 */
@Component
public class HttpPhotoDownloader implements PhotoDownloader {

    private static final int ATTEMPTS = 4;
    private static final long DEFAULT_WAIT_SECONDS = 10;
    private static final long MAX_WAIT_SECONDS = 60;

    @Override
    public byte[] download(String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
                .header("User-Agent", "place-photo-loader/1.0").GET().build();
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
            for (int attempt = 1; ; attempt++) {
                HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream body = response.body()) {
                    int code = response.statusCode();
                    if (code == 200) {
                        return read(url, response, body);
                    }
                    if ((code != 429 && code != 503) || attempt == ATTEMPTS) {
                        throw new DownloadException("tải ảnh lỗi HTTP " + code + ": " + url);
                    }
                }
                Thread.sleep(Duration.ofSeconds(waitSeconds(response)));
            }
        } catch (IOException e) {
            throw new DownloadException("tải ảnh lỗi " + e.getClass().getSimpleName() + ": " + url);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DownloadException("bị ngắt khi tải ảnh: " + url);
        }
    }

    private static byte[] read(String url, HttpResponse<InputStream> response, InputStream body) throws IOException {
        if (!response.headers().firstValue("Content-Type").orElse("").startsWith("image/")) {
            throw new DownloadException("không phải ảnh: " + url);
        }
        byte[] bytes = body.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw new DownloadException("ảnh quá 10 MB: " + url);
        }
        return bytes;
    }

    private static long waitSeconds(HttpResponse<?> response) {
        try {
            long seconds = response.headers().firstValue("Retry-After").map(Long::parseLong)
                    .orElse(DEFAULT_WAIT_SECONDS);
            return Math.clamp(seconds, 1, MAX_WAIT_SECONDS);
        } catch (NumberFormatException e) {
            return DEFAULT_WAIT_SECONDS;
        }
    }
}
