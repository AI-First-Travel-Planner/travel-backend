package com.aitravelplanner.place.application;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.List;

/**
 * Tệp dữ liệu một điểm đến {@code data/places/<code>.json} (TASK-020 §5). Giữ nguyên kiểu chuỗi cho enum, giờ, thời
 * điểm để {@link PlaceFileValidator} báo đủ mọi lỗi thay vì dừng ở lỗi đầu. {@code url}, {@code enteredBy},
 * {@code verifiedBy}, {@code verifiedAt} của nguồn chỉ nằm trong tệp, không ghi CSDL.
 */
public record PlaceFile(String destination, Bounds bounds, List<Entry> places) {

    public record Bounds(BigDecimal minLat, BigDecimal minLng, BigDecimal maxLat, BigDecimal maxLng) {
    }

    public record Coordinates(BigDecimal lat, BigDecimal lng) {
    }

    public record Source(String name, String url, String updatedAt, String enteredBy, String verifiedBy,
                         String verifiedAt) {
    }

    public record Period(String open, String close) {
    }

    public record Day(Integer dayOfWeek, Boolean isClosed, List<Period> periods) {
    }

    public record OpeningHours(List<Day> weekly, List<String> closedDates, Source source) {
    }

    public record VisitDuration(Integer minutes, Source source) {
    }

    public record Price(Long amountVnd, Source source) {
    }

    /** {@code sourceUrl}: trang nguồn của bài, App mở ra ngoài (TASK-106). */
    public record Introduction(String text, String sourceUrl) {
    }

    public record Entry(String sourceRef, String type, String name, Coordinates coordinates,
                        List<String> interestTags, List<String> dishes, Source source, OpeningHours openingHours,
                        VisitDuration visitDuration, Price price, String providerUrl, String address,
                        String category, Introduction introduction, String diningCategory, String phone) {
    }

    /** Lỗi đọc tệp: JSON hỏng, trường lạ, sai kiểu. {@code location} là đường dẫn JSON tới chỗ lỗi. */
    public static final class ParseException extends Exception {
        private final String location;

        ParseException(String location, String message, Throwable cause) {
            super(message, cause);
            this.location = location;
        }

        public String location() {
            return location;
        }
    }

    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .build();

    public static PlaceFile read(InputStream in) throws ParseException {
        return read(in, PlaceFile.class);
    }

    /** Đọc tệp dữ liệu JSON chặt: field lạ, sai kiểu, thừa nội dung ⇒ {@link ParseException}. */
    static <T> T read(InputStream in, Class<T> type) throws ParseException {
        try {
            T file = JSON.readValue(in, type);
            if (file == null) {
                throw new ParseException("$", "tệp rỗng", null);
            }
            return file;
        } catch (com.fasterxml.jackson.databind.JsonMappingException e) {
            throw new ParseException(path(e), e.getOriginalMessage(), e);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new ParseException("$", "JSON hỏng: " + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new ParseException("$", "không đọc được tệp: " + e.getMessage(), e);
        }
    }

    private static String path(com.fasterxml.jackson.databind.JsonMappingException e) {
        StringBuilder sb = new StringBuilder("$");
        for (com.fasterxml.jackson.databind.JsonMappingException.Reference r : e.getPath()) {
            if (r.getFieldName() != null) {
                sb.append('.').append(r.getFieldName());
            } else if (r.getIndex() >= 0) {
                sb.append('[').append(r.getIndex()).append(']');
            }
        }
        return sb.toString();
    }
}
