package com.aitravelplanner.trip.application;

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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-174 TC-11 · §7 — lệnh chạy như một lượt khởi động ứng dụng thật: mã thoát đúng, kho ảnh giả bị từ chối. */
@ExtendWith(OutputCaptureExtension.class)
class DestinationPhotoCommandIT {

    private static final PostgreSQLContainer<?> DB = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    private static final class ExitCalled extends RuntimeException {
        final int code;

        ExitCalled(int code) {
            super("exit " + code);
            this.code = code;
        }
    }

    @BeforeAll
    static void start() {
        DB.start();
    }

    @AfterAll
    static void stop() {
        DB.stop();
    }

    private static int runCommand(String command, String file) {
        try {
            new SpringApplicationBuilder(TravelBackendApplication.class)
                    .initializers(ctx -> ((GenericApplicationContext) ctx).registerBean("testPhotoCommandExit",
                            DestinationPhotoCommand.Exit.class, () -> code -> {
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
                            "--app.destination-photos.command=" + command,
                            "--app.destination-photos.file=" + file);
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

    @Test
    void tc11_exitCodes_mockStorageRejected_rowsUnchanged(@TempDir Path dir, CapturedOutput output)
            throws Exception {
        Path good = dir.resolve("photos.json");
        Files.writeString(good, DestinationPhotoFileTest.JSON.createObjectNode().set("photos",
                DestinationPhotoFileTest.JSON.createArrayNode()
                        .add(DestinationPhotoFileTest.photo("ha_noi", "A.jpg"))).toString());
        Path bad = dir.resolve("bad.json");
        Files.writeString(bad, Files.readString(good).replace("CC BY-SA 4.0", "CC BY-NC 4.0"));

        assertThat(runCommand("validate", good.toString())).isEqualTo(DestinationPhotoCommand.OK);
        assertThat(runCommand("validate", bad.toString())).isEqualTo(DestinationPhotoCommand.FAILED);
        assertThat(runCommand("import", good.toString())).isEqualTo(DestinationPhotoCommand.USAGE);
        assertThat(runCommand("load", "")).isEqualTo(DestinationPhotoCommand.USAGE);

        JdbcTemplate jdbc = new JdbcTemplate(
                new DriverManagerDataSource(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword()));
        jdbc.update("INSERT INTO destination_photo (destination_id, position, public_id, width, height, author, "
                + "license, source_url) SELECT id, 0, 'afp-dev/destinations/cu', 1600, 900, 'Tác giả cũ', "
                + "'Public domain', 'https://commons.wikimedia.org/wiki/File:Cu.jpg' FROM destination "
                + "WHERE code = 'ha_noi'");
        List<Map<String, Object>> before = jdbc.queryForList("SELECT * FROM destination_photo");
        assertThat(before).hasSize(1);

        assertThat(runCommand("load", good.toString())).isEqualTo(DestinationPhotoCommand.FAILED);

        assertThat(output).contains("load: từ chối, kho ảnh đang là bản giả");
        assertThat(jdbc.queryForList("SELECT * FROM destination_photo")).isEqualTo(before);
    }
}
