package com.aitravelplanner.planner.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.planner.domain.PlanJob;
import com.aitravelplanner.planner.persistence.PlanOptionEntity;
import com.aitravelplanner.place.api.dto.CoverPhotos;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.planner.persistence.PlanOptionRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Phương án chờ chọn của một job ({@code itinerary-api.md} §2.4, TASK-012). Phát lại bản chụp đã lưu, không tính lại.
 * Job {@code queued}/{@code running}/{@code failed} ⇒ {@code 409}; phương án đã bị bỏ (job {@code cancelled}, hoặc
 * {@code succeeded} mà không còn phương án nào) ⇒ {@code 410}.
 */
@Service
public class PlanOptionService {

    private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {
    };

    private final PlanJobService jobs;
    private final com.aitravelplanner.planner.persistence.PlanJobRepository jobRows;
    private final PlanOptionRepository options;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final PlaceService places;

    public PlanOptionService(PlanJobService jobs, com.aitravelplanner.planner.persistence.PlanJobRepository jobRows,
                             PlanOptionRepository options, TransactionTemplate tx, ObjectMapper json,
                             PlaceService places) {
        this.jobs = jobs;
        this.jobRows = jobRows;
        this.options = options;
        this.tx = tx;
        this.json = json;
        this.places = places;
    }

    public record Page(List<Map<String, Object>> items, long total) {
    }

    public Page list(AccountRef account, String jobId, int limit, int offset) {
        PlanJob job = jobs.get(account, jobId);
        if (job.status() == PlanJob.Status.CANCELLED) {
            throw new ApiException(ErrorCode.PLANNER_OPTIONS_DISCARDED);
        }
        if (job.status() != PlanJob.Status.SUCCEEDED) {
            throw new ApiException(ErrorCode.PLANNER_JOB_NOT_COMPLETED);
        }
        List<PlanOptionEntity> all = tx.execute(s -> options.findByJobIdOrderByRankAsc(job.id()));
        if (all == null || all.isEmpty()) {
            throw new ApiException(ErrorCode.PLANNER_OPTIONS_DISCARDED);
        }
        List<Map<String, Object>> page = all.stream().skip(offset).limit(limit).map(this::toPlanOption)
                .toList();
        page = withCoverPhotos(page);
        return new Page(page, all.size());
    }

    /** Ảnh hiện tại của địa điểm; bản chụp không giữ URL ảnh (TASK-115 FR-T115-2). */
    private List<Map<String, Object>> withCoverPhotos(List<Map<String, Object>> page) {
        JsonNode tree = json.valueToTree(page);
        java.util.Set<UUID> destinationIds = new java.util.LinkedHashSet<>();
        tree.findValuesAsText("destinationId").forEach(id -> {
            if (!"null".equals(id)) {
                destinationIds.add(UUID.fromString(id));
            }
        });
        CoverPhotos.fill(tree, places.placesById(destinationIds));
        return json.convertValue(tree, new TypeReference<>() {
        });
    }

    /**
     * Job trong {@code jobIds} còn dòng {@code plan_option} (TASK-068, đích {@code plan_options} của thông báo). Chọn
     * phương án ({@link #takeForSelection}), tạo lại và xoá chuyến đều xoá các dòng này. Không kiểm chủ: người gọi đã
     * giới hạn theo người nhận.
     */
    public java.util.Set<UUID> jobsWithPendingOptions(java.util.Collection<UUID> jobIds) {
        if (jobIds.isEmpty()) {
            return java.util.Set.of();
        }
        return tx.execute(s -> options.jobsWithOptions(jobIds));
    }

