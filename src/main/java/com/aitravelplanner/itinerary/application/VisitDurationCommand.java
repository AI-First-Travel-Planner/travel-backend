package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.domain.VisitDurationCsv;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

/**
 * Lệnh nạp/xuất thời lượng (AC-F34.7), chạy rồi thoát — xem {@code .claude/rules/05-commands.md}. Là lệnh dòng lệnh vì
 * hệ thống chưa có vai trò admin: một API sẽ cho mọi tài khoản đổi dữ liệu thời lượng. Không đặt tham số ⇒ không làm gì.
 */
@Component
public class VisitDurationCommand implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(VisitDurationCommand.class);

    private final VisitDurationImportService service;
    private final ConfigurableApplicationContext context;
    private final String importFile;
    private final String exportFile;
    private final String destinationId;

    public VisitDurationCommand(VisitDurationImportService service, ConfigurableApplicationContext context,
                                @Value("${app.place-data.visit-durations.import-file:}") String importFile,
                                @Value("${app.place-data.visit-durations.export-file:}") String exportFile,
                                @Value("${app.place-data.visit-durations.destination-id:}") String destinationId) {
        this.service = service;
        this.context = context;
        this.importFile = importFile;
        this.exportFile = exportFile;
        this.destinationId = destinationId;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (importFile.isBlank() && exportFile.isBlank()) {
            return;
        }
        int exitCode = 0;
        try {
            if (!exportFile.isBlank()) {
                try (Writer writer = Files.newBufferedWriter(Path.of(exportFile), StandardCharsets.UTF_8)) {
                    UUID destination = destinationId.isBlank() ? null : UUID.fromString(destinationId);
                    log.info("Visit durations: exported {} places missing a verified duration",
                            service.exportMissing(writer, destination));
                }
            } else {
                try (Reader reader = Files.newBufferedReader(Path.of(importFile), StandardCharsets.UTF_8)) {
                    log.info("Visit durations: imported {} rows", service.importFile(reader, LocalDate.now()));
                }
            }
        } catch (VisitDurationCsv.InvalidFileException | IOException | IllegalArgumentException e) {
            // Thông báo chỉ có số dòng + tên cột; không nạp dòng nào
            log.error("Visit durations: nothing changed: {}", e.getMessage());
            exitCode = 1;
        }
        int code = exitCode;
        System.exit(SpringApplication.exit(context, () -> code));
    }
}
