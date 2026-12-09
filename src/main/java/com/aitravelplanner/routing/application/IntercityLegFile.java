package com.aitravelplanner.routing.application;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Tệp {@code data/intercity/intercity-legs.json} (TASK-035 §5): điểm đại diện mỗi điểm đến (cho dòng {@code private_car})
 * và các dòng nhập tay. Mã điểm đến là {@code destination.code}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record IntercityLegFile(LocalDate checkedOn, List<Point> representativePoints, List<Leg> legs) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Point(String destination, String name, BigDecimal lat, BigDecimal lng) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Leg(String from, String to, String mode, Integer durationMinutes, Integer distanceMeters,
                      String sourceName, String sourceUrl, String note) {
    }

    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);

    public static IntercityLegFile read(InputStream in) throws IOException {
        IntercityLegFile f = JSON.readValue(in, IntercityLegFile.class);
        return new IntercityLegFile(f.checkedOn(),
                f.representativePoints() == null ? List.of() : f.representativePoints(),
                f.legs() == null ? List.of() : f.legs());
    }
}