    /**
     * Giờ bắt đầu chạy của lần tạo đã sinh ra phương án được chọn (TASK-163 §6.1): job thành công xong gần nhất trước lúc
     * chọn. Cộng 1 ms vì {@code finished_at} lưu tới micro giây còn {@code selectedAt} cắt tới mili giây. Đọc một lần cho
     * cả lô, không kiểm chủ.
     *
     * @param selectedAtByTrip lúc chọn phương án theo id chuyến
     * @return không có khoá khi chuyến không có job phù hợp hoặc job đó không có giờ chạy
     */
    public Map<UUID, Instant> generationStartedAt(Map<UUID, Instant> selectedAtByTrip) {
        if (selectedAtByTrip.isEmpty()) {
            return Map.of();
        }
        Instant latest = Collections.max(selectedAtByTrip.values()).plusMillis(1);
        List<PlanJob> succeeded = tx.execute(s -> jobRows.findSucceededBefore(selectedAtByTrip.keySet(), latest).stream()
                .map(com.aitravelplanner.planner.persistence.PlanJobEntity::toDomain).toList());
        Map<UUID, Instant> out = new HashMap<>();
        Set<UUID> found = new HashSet<>();
        for (PlanJob job : succeeded) {
            boolean beforeSelection = job.finishedAt().isBefore(selectedAtByTrip.get(job.tripId()).plusMillis(1));
            if (beforeSelection && found.add(job.tripId()) && job.startedAt() != null) {
                out.put(job.tripId(), job.startedAt());
            }
        }
        return out;
    }

    /** Phương án được chọn: {@code kind} ({@code valid}/{@code alternative}) + bản chụp {@code PlanOption} dạng JSON. */
    public record PickedOption(UUID optionId, String kind, String snapshotJson) {
    }

