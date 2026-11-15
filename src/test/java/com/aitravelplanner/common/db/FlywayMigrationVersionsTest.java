package com.aitravelplanner.common.db;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BUG-002 · Mỗi version Flyway chỉ có đúng một file migration. Hai file cùng {@code V4} (khác mô tả) không gây xung đột
 * git nhưng làm Flyway từ chối khởi động. Test này chạy không cần Docker để bắt lỗi sớm.
 */
class FlywayMigrationVersionsTest {

    private static final Pattern VERSIONED = Pattern.compile("^V([0-9][0-9_.]*)__.+\\.sql$");

    @Test
    void everyVersionHasExactlyOneMigration() throws Exception {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/*.sql");
        assertThat(files).isNotEmpty();

        Map<String, List<String>> byVersion = new TreeMap<>();
        for (Resource f : files) {
            Matcher m = VERSIONED.matcher(f.getFilename());
            if (m.matches()) {
                byVersion.computeIfAbsent(m.group(1).replace('_', '.'), v -> new ArrayList<>()).add(f.getFilename());
            }
        }

        assertThat(byVersion)
                .as("version Flyway bị trùng")
                .allSatisfy((version, names) -> assertThat(names).as("V" + version).hasSize(1));
    }
}
