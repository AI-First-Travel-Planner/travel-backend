package com.aitravelplanner.routing.application;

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
 * Lệnh {@code validate} / {@code load} bảng chặng liên tỉnh (TASK-035 FR-T035-2): một lượt chạy ứng dụng với
 * {@code app.intercity.command} và {@code app.intercity.file}, cùng cơ chế với lệnh nạp địa điểm (TASK-020). Mã thoát 0
 * khi đạt, khác 0 khi lỗi.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.intercity.command")
public class IntercityLegCommand {

    public static final int OK = 0;
    public static final int FAILED = 1;
    public static final int USAGE = 2;

    private static final Logger log = LoggerFactory.getLogger(IntercityLegCommand.class);

    /** Kết thúc tiến trình sau khi lệnh chạy xong. Test thay bằng bản không gọi {@code System.exit}. */
    @FunctionalInterface
    public interface Exit {
        void exit(int code);
    }

    @Bean
    @ConditionalOnMissingBean(Exit.class)
    Exit intercityCommandExit(ApplicationContext context) {
        return code -> System.exit(SpringApplication.exit(context, () -> code));
    }

    @Bean
    Runner intercityCommandRunner(IntercityLegLoadService service, Exit exit,
                                  @Value("${app.intercity.command}") String command,
                                  @Value("${app.intercity.file:}") String file) {
        return new Runner(service, exit, command, file);
    }

    static final class Runner implements ApplicationRunner, Ordered {
        private final IntercityLegLoadService service;
        private final Exit exit;
        private final String command;
        private final String file;

        Runner(IntercityLegLoadService service, Exit exit, String command, String file) {
            this.service = service;
            this.exit = exit;
            this.command = command;
            this.file = file;
        }

        @Override
        public void run(ApplicationArguments args) {
            exit.exit(IntercityLegCommand.run(service, command, file, System.out));
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }
    }

    static int run(IntercityLegLoadService service, String command, String file, PrintStream out) {
        if (!"validate".equals(command) && !"load".equals(command)) {
            out.println("app.intercity.command phải là validate hoặc load, nhận: " + command);
            return USAGE;
        }
        if (file == null || file.isBlank()) {
            out.println("thiếu app.intercity.file");
            return USAGE;
        }
        IntercityLegFile parsed;
        try (InputStream in = Files.newInputStream(Path.of(file))) {
            parsed = IntercityLegFile.read(in);
        } catch (IOException e) {
            out.println("LỖI · không đọc được tệp " + file + ": " + e.getMessage());
            return FAILED;
        }
        if ("validate".equals(command)) {
            List<String> issues = service.validate(parsed);
            issues.forEach(i -> out.println("LỖI · " + i));
            out.println(issues.isEmpty() ? "validate: đạt, " + parsed.legs().size() + " dòng"
                    : "validate: " + issues.size() + " lỗi");
            return issues.isEmpty() ? OK : FAILED;
        }
        try {
            IntercityLegLoadService.LoadResult r = service.load(parsed);
            r.warnings().forEach(w -> out.println("CẢNH BÁO · " + w));
            out.println("load intercity: " + r.fileRows() + " dòng từ tệp, " + r.computedRows()
                    + " dòng ô tô tính được, xoá " + r.deleted() + " dòng cũ");
            return OK;
        } catch (IntercityLegLoadService.LoadRejectedException e) {
            e.issues().forEach(i -> out.println("LỖI · " + i));
            out.println("load: từ chối, " + e.issues().size() + " lỗi, không ghi gì");
            return FAILED;
        } catch (RuntimeException e) {
            log.error("intercity load failed", e);
            out.println("load: lỗi khi ghi, không ghi gì: " + e.getMessage());
            return FAILED;
        }
    }
}