    /**
     * Lấy phương án để chọn làm lịch trình và bỏ mọi phương án chờ chọn của job ({@code itinerary-api.md} §2.6,
     * TASK-016 FR-T016-1, 2). Phải gọi trong giao dịch của người chọn, đang giữ khoá dòng chuyến đi — nếu ghi lịch
     * trình lỗi thì việc bỏ phương án rollback cùng. Job không có / id hỏng / không thuộc {@code tripId} ⇒
     * {@code 404 PLANNER_OPTION_NOT_FOUND}; {@code cancelled} ⇒ {@code 410}; chưa {@code succeeded} ⇒ {@code 409};
     * không còn phương án ⇒ {@code 410}; {@code optionId} không thuộc job ⇒ {@code 404}.
     */
    public PickedOption takeForSelection(UUID tripId, UUID jobId, UUID optionId) {
        TransactionTemplate mandatory = new TransactionTemplate(java.util.Objects.requireNonNull(tx.getTransactionManager()));
        mandatory.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_MANDATORY);
        return mandatory.execute(s -> {
            PlanJob job = jobRows.findById(jobId).map(com.aitravelplanner.planner.persistence.PlanJobEntity::toDomain)
                    .filter(j -> j.tripId().equals(tripId))
                    .orElseThrow(() -> new ApiException(ErrorCode.PLANNER_OPTION_NOT_FOUND));
            if (job.status() == PlanJob.Status.CANCELLED) {
                throw new ApiException(ErrorCode.PLANNER_OPTIONS_DISCARDED);
            }
            if (job.status() != PlanJob.Status.SUCCEEDED) {
                throw new ApiException(ErrorCode.PLANNER_JOB_NOT_COMPLETED);
            }
            List<PlanOptionEntity> all = options.findByJobIdOrderByRankAsc(jobId);
            if (all.isEmpty()) {
                throw new ApiException(ErrorCode.PLANNER_OPTIONS_DISCARDED);
            }
            PlanOptionEntity picked = all.stream().filter(o -> o.getId().equals(optionId)).findFirst()
                    .orElseThrow(() -> new ApiException(ErrorCode.PLANNER_OPTION_NOT_FOUND));
            options.deleteAllInBatch(all);
            return new PickedOption(picked.getId(), picked.getKind(), picked.getSnapshot());
        });
    }

    /**
     * {@code PlanOption} §3.2: cột ({@code id}, {@code jobId}, {@code rank}, {@code kind}, {@code createdAt}) + bản chụp.
     * Dùng chung cho danh sách phương án và bản chụp lúc báo phương án (TASK-019).
     */
    Map<String, Object> toPlanOption(PlanOptionEntity e) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", e.getId());
        out.put("jobId", e.getJobId());
        out.put("rank", e.getRank());
        out.put("pace", null); // bản chụp lưu trước v0.14 không có khoá này; không suy nhịp từ số nơi (TASK-140 FR-T140-3)
        out.put("kind", e.getKind());
        try {
            out.putAll(withIntercityCostFlag(withSuggestionIds(withMealRows(
                    withoutLegPolylines(json.readValue(e.getSnapshot(), MAP))))));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("corrupt plan option snapshot " + e.getId(), ex);
        }
        out.put("createdAt", e.getCreatedAt());
        return out;
    }

    /**
     * Bản chụp lưu trước v0.13: suy ra {@code meal}, {@code isSelected} cho {@code diningOptions} như lịch đã chọn
     * (TASK-080 §6). {@code costEstimate} đã lưu giữ nguyên.
     */
    private Map<String, Object> withMealRows(Map<String, Object> snapshot) {
        if (snapshot.get("days") instanceof List<?> days) {
            for (Object day : days) {
                if (day instanceof Map<?, ?> d && d.get("diningOptions") instanceof List<?> rows) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) d;
                    m.put("diningOptions", json.convertValue(
                            com.aitravelplanner.planner.domain.DiningRows.normalize(json.valueToTree(rows)), List.class));
                }
            }
        }
        return snapshot;
    }

    /**
     * Thêm {@code costEstimate.excludesIntercityTransport} khi đọc, ngay sau {@code isIncomplete}: có chặng
     * {@code intercity} với {@code cost.amountVnd = null} ⇒ cờ {@code true} và {@code isIncomplete = true}. Bản chụp đã
     * lưu không mang cờ, nên phương án cũ cũng được tính (TASK-038 FR-T038-2, AC-BE-31.6).
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> withIntercityCostFlag(Map<String, Object> snapshot) {
        if (!(snapshot.get("costEstimate") instanceof Map<?, ?> cost)) {
            return snapshot;
        }
        boolean excludes = hasUnpricedIntercityLeg(snapshot);
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> en : cost.entrySet()) {
            String key = (String) en.getKey();
            if (EXCLUDES_INTERCITY.equals(key)) {
                continue;
            }
            out.put(key, "isIncomplete".equals(key) && excludes ? Boolean.TRUE : en.getValue());
            if ("isIncomplete".equals(key)) {
                out.put(EXCLUDES_INTERCITY, excludes);
            }
        }
        out.putIfAbsent(EXCLUDES_INTERCITY, excludes);
        snapshot.put("costEstimate", out);
        return snapshot;
    }

    /**
     * {@code id} của từng dòng "Chưa xếp giờ" là {@code place.id}, điền lúc đọc như lịch đã lưu: bản chụp cũ không có trường
     * này (TASK-169 §6.2).
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> withSuggestionIds(Map<String, Object> snapshot) {
        if (snapshot.get("unscheduledSuggestions") instanceof List<?> rows) {
            for (Object row : rows) {
                if (row instanceof Map<?, ?> r && r.get("place") instanceof Map<?, ?> place && place.get("id") != null) {
                    ((Map<String, Object>) r).put("id", place.get("id"));
                }
            }
        }
        return snapshot;
    }

    private static final String EXCLUDES_INTERCITY = "excludesIntercityTransport";

    private static boolean hasUnpricedIntercityLeg(Map<String, Object> snapshot) {
        if (!(snapshot.get("days") instanceof List<?> days)) {
            return false;
        }
        for (Object day : days) {
            if (day instanceof Map<?, ?> d && d.get("legs") instanceof List<?> legs) {
                for (Object leg : legs) {
                    if (leg instanceof Map<?, ?> l && PlanOptionSnapshotFactory.INTERCITY_SCOPE.equals(l.get("scope"))
                            && !(l.get("cost") instanceof Map<?, ?> c && c.get("amountVnd") != null)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Bỏ đường vẽ khỏi chặng: contract {@code Leg} không có field này (TASK-032 FR-T032-2). */
    private static Map<String, Object> withoutLegPolylines(Map<String, Object> snapshot) {
        if (snapshot.get("days") instanceof List<?> days) {
            for (Object day : days) {
                if (day instanceof Map<?, ?> d && d.get("legs") instanceof List<?> legs) {
                    for (Object leg : legs) {
                        if (leg instanceof Map<?, ?> l) {
                            l.remove(PlanOptionSnapshotFactory.ENCODED_POLYLINE);
                        }
                    }
                }
            }
        }
        return snapshot;
    }
}
