package com.aitravelplanner.planner.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.planner.domain.PlanJob;
import com.aitravelplanner.planner.persistence.PlanOptionEntity;
import com.aitravelplanner.planner.persistence.PlanOptionRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    private final PlanOptionRepository options;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public PlanOptionService(PlanJobService jobs, PlanOptionRepository options, TransactionTemplate tx,
                             ObjectMapper json) {
        this.jobs = jobs;
        this.options = options;
        this.tx = tx;
        this.json = json;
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
        List<Map<String, Object>> page = all.stream().skip(offset).limit(limit).map(this::toPlanOption).toList();
        return new Page(page, all.size());
    }

    /** {@code PlanOption} §3.2: cột ({@code id}, {@code jobId}, {@code rank}, {@code kind}, {@code createdAt}) + bản chụp. */
    private Map<String, Object> toPlanOption(PlanOptionEntity e) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", e.getId());
        out.put("jobId", e.getJobId());
        out.put("rank", e.getRank());
        out.put("kind", e.getKind());
        try {
            out.putAll(json.readValue(e.getSnapshot(), MAP));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("corrupt plan option snapshot " + e.getId(), ex);
        }
        out.put("createdAt", e.getCreatedAt());
        return out;
    }
}
