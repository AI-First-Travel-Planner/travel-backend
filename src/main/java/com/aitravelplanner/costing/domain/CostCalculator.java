package com.aitravelplanner.costing.domain;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.costing.domain.CostEstimate.CategoryCost;
import com.aitravelplanner.costing.domain.CostEstimate.CostCategory;
import com.aitravelplanner.costing.domain.CostEstimate.CostStatus;
import com.aitravelplanner.costing.domain.CostEstimate.Source;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Tính chi phí ước tính theo công thức {@code itinerary-api.md} §3.8 (FR-BE-30, 31; TASK-010): hàm thuần, không I/O,
 * không gọi AI. Cùng đầu vào ⇒ cùng kết quả.
 */
public final class CostCalculator {

    private static final Set<TransportMode> PERSONAL_VEHICLES = Set.of(TransportMode.MOTORBIKE,
            TransportMode.PRIVATE_CAR);

    private CostCalculator() {
    }

    /** Giá của một khoản; {@code amountVnd = null} là thiếu giá, {@code 0} là miễn phí đã biết. */
    public record Price(Long amountVnd, Source source) {

        public Price {
            if (amountVnd != null && amountVnd < 0) {
                throw new IllegalArgumentException("amountVnd must be >= 0 or null");
            }
        }
    }

    /**
     * Ăn uống của một ngày lịch (§3.8 v0.13, TASK-080 §6): giá/người của quán trưa và quán tối đang chọn.
     *
     * @param lunch     {@code null} ⇒ ngày không có bữa trưa (ngoài giờ ngày đầu, ngày cuối); {@code Price(null)} ⇒
     *                  có bữa nhưng thiếu giá
     * @param dinner    như {@code lunch}
     * @param breakfast có tính bữa sáng; bữa sáng = giá thấp hơn trong hai quán, chỉ biết một giá thì dùng giá đó
     */
    public record DayDining(Price lunch, Price dinner, boolean breakfast) {

        /** Cùng một quán cho cả ba bữa. */
        public static DayDining same(Price price) {
            return new DayDining(price, price, true);
        }

        /** Các khoản/người của ngày: trưa, tối, sáng; không gồm cà phê. */
        List<Price> meals() {
            List<Price> out = new ArrayList<>();
            if (lunch != null) {
                out.add(lunch);
            }
            if (dinner != null) {
                out.add(dinner);
            }
            if (breakfast && !out.isEmpty()) {
                out.add(out.stream().filter(p -> p.amountVnd() != null)
                        .min(java.util.Comparator.comparingLong(Price::amountVnd))
                        .orElse(new Price(null, null)));
            }
            return out;
        }
    }

    /**
     * Lưu trú tại một điểm đến.
     *
     * @param days              số ngày được chia cho điểm đến
     * @param roomPricePerNight giá phòng/đêm của lựa chọn lưu trú 1
     */
    public record LodgingStay(UUID destinationId, int days, Price roomPricePerNight) {

        public LodgingStay {
            Objects.requireNonNull(destinationId, "destinationId");
            Objects.requireNonNull(roomPricePerNight, "roomPricePerNight");
            if (days < 1) {
                throw new IllegalArgumentException("days must be >= 1");
            }
        }
    }

    /**
     * @param travelerCount     {@code null} ⇒ tạm tính 1 người
     * @param lodging           theo thứ tự điểm đến; tổng {@code days} = số ngày lịch
     * @param diningByDay       ăn uống của từng ngày lịch (TASK-080)
     * @param attractionTickets giá vé/người của từng hoạt động có vé và không có ngân sách riêng
     * @param activityBudgets   ngân sách riêng của từng hoạt động, tiền cả nhóm, thay cho giá vé (TASK-192)
     * @param intracityLegs     chi phí từng chặng nội thành, tính theo xe cho cả nhóm
     * @param transportModes    phương tiện phương án dùng — quyết nhóm gửi xe
     */
    public record CostInput(int calendarDays, Integer travelerCount, long budgetVnd, List<LodgingStay> lodging,
                            List<DayDining> diningByDay, List<Price> attractionTickets, List<Long> activityBudgets,
                            List<Price> intracityLegs, Set<TransportMode> transportModes) {

        /** Không có hoạt động nào có ngân sách riêng. */
        public CostInput(int calendarDays, Integer travelerCount, long budgetVnd, List<LodgingStay> lodging,
                         List<DayDining> diningByDay, List<Price> attractionTickets, List<Price> intracityLegs,
                         Set<TransportMode> transportModes) {
            this(calendarDays, travelerCount, budgetVnd, lodging, diningByDay, attractionTickets, List.of(),
                    intracityLegs, transportModes);
        }

        public CostInput {
            if (calendarDays < 1) {
                throw new IllegalArgumentException("calendarDays must be >= 1");
            }
            if (travelerCount != null && travelerCount < 1) {
                throw new IllegalArgumentException("travelerCount must be >= 1 or null");
            }
            if (budgetVnd < 0) {
                throw new IllegalArgumentException("budgetVnd must be >= 0");
            }
            lodging = List.copyOf(lodging);
            diningByDay = List.copyOf(diningByDay);
            attractionTickets = List.copyOf(attractionTickets);
            activityBudgets = List.copyOf(activityBudgets);
            intracityLegs = List.copyOf(intracityLegs);
            transportModes = Set.copyOf(transportModes);
            if (lodging.isEmpty() || lodging.stream().mapToInt(LodgingStay::days).sum() != calendarDays) {
                throw new IllegalArgumentException("lodging days must sum to calendarDays");
            }
            if (diningByDay.size() != calendarDays) {
                throw new IllegalArgumentException("one dining entry per calendar day");
            }
        }
    }

