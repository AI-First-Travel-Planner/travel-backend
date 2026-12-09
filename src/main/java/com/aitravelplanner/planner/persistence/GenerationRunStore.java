package com.aitravelplanner.planner.persistence;

import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.planner.application.GenerationRunLog;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Collectors;

/** Bảng {@code generation_run} (TASK-037, V16). */
@Repository
public class GenerationRunStore {

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String appCommit;

    public GenerationRunStore(JdbcTemplate jdbc, ObjectMapper json,
                              @Value("${app.build.commit:unknown}") String appCommit) {
        this.jdbc = jdbc;
        this.json = json;
        this.appCommit = appCommit == null || appCommit.isBlank() ? "unknown"
                : appCommit.length() <= 64 ? appCommit : appCommit.substring(0, 64);
    }

    public void save(UUID jobId, GenerationRunLog log) {
        for (GenerationRunLog.Attempt a : log.attempts()) {
            jdbc.update("""
                    INSERT INTO generation_run (id, job_id, attempt, prompt_version, model_id, app_commit,
                                                candidate_place_ids, raw_output, error, rejected, violations,
                                                latency_ms, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?::uuid[], ?::jsonb, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?)""",
                    UuidV7.next(), jobId, a.attempt(), cut(a.promptVersion(), 32), cut(a.modelId(), 64), appCommit,
                    a.candidatePlaceIds().stream().map(UUID::toString).collect(Collectors.joining(",", "{", "}")),
                    toJson(a.rawOutput()), a.error(), a.rejected().isEmpty() ? null : toJson(a.rejected()),
                    a.violations().isEmpty() ? null : toJson(a.violations()), toJson(a.latencyMs()),
                    a.status().value());
        }
    }

    /** Xoá dòng tạo trước {@code before}; trả số dòng đã xoá. */
    public int deleteCreatedBefore(Instant before) {
        return jdbc.update("DELETE FROM generation_run WHERE created_at < ?", Timestamp.from(before));
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("generation_run value not serializable", e);
        }
    }

    private static String cut(String value, int max) {
        String v = value == null || value.isBlank() ? "unknown" : value;
        return v.length() <= max ? v : v.substring(0, max);
    }
}
