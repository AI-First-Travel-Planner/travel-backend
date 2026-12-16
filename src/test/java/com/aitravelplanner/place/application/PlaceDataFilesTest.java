package com.aitravelplanner.place.application;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm mọi tệp {@code data/places/*.json} bằng {@link PlaceFileValidator} trong CI, để tệp không qua bộ kiểm không
 * vào được {@code main} (PR #75). Danh mục mã điểm đến lấy từ các migration {@code INSERT INTO destination}, như bảng
 * {@code destination} lúc chạy lệnh {@code validate}.
 */
class PlaceDataFilesTest {

    private static final Path PLACES = Path.of("data", "places");
    private static final Path MIGRATIONS = Path.of("src", "main", "resources", "db", "migration");
    private static final Pattern DESTINATION_INSERT = Pattern.compile(
            "INSERT\\s+INTO\\s+destination\\b[^;]*;", Pattern.CASE_INSENSITIVE);
    private static final Pattern DESTINATION_ROW = Pattern.compile("\\(\\s*'[^']*'\\s*,\\s*'([a-z0-9_]+)'");

    static Set<String> destinationCodes() throws IOException {
        Set<String> codes = new HashSet<>();
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            for (Path sql : files.filter(p -> p.toString().endsWith(".sql")).toList()) {
                Matcher insert = DESTINATION_INSERT.matcher(Files.readString(sql));
                while (insert.find()) {
                    Matcher row = DESTINATION_ROW.matcher(insert.group());
                    while (row.find()) {
                        codes.add(row.group(1));
                    }
                }
            }
        }
        return codes;
    }

    static List<Path> placeFiles() throws IOException {
        try (Stream<Path> files = Files.list(PLACES)) {
            return files.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
    }

    @Test
    void catalogAndFilesFound() throws IOException {
        assertThat(destinationCodes()).contains("ha_noi", "da_nang", "hoi_an", "da_lat", "tp_hcm", "vung_tau");
        assertThat(placeFiles()).isNotEmpty();
    }

    @TestFactory
    Stream<DynamicTest> everyPlaceFilePassesValidator() throws IOException {
        Set<String> codes = destinationCodes();
        return placeFiles().stream().map(path -> DynamicTest.dynamicTest(path.getFileName().toString(), () -> {
            PlaceFile file;
            try (InputStream in = Files.newInputStream(path)) {
                file = PlaceFile.read(in);
            }
            assertThat(PlaceFileValidator.validate(file, codes).errors())
                    .as("lỗi bộ kiểm trong %s", path)
                    .isEmpty();
        }));
    }
}
