package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.domain.VisitDurationCsv;
import com.aitravelplanner.itinerary.domain.VisitDurationStatus;
import com.aitravelplanner.itinerary.persistence.PlaceEntity;
import com.aitravelplanner.itinerary.persistence.PlaceRepository;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.Writer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nạp thời lượng tham quan đã kiểm chứng (AC-F34.5, F34.7). Xuất tệp mẫu gồm các place còn thiếu, người có trách nhiệm
 * điền nguồn, rồi nạp lại. Một dòng lỗi ⇒ không nạp dòng nào. Nạp lại place từ OSM không đụng các cột này.
 */
@Service
public class VisitDurationImportService {

    private final PlaceRepository placeRepository;

    public VisitDurationImportService(PlaceRepository placeRepository) {
        this.placeRepository = placeRepository;
    }

    /** @return số place đã cập nhật */
    @Transactional
    public int importFile(Reader reader, LocalDate today) {
        List<VisitDurationCsv.Row> rows = VisitDurationCsv.parse(reader, today);
        Map<UUID, PlaceEntity> places = placeRepository.findAllById(rows.stream().map(VisitDurationCsv.Row::placeId).toList())
                .stream().collect(Collectors.toMap(PlaceEntity::getId, Function.identity()));
        List<String> unknown = new ArrayList<>();
        for (VisitDurationCsv.Row row : rows) {
            if (!places.containsKey(row.placeId())) {
                unknown.add(row.placeId().toString());
            }
        }
        if (!unknown.isEmpty()) {
            throw new VisitDurationCsv.InvalidFileException("unknown place_id: " + String.join(", ", unknown));
        }
        LocalDateTime now = LocalDateTime.now();
        for (VisitDurationCsv.Row row : rows) {
            PlaceEntity place = places.get(row.placeId());
            place.setAvgVisitMinutes(row.visitMinutes());
            place.setVisitDurationStatus(VisitDurationStatus.VERIFIED.name());
            place.setVisitDurationSourceType(row.sourceType());
            place.setVisitDurationSourceUrl(row.sourceUrl());
            place.setVisitDurationVerifiedAt(row.verifiedAt().atStartOfDay());
            place.setVisitDurationVerifiedBy(row.verifiedBy());
            place.setUpdatedAt(now);
        }
        placeRepository.saveAll(places.values());
        return rows.size();
    }

    /**
     * Tệp mẫu: place đang hoạt động, lập lịch được, chưa có thời lượng đã xác minh. {@code destinationId = null}: mọi
     * điểm đến. Có BOM để Excel đọc đúng tiếng Việt.
     *
     * @return số dòng đã xuất
     */
    @Transactional(readOnly = true)
    public int exportMissing(Writer writer, UUID destinationId) throws IOException {
        List<PlaceEntity> places = placeRepository.findAll().stream()
                .filter(p -> "ACTIVE".equals(p.getStatus()))
                .filter(p -> PlaceService.PLANNABLE_TYPES.contains(p.getType()))
                .filter(p -> !VisitDurationStatus.VERIFIED.name().equals(p.getVisitDurationStatus()))
                .filter(p -> destinationId == null || destinationId.equals(p.getDestinationId()))
                .sorted(Comparator.comparing((PlaceEntity p) -> p.getDestinationId().toString())
                        .thenComparing(PlaceEntity::getName))
                .toList();
        PrintWriter out = new PrintWriter(writer);
        out.print('﻿');
        out.print(VisitDurationCsv.line(VisitDurationCsv.COLUMNS));
        out.print('\n');
        for (PlaceEntity p : places) {
            out.print(VisitDurationCsv.line(List.of(p.getId().toString(), p.getName(), p.getType(),
                    p.getCategory() == null ? "" : p.getCategory(), p.getAddress() == null ? "" : p.getAddress(),
                    p.getProviderUrl() == null ? "" : p.getProviderUrl(), "", "", "", "", "")));
            out.print('\n');
        }
        out.flush();
        return places.size();
    }
}
