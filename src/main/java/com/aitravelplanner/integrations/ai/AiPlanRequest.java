package com.aitravelplanner.integrations.ai;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Dữ liệu gửi nhà cung cấp AI — chỉ thông tin chuyến cần cho lập lịch (rule 04, NFR-AI-privacy): không email, họ tên,
 * id tài khoản, điểm xuất phát hay toạ độ người dùng. Địa điểm dùng mã ngắn {@code P1..Pn}; planner giữ bảng ánh xạ.
 *
 * @param budget             tổng ngân sách cả nhóm, VND
 * @param budgetForPlaces    phần còn cho vé + ăn uống sau phòng, đi lại và dự phòng; {@code null} = không có ngân sách
 * @param maxPlans           số phương án cần đề xuất
 * @param dayWindows         khung giờ từng ngày do Java tính; AI không được đặt hoạt động ngoài khung này
 * @param places             chỉ gồm place có thời lượng đã xác minh; AI không được tự đặt thời lượng
 * @param existingPlans      các phương án đã nhận, mỗi phần tử là danh sách mã place; phương án mới phải khác
 * @param previousViolations lý do ứng viên lần trước bị bộ kiểm loại (rỗng ở lần đầu)
 */
public record AiPlanRequest(
        LocalDate startDate,
        int dayCount,
        Long budget,
        Long budgetForPlaces,
        Integer numPeople,
        String travelStyle,
        List<String> interests,
        String preferredTransportation,
        String specialRequest,
        String extraInstruction,
        int maxPlans,
        List<DayWindow> dayWindows,
        List<Candidate> places,
        List<List<String>> existingPlans,
        List<String> previousViolations
) {
    /**
     * @param earliestStart    "HH:mm"; {@code null} khi {@code activitiesAllowed = false}
     * @param activityRequired ngày phải có ≥1 hoạt động có giờ
     * @param activitiesAllowed {@code false}: ngày không được có hoạt động (ngày di chuyển, không còn giờ)
     */
    public record DayWindow(int dayNumber, String earliestStart, String latestEnd, boolean activityRequired,
                            boolean activitiesAllowed) {
    }

    /**
     * @param avgVisitMinutes  thời lượng đã xác minh, luôn có
     * @param estimatedCost    VND, null = chưa biết; đơn vị theo {@code priceUnit}
     * @param priceUnit        {@code per_person} (null tính như vậy) | {@code per_group} | {@code per_vehicle}
     * @param opensAt          "HH:mm" hoặc null nếu chưa biết giờ mở cửa
     * @param matchScore       điểm phù hợp với tiêu chí chuyến do code tính ({@code PlaceScorer}); cao = phù hợp hơn
     * @param matchedInterests sở thích của người dùng mà place này khớp
     */
    public record Candidate(String id, String name, String type, Integer avgVisitMinutes, Long estimatedCost,
                            String priceUnit, BigDecimal rating, String opensAt, String closesAt, Integer matchScore,
                            List<String> matchedInterests) {
    }
}
