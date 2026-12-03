package com.aitravelplanner.integrations.ai;

import java.util.List;

/** Các phương án AI đề xuất trong một lần gọi — chưa được tin; mỗi phương án qua bộ kiểm riêng (AC-F14.1, rule 07). */
public record AiPlanSet(List<AiPlanDraft> plans) {
}
