package com.aitravelplanner.itinerary.domain;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tệp thời lượng tham quan đã kiểm chứng (AC-F34.5, F34.7) — hàm thuần. Mọi dòng phải có nguồn; lỗi một dòng ⇒ không
 * nạp dòng nào. Dòng còn trống {@code visit_minutes} là việc chưa làm, được bỏ qua. Suy đoán của AI không phải nguồn.
 */
public final class VisitDurationCsv {

    public static final List<String> COLUMNS = List.of("place_id", "place_name", "type", "category", "address",
            "provider_url", "visit_minutes", "source_type", "source_url", "verified_at", "verified_by");

    static final Set<String> SOURCE_TYPES = Set.of("official_tourism", "venue_website", "admin_verified");
    private static final String ADMIN = "admin_verified";
    private static final List<String> REQUIRED = List.of("place_id", "visit_minutes", "source_type", "source_url",
            "verified_at", "verified_by");
    private static final int MIN_MINUTES = 1;
    private static final int MAX_MINUTES = 720;

    private VisitDurationCsv() {
    }

    public record Row(UUID placeId, int visitMinutes, String sourceType, String sourceUrl, LocalDate verifiedAt,
                      String verifiedBy) {
    }

    /** Thông báo chỉ có số dòng + tên cột, không có dữ liệu người dùng. */
    public static class InvalidFileException extends RuntimeException {
        public InvalidFileException(String message) {
            super(message);
        }
    }

    public static List<Row> parse(Reader reader, LocalDate today) {
        List<String> lines;
        try (BufferedReader in = new BufferedReader(reader)) {
            lines = in.lines().collect(Collectors.toList());
        } catch (IOException | java.io.UncheckedIOException e) {
            throw new InvalidFileException("cannot read the file");
        }
        if (lines.isEmpty()) {
            throw new InvalidFileException("the file is empty");
        }
        Map<String, Integer> columns = header(lines.get(0));
        List<Row> rows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) {
                continue;
            }
            try {
                Row row = row(splitLine(lines.get(i)), columns, today);
                if (row != null) {
                    if (!seen.add(row.placeId())) {
                        throw new InvalidFileException("place_id listed twice");
                    }
                    rows.add(row);
                }
            } catch (InvalidFileException e) {
                errors.add("line " + (i + 1) + ": " + e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            throw new InvalidFileException(String.join("; ", errors));
        }
        return List.copyOf(rows);
    }

    private static Map<String, Integer> header(String line) {
        List<String> names = splitLine(line.startsWith("﻿") ? line.substring(1) : line);
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < names.size(); i++) {
            columns.put(names.get(i).trim(), i);
        }
        for (String required : REQUIRED) {
            if (!columns.containsKey(required)) {
                throw new InvalidFileException("missing column " + required);
            }
        }
        return columns;
    }

    private static Row row(List<String> cells, Map<String, Integer> columns, LocalDate today) {
        String minutesText = cell(cells, columns, "visit_minutes");
        if (minutesText.isEmpty()) {
            return null;
        }
        UUID placeId;
        try {
            placeId = UUID.fromString(cell(cells, columns, "place_id"));
        } catch (IllegalArgumentException e) {
            throw new InvalidFileException("invalid place_id");
        }
        int minutes;
        try {
            minutes = Integer.parseInt(minutesText);
        } catch (NumberFormatException e) {
            throw new InvalidFileException("visit_minutes is not a number");
        }
        if (minutes < MIN_MINUTES || minutes > MAX_MINUTES) {
            throw new InvalidFileException("visit_minutes must be " + MIN_MINUTES + ".." + MAX_MINUTES);
        }
        String sourceType = cell(cells, columns, "source_type");
        if (!SOURCE_TYPES.contains(sourceType)) {
            throw new InvalidFileException("source_type must be one of " + SOURCE_TYPES);
        }
        String sourceUrl = cell(cells, columns, "source_url");
        if (sourceUrl.isEmpty() ? !ADMIN.equals(sourceType) : !isHttpUrl(sourceUrl)) {
            throw new InvalidFileException("source_url must be an http(s) URL");
        }
        LocalDate verifiedAt;
        try {
            verifiedAt = LocalDate.parse(cell(cells, columns, "verified_at"));
        } catch (DateTimeParseException e) {
            throw new InvalidFileException("verified_at must be YYYY-MM-DD");
        }
        if (verifiedAt.isAfter(today)) {
            throw new InvalidFileException("verified_at is in the future");
        }
        String verifiedBy = cell(cells, columns, "verified_by");
        if (verifiedBy.isEmpty() || verifiedBy.length() > 100) {
            throw new InvalidFileException("verified_by is required, at most 100 characters");
        }
        return new Row(placeId, minutes, sourceType, sourceUrl.isEmpty() ? null : sourceUrl, verifiedAt, verifiedBy);
    }

    private static boolean isHttpUrl(String value) {
        try {
            String scheme = new URI(value).getScheme();
            return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static String cell(List<String> cells, Map<String, Integer> columns, String name) {
        int index = columns.get(name);
        return index < cells.size() ? cells.get(index).trim() : "";
    }

    /** Một dòng CSV theo RFC 4180 (không xuống dòng trong ô). */
    static List<String> splitLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString());
        return cells;
    }

    /** Ghép một dòng CSV, thêm dấu nháy khi cần. */
    public static String line(List<String> cells) {
        return cells.stream().map(VisitDurationCsv::quote).collect(Collectors.joining(","));
    }

    private static String quote(String value) {
        String v = value == null ? "" : value;
        return v.contains(",") || v.contains("\"") || v.contains("\n")
                ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }
}
