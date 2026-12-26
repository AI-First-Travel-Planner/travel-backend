package com.aitravelplanner.place.application;

import com.aitravelplanner.TravelBackendApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TASK-020 · FR-T020-6, AC-T020-7 — lệnh chạy như một lượt khởi động ứng dụng thật: mã thoát đúng, job đang chạy của
 * máy chủ không bị đánh {@code failed}, không seed tài khoản mock. TASK-115 TC-14 · §7 — {@code load-photos} từ chối
 * kho ảnh giả.
 */
@ExtendWith(OutputCaptureExtension.class)
class PlaceDataCommandIT {

    private static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    private static JdbcTemplate jdbc;
    private static Path validFile;
    private static Path invalidFile;

    /** Thay {@code System.exit}: ghi mã thoát rồi dừng lượt khởi động bằng ngoại lệ. */
    static final class ExitCalled extends RuntimeException {
        final int code;

        ExitCalled(int code) {
            super("exit " + code);
            this.code = code;
        }
    }

    @BeforeAll
    static void start(@TempDir Path dir) throws Exception {
        DB.start();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword()));
        validFile = dir.resolve("ha_noi.json");
        try (InputStream in = PlaceDataCommandIT.class.getResourceAsStream("/places/ha_noi-sample.json")) {
            Files.copy(in, validFile);
        }
        invalidFile = dir.resolve("ha_noi-bad.json");
        Files.writeString(invalidFile, Files.readString(validFile).replace("\"amountVnd\": 70000", "\"amountVnd\": -1"));
    }

    @AfterAll
    static void stop() {
        DB.stop();
    }

    private static int runCommand(String command, Path file) {
        try {
            new SpringApplicationBuilder(TravelBackendApplication.class)
                    .initializers(ctx -> ((GenericApplicationContext) ctx).registerBean("testPlaceCommandExit",
                            PlaceDataCommand.Exit.class, () -> code -> {
                                throw new ExitCalled(code);
                            }, bd -> bd.setPrimary(true)))
                    // tham số dòng lệnh: ưu tiên cao hơn application.yaml và .env, không chạm CSDL dev
                    .run("--spring.datasource.url=" + DB.getJdbcUrl(),
                            "--spring.datasource.username=" + DB.getUsername(),
                            "--spring.datasource.password=" + DB.getPassword(),
                            "--server.port=0",
                            "--app.integration.identity.mode=mock",
                            "--app.integration.ai.mode=mock",
                            "--app.integration.media.mode=mock",
                            "--app.places.command=" + command,
                            "--app.places.file=" + file);
        } catch (RuntimeException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof ExitCalled exit) {
                    return exit.code;
                }
            }
            throw e;
        }
        throw new AssertionError("lệnh chạy xong mà không gọi exit");
    }

    private static int count(String sql) {
        Integer n = jdbc.queryForObject(sql, Integer.class);
        return n == null ? 0 : n;
    }

    @Test
    void exitCodes_andRunningJobUntouched() {
        // lượt đầu: Flyway tạo schema; validate không ghi bảng địa điểm
        assertThat(runCommand("validate", validFile)).isEqualTo(PlaceDataCommand.OK);
        assertThat(count("SELECT count(*) FROM public.place")).isZero();
        assertThat(count("SELECT count(*) FROM public.account")).as("không seed tài khoản mock").isZero();

        UUID account = UUID.randomUUID();
        UUID trip = UUID.randomUUID();
        UUID job = UUID.randomUUID();
        jdbc.update("INSERT INTO account (id, firebase_uid, email, email_verification, sign_in_methods, created_at, "
                + "updated_at) VALUES (?, 'cmd-it', 'cmd-it@example.invalid', 'verified', ARRAY['google'], now(), now())",
                account);
        jdbc.update("INSERT INTO trip (id, account_id, start_date, end_date, budget_vnd, timezone, created_at, "
                + "updated_at) VALUES (?, ?, current_date + 10, current_date + 11, 5000000, 'Asia/Ho_Chi_Minh', now(), "
                + "now())", trip, account);
        jdbc.update("INSERT INTO plan_job (id, trip_id, kind, status, created_at, started_at) VALUES (?, ?, 'initial', "
                + "'running', now(), now())", job, trip);

        assertThat(runCommand("validate", invalidFile)).isEqualTo(PlaceDataCommand.FAILED);
        assertThat(runCommand("load", invalidFile)).isEqualTo(PlaceDataCommand.FAILED);
        assertThat(count("SELECT count(*) FROM public.place")).isZero();

        assertThat(runCommand("load", validFile)).isEqualTo(PlaceDataCommand.OK);
        assertThat(count("SELECT count(*) FROM public.place")).isEqualTo(4);

        assertThat(runCommand("import", validFile)).isEqualTo(PlaceDataCommand.USAGE);

        assertThat(jdbc.queryForObject("SELECT status FROM plan_job WHERE id = ?", String.class, job))
                .isEqualTo("running");
        assertThat(count("SELECT count(*) FROM public.account")).isEqualTo(1);
    }

    @Test
    void tc14_loadPhotos_mockStorage_rejected_rowsUnchanged(@TempDir Path dir, CapturedOutput output)
            throws Exception {
        Path photos = dir.resolve("ha_noi-photos.json");
        Files.writeString(photos, """
                {"destination": "ha_noi", "photos": [{
                  "sourceRef": "%s",
                  "imageUrl": "https://upload.wikimedia.org/wikipedia/commons/a/a1/A.jpg",
                  "author": "Tác giả A",
                  "license": "CC BY-SA 4.0",
                  "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0",
                  "sourceUrl": "https://commons.wikimedia.org/wiki/File:A.jpg"
                }]}
                """.formatted(PlacePhotoFileTest.REF));
        try {
            assertThat(runCommand("load", validFile)).isEqualTo(PlaceDataCommand.OK);
            assertThat(runCommand("validate-photos", photos)).as("tệp ảnh đúng").isEqualTo(PlaceDataCommand.OK);
            jdbc.update("INSERT INTO place_photo (place_id, position, public_id, width, height, author) "
                    + "SELECT id, 0, 'afp-dev/places/cu', 40, 30, 'Tác giả cũ' FROM place WHERE source_ref = ?",
                    PlacePhotoFileTest.REF);
            List<Map<String, Object>> before = jdbc.queryForList("SELECT * FROM place_photo");
            assertThat(before).hasSize(1);

            assertThat(runCommand("load-photos", photos)).isEqualTo(PlaceDataCommand.FAILED);

            assertThat(output).contains("load-photos: từ chối, kho ảnh đang là bản giả");
            assertThat(jdbc.queryForList("SELECT * FROM place_photo")).isEqualTo(before);
        } finally {
            jdbc.update("DELETE FROM place");
        }
    }
}