    public static CostEstimate calculate(CostInput in, Instant calculatedAt) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(calculatedAt, "calculatedAt");
        boolean assumed = in.travelerCount() == null;
        int travelers = assumed ? 1 : in.travelerCount();
        long rooms = (travelers + 1L) / 2;

        List<CategoryCost> categories = new ArrayList<>();
        categories.add(lodging(in, rooms));
        List<Price> meals = in.diningByDay().stream().flatMap(d -> d.meals().stream()).toList();
        categories.add(meals.isEmpty() ? new CategoryCost(CostCategory.DINING, null, CostStatus.NOT_APPLICABLE, true,
                List.of()) : sum(CostCategory.DINING, meals, travelers, true));
        categories.add(tickets(in, travelers));
        categories.add(sum(CostCategory.TRANSPORT, in.intracityLegs(), 1, false));
        categories.add(parking(in.transportModes()));

        long known = 0;
        List<CostCategory> notIncluded = new ArrayList<>();
        for (CategoryCost c : categories) {
            if (c.amountVnd() != null) {
                known = Math.addExact(known, c.amountVnd());
            }
            if (c.status().isMissing()) {
                notIncluded.add(c.category());
            }
        }
        long contingency = contingencyOf(known);
        categories.add(new CategoryCost(CostCategory.CONTINGENCY, contingency, CostStatus.KNOWN, false, List.of()));

        long total = Math.addExact(known, contingency);
        boolean over = total > in.budgetVnd();
        return new CostEstimate(true, total, in.budgetVnd(), over, over ? total - in.budgetVnd() : 0L,
                !notIncluded.isEmpty(), notIncluded, travelers, assumed, categories, calculatedAt);
    }

    /** Dự phòng = 10% tổng đã biết, làm tròn lên bội 1.000 VND (AC-BE-30.3). */
    static long contingencyOf(long knownTotal) {
        return Math.ceilDiv(knownTotal, 10_000L) * 1_000L;
    }

    /** Σ theo điểm đến: giá phòng × số đêm × số phòng; số đêm = số ngày, điểm đến cuối trừ 1 (AC-BE-30.1). */
    private static CategoryCost lodging(CostInput in, long rooms) {
        if (in.calendarDays() == 1) {
            return new CategoryCost(CostCategory.LODGING, null, CostStatus.NOT_APPLICABLE, true, List.of());
        }
        List<Price> prices = new ArrayList<>();
        List<Long> quantities = new ArrayList<>();
        int last = in.lodging().size() - 1;
        for (int i = 0; i <= last; i++) {
            LodgingStay stay = in.lodging().get(i);
            int nights = i == last ? stay.days() - 1 : stay.days();
            if (nights > 0) {
                prices.add(stay.roomPricePerNight());
                quantities.add(nights * rooms);
            }
        }
        return aggregate(CostCategory.LODGING, prices, quantities, true);
    }

    /** ⏳ OQ-BE-08: chưa có nguồn giá gửi xe ⇒ dùng xe cá nhân thì {@code unknown}, không thì không áp dụng. */
    private static CategoryCost parking(Set<TransportMode> modes) {
        boolean applies = modes.stream().anyMatch(PERSONAL_VEHICLES::contains);
        return new CategoryCost(CostCategory.PARKING, null,
                applies ? CostStatus.UNKNOWN : CostStatus.NOT_APPLICABLE, false, List.of());
    }

    /** Σ ngân sách riêng + Σ giá vé của hoạt động không có ngân sách riêng × số người (§3.8, TASK-192). */
    private static CategoryCost tickets(CostInput in, long travelers) {
        List<Price> prices = new ArrayList<>(in.attractionTickets());
        List<Long> quantities = new ArrayList<>(in.attractionTickets().stream().map(p -> travelers).toList());
        for (Long budget : in.activityBudgets()) {
            prices.add(new Price(budget, null));
            quantities.add(1L);
        }
        return aggregate(CostCategory.ATTRACTION_TICKETS, prices, quantities, false);
    }

    private static CategoryCost sum(CostCategory category, List<Price> prices, long quantity, boolean topChoice) {
        return aggregate(category, prices, prices.stream().map(p -> quantity).toList(), topChoice);
    }

    /** Cộng các khoản đã biết; có khoản thiếu ⇒ {@code partial} (còn phần đã biết) hoặc {@code unknown}. */
    private static CategoryCost aggregate(CostCategory category, List<Price> prices, List<Long> quantities,
                                          boolean topChoice) {
        long total = 0;
        int knownCount = 0;
        List<Source> sources = new ArrayList<>();
        for (int i = 0; i < prices.size(); i++) {
            Price price = prices.get(i);
            if (price.amountVnd() == null) {
                continue;
            }
            knownCount++;
            total = Math.addExact(total, Math.multiplyExact(price.amountVnd(), quantities.get(i)));
            if (price.source() != null && !sources.contains(price.source())) {
                sources.add(price.source());
            }
        }
        if (knownCount == prices.size()) {
            return new CategoryCost(category, total, CostStatus.KNOWN, topChoice, sources);
        }
        if (knownCount == 0) {
            return new CategoryCost(category, null, CostStatus.UNKNOWN, topChoice, sources);
        }
        return new CategoryCost(category, total, CostStatus.PARTIAL, topChoice, sources);
    }
}
