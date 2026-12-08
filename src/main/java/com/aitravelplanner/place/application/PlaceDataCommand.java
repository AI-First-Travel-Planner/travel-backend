package com.aitravelplanner.place.application;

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

/**
 * Lệnh {@code validate} / {@code load} dữ liệu địa điểm (TASK-020 FR-T020-6): một lượt chạy ứng dụng với
 * {@code app.places.command} và {@code app.places.file}. Chạy ở {@link ApplicationRunner} ưu tiên cao nhất rồi kết thúc
 * tiến trình trước {@code ApplicationReadyEvent} ⇒ {@code PlanJobRecovery.recover} và {@code MockAccountSeeder} không
 * chạy (AC-T020-7). Mã thoát 0 khi đạt, khác 0 khi lỗi.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.places.command")
public class PlaceDataCommand {

    public static final int OK = 0;
    public static final int FAILED = 1;
    public static final int USAGE = 2;

    private static final Logger log = LoggerFactory.getLogger(PlaceDataCommand.class);

    /** Kết thúc tiến trình sau khi lệnh chạy xong. Test thay bằng bản không gọi {@code System.exit}. */
    @FunctionalInterface
    public interface Exit {
        void exit(int code);
    }

    @Bean
    @ConditionalOnMissingBean(Exit.class)
    Exit placeCommandExit(ApplicationContext context) {
        return code -> System.exit(SpringApplication.exit(context, () -> code));
    }

    @Bean
    Runner placeCommandRunner(PlaceLoadService service, Exit exit,
                              @Value("${app.places.command}") String command,
                              @Value("${app.places.file:}") String file) {
        return new Runner(service, exit, command, file);
    }

    /** Chạy trước mọi {@link ApplicationRunner} khác (vd {@code MockAccountSeeder}). */
    static final class Runner implements ApplicationRunner, Ordered {
        private final PlaceLoadService service;
        private final Exit exit;
        private final String command;
        private final String file;

        Runner(PlaceLoadService service, Exit exit, String command, String file) {
            this.service = service;
            this.exit = exit;
            this.command = command;
            this.file = file;
        }

        @Override
        public void run(ApplicationArguments args) {
            exit.exit(PlaceDataCommand.run(service, command, file, System.out));
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }
    }

    static int run(PlaceLoadService service, String command, String file, PrintStream out) {
        if (!"validate".equals(command) && !"load".equals(command)) {
            out.println("app.places.command phải là validate hoặc load, nhận: " + command);
            return USAGE;
        }
        if (file == null || file.isBlank()) {
            out.println("thiếu app.places.file");
            return USAGE;
        }
        PlaceFile parsed;
        try (InputStream in = Files.newInputStream(Path.of(file))) {
            parsed = PlaceFile.read(in);
        } catch (PlaceFile.ParseException e) {
            out.println("LỖI · " + e.location() + " · " + e.getMessage());
            return FAILED;
        } catch (IOException e) {
            out.println("LỖI · không mở được tệp " + file + ": " + e.getMessage());
            return FAILED;
        }

        if ("validate".equals(command)) {
            PlaceLoadService.ValidateResult r = service.validate(parsed);
            r.errors().forEach(i -> out.println("LỖI · " + i));
            r.coverage().lines().forEach(out::println);
            out.println(r.ok() ? "validate: đạt" : "validate: " + r.errors().size() + " lỗi");
            return r.ok() ? OK : FAILED;
        }
        try {
            PlaceLoadService.LoadResult r = service.load(parsed);
            r.coverage().lines().forEach(out::println);
            out.println("load " + r.destination() + ": thêm " + r.inserted() + ", cập nhật " + r.updated() + ", xoá "
                    + r.deleted() + ", ẩn " + r.retired());
            return OK;
        } catch (PlaceLoadService.LoadRejectedException e) {
            e.issues().forEach(i -> out.println("LỖI · " + i));
            out.println("load: từ chối, " + e.issues().size() + " lỗi, không ghi gì");
            return FAILED;
        } catch (RuntimeException e) {
            log.error("place load failed", e);
            out.println("load: lỗi khi ghi, không ghi gì: " + e.getMessage());
            return FAILED;
        }
    }
}
