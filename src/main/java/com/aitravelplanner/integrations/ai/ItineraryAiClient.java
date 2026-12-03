package com.aitravelplanner.integrations.ai;

/** Cổng duy nhất tới AI sinh phương án (rule 03 luật 1). Bản thật: Gemini qua Spring AI; bản mock: tất định (ADR-E07). */
public interface ItineraryAiClient {

    /** Tên ghi vào {@code planning_run.model_name}. */
    String modelName();

    /** {@code true}: đề xuất do mô hình ngôn ngữ (AI) sinh; {@code false}: thuật toán theo luật — nhãn hiển thị phải nói đúng. */
    default boolean usesLanguageModel() {
        return true;
    }

    /**
     * Đề xuất tối đa {@code request.maxPlans()} phương án; ít hơn nếu dữ liệu không đủ, không tạo phương án giả.
     *
     * @throws AiClientException khi nhà cung cấp lỗi, từ chối, hoặc trả đầu ra không parse được
     */
    AiPlanSet propose(AiPlanRequest request);
}
