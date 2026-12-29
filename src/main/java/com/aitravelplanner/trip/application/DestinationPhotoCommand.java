package com.aitravelplanner.trip.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Lệnh {@code validate} / {@code load} ảnh điểm đến (TASK-174 FR-T174-2, 3): một lượt chạy ứng dụng với
 * {@code app.destination-photos.command} và {@code app.destination-photos.file}, cùng cơ chế với lệnh nạp địa điểm
 * (TASK-020). Mã thoát 0 khi đạt, khác 0 khi lỗi.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.destination-photos.command")
public class DestinationPhotoCommand {

    public static final int OK = 0;
    public static final int FAILED = 1;
    public static final int USAGE = 2;

    private static final Logger log = LoggerFactory.getLogger(DestinationPhotoCommand.class);

    /** Kết thúc tiến trình sau khi lệnh chạy xong. Test thay bằng bản không gọi {@code System.exit}. */
    @FunctionalInterface
    public interface Exit {
        void exit(int code);
    }

    @Bean
    @ConditionalOnMissingBean(Exit.class)
    Exit destinationPhotoCommandExit(ApplicationContext context) {
        return code -> System.exit(SpringApplication.exit(context, () -> code));
    }

    @Bean
    Runner destinationPhotoCommandRunner(DestinationPhotoLoadService service, Exit exit,
                                         @Value("${app.destination-photos.command}") String command,
                                         @Value("${app.destination-photos.file:}") String file) {
        return new Runner(service, exit, command, file);
    }

    static final class Runner implements ApplicationRunner, Ordered {
        private final DestinationPhotoLoadService service;
        private final Exit exit;
        private final String command;
        private final String file;

        Runner(DestinationPhotoLoadService service, Exit exit, String command, String file) {
            this.service = service;
            this.exit = exit;
            this.command = command;
            this.file = file;
        }

        @Override
        public void run(ApplicationArguments args) {
            exit.exit(DestinationPhotoCommand.run(service, command, file, System.out));
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }
    }

    static int run(DestinationPhotoLoadService service, String command, String file, PrintStream out) {
        if (!"validate".equals(command) && !"load".equals(command)) {
            out.println("app.destination-photos.command phải là validate hoặc load, nhận: " + command);
            return USAGE;
        }
        if (file == null || file.isBlank()) {
            out.println("thiếu app.destination-photos.file");
            return USAGE;
        }
        DestinationPhotoFile parsed;
        try (InputStream in = Files.newInputStream(Path.of(file))) {
            parsed = DestinationPhotoFile.read(in);
        } catch (IOException e) {
            out.println("LỖI · không đọc được tệp " + file + ": " + e.getMessage());
            return FAILED;
        }
        if ("validate".equals(command)) {
            List<String> issues = service.validate(parsed);
            issues.forEach(i -> out.println("LỖI · " + i));
            out.println("validate: " + (issues.isEmpty() ? "đạt, " + parsed.photos().size() + " ảnh"
                    : issues.size() + " lỗi"));
            return issues.isEmpty() ? OK : FAILED;
        }
        if (service.storageIsTemporary()) {
            out.println("load: từ chối, kho ảnh đang là bản giả (đặt INTEGRATION_MEDIA=cloudinary)");
            return FAILED;
        }
        try {
            DestinationPhotoLoadService.LoadResult r = service.load(parsed);
            r.notDeleted().forEach(id -> out.println("CẢNH BÁO · chưa xoá được ở kho: " + id));
            out.println("load ảnh điểm đến: " + r.photosByDestination() + ", tải mới " + r.uploaded()
                    + ", xoá ở kho " + r.deleted());
            return OK;
        } catch (DestinationPhotoLoadService.LoadRejectedException e) {
            e.issues().forEach(i -> out.println("LỖI · " + i));
            out.println("load: từ chối, " + e.issues().size() + " lỗi, dữ liệu ảnh giữ nguyên");
            return FAILED;
        } catch (RuntimeException e) {
            log.error("destination photo load failed", e);
            out.println("load: lỗi, dữ liệu ảnh giữ nguyên: " + e.getMessage());
            return FAILED;
        }
    }
}
