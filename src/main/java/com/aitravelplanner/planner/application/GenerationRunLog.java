package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bản ghi các lần gọi AI của một job (TASK-037, FR-AI-04): mỗi {@link Attempt} thành một dòng {@code generation_run}.
 * Không chứa dữ liệu cá nhân (AC-AI-04.3): chỉ ID địa điểm, đầu ra AI đã parse, mã lỗi đã chuẩn hoá.
 */
public record GenerationRunLog(List<Attempt> attempts) {

    public static final GenerationRunLog EMPTY = new GenerationRunLog(List.of());

    public GenerationRunLog {
        attempts = List.copyOf(attempts);
    }

    /**
     * @param rawOutput  đầu ra AI đã parse; {@code null} khi lỗi
     * @param error      thông điệp lỗi của adapter; {@code null} khi thành công
     * @param rejected   chỉ ở lần gọi có đầu ra được dùng (FR-T037-3, FR-T041-6), còn lại rỗng
     * @param violations như trên
     * @param latencyMs  {@code model}; lần có đầu ra được dùng thêm độ trễ từng bước và {@code total}
     */
    public record Attempt(int attempt, String promptVersion, String modelId, List<UUID> candidatePlaceIds,
                          PlannerResponse rawOutput, String error, Status status, Map<String, Long> latencyMs,
                          List<Rejected> rejected, List<OptionViolations> violations) {

        public Attempt {
            candidatePlaceIds = List.copyOf(candidatePlaceIds);
            latencyMs = Map.copyOf(latencyMs);
            rejected = List.copyOf(rejected);
            violations = List.copyOf(violations);
        }

        Attempt withOutcome(List<Rejected> rejected, List<OptionViolations> violations, Map<String, Long> latencyMs) {
            return new Attempt(attempt, promptVersion, modelId, candidatePlaceIds, rawOutput, error, status, latencyMs,
                    rejected, violations);
        }
    }

    public enum Status {
        SUCCEEDED("succeeded"),
        FAILED("failed");

        private final String value;

        Status(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public record Rejected(UUID placeId, int dayIndex, String reason) {
    }

    /** @param option thứ tự phương án trong đầu ra AI, từ 1 */
    public record OptionViolations(int option, List<String> codes) {

        public OptionViolations {
            codes = List.copyOf(codes);
        }
    }
}
