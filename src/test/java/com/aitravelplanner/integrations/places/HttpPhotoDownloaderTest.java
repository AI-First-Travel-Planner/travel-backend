package com.aitravelplanner.integrations.places;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** TASK-115 TC-13 · §6 — ngưỡng 10 MB khi tải ảnh, máy chủ HTTP giả tại chỗ. */
class HttpPhotoDownloaderTest {

    private static final int TEN_MB = 10 * 1024 * 1024;

    private final HttpPhotoDownloader downloader = new HttpPhotoDownloader();
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String serve(int size) {
        server.createContext("/a.jpg", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "image/jpeg");
            exchange.sendResponseHeaders(200, size);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(new byte[size]);
            }
        });
        return "http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort()
                + "/a.jpg";
    }

    @Test
    void tc13_exactly10Mb_accepted() {
        assertThat(downloader.download(serve(TEN_MB))).hasSize(TEN_MB);
    }

    @Test
    void tc13_over10Mb_rejected() {
        String url = serve(TEN_MB + 1);

        assertThatThrownBy(() -> downloader.download(url))
                .isInstanceOf(PhotoDownloader.DownloadException.class)
                .hasMessageContaining("quá 10 MB");
    }
}
