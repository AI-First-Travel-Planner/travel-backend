package com.aitravelplanner.place.application;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm mọi tệp {@code data/places/*.json} bằng chính {@link PlaceFileValidator} mà lệnh {@code validate}/{@code load}
 * dùng, để CI chặn dữ liệu không nạp được trước khi merge (bài học PR #75). Mã điểm đến lấy từ các migration có
 * {@code INSERT INTO destination}, nên thêm điểm đến bằng migration thì test tự nhận. Không cần CSDL.
 */
class PlaceDataFilesTest {

    private static final Path PLACES_DIR = Path.of("data/places");
    private static final Path MIGRATIONS_DIR = Path.of("src/main/resources/db/migration");
    private static final Pattern DESTINATION_ROW =
            Pattern.compile("\\(\\s*'[0-9a-fA-F-]{36}'\\s*,\\s*'([a-z_]+)'");

    @Test
    void everyPlaceFile_passesValidator() throws IOException {
        Set<String> codes = destinationCodes();
        assertThat(codes).as("mã điểm đến đọc từ migration").isNotEmpty();

        List<Path> files = placeFiles();
        assertThat(files).as("tệp trong data/places").isNotEmpty();

        List<String> problems = new ArrayList<>();
        for (Path file : files) {
            try (InputStream in = Files.newInputStream(file)) {
                PlaceFile parsed = PlaceFile.read(in);
                PlaceFileValidator.Result result = PlaceFileValidator.validate(parsed, codes);
                result.errors().stream().limit(20)
                        .forEach(e -> problems.add(file.getFileName() + ": " + e));
                if (result.errors().size() > 20) {
                    problems.add(file.getFileName() + ": … còn " + (result.errors().size() - 20) + " lỗi nữa");
                }
            } catch (PlaceFile.ParseException e) {
                problems.add(file.getFileName() + ": " + e.location() + " " + e.getMessage());
            }
        }
        assertThat(problems).as("lỗi dữ liệu địa điểm").isEmpty();
    }

    private static List<Path> placeFiles() throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(PLACES_DIR, "*.json")) {
            ds.forEach(files::add);
        }
        files.sort(null);
        return files;
    }

    private static Set<String> destinationCodes() throws IOException {
        Set<String> codes = new HashSet<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(MIGRATIONS_DIR, "*.sql")) {
            for (Path sql : ds) {
                String text = Files.readString(sql);
                int at = text.indexOf("INSERT INTO destination");
                while (at >= 0) {
                    int end = text.indexOf(';', at);
                    Matcher m = DESTINATION_ROW.matcher(text.substring(at, end < 0 ? text.length() : end));
                    while (m.find()) {
                        codes.add(m.group(1));
                    }
                    at = text.indexOf("INSERT INTO destination", at + 1);
                }
            }
        }
        return codes;
    }
}
