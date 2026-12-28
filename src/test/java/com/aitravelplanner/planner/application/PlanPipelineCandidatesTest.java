package com.aitravelplanner.planner.application;

import com.aitravelplanner.integrations.ai.MockPlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel;
import com.aitravelplanner.integrations.ai.PlannerModel.Candidate;
import com.aitravelplanner.integrations.ai.PlannerModel.DayChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.OptionChoice;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerRequest;
import com.aitravelplanner.integrations.ai.PlannerModel.PlannerResponse;
import com.aitravelplanner.integrations.places.MockPlaceSource;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.planner.application.PlanPipeline.PipelineResult;
import com.aitravelplanner.planner.application.PlanPipeline.RejectReason;
import com.aitravelplanner.planner.domain.PlanningInput;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.aitravelplanner.planner.application.PipelineFixtures.DA_NANG;
import static com.aitravelplanner.planner.application.PipelineFixtures.HOI_AN;
import static com.aitravelplanner.planner.application.PipelineFixtures.ids;
import static com.aitravelplanner.planner.application.PipelineFixtures.input;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeService;
import static com.aitravelplanner.planner.application.PipelineFixtures.placeServicePlus;
import static com.aitravelplanner.planner.application.PipelineFixtures.retained;
import static org.assertj.core.api.Assertions.assertThat;

/** Danh sách gửi AI chỉ có điểm tham quan; quán ăn, chỗ ở vẫn do code chọn từ đủ dữ liệu (TASK-158 TC-07 → 10). */
class PlanPipelineCandidatesTest {

    final List<PlannerRequest> sent = new ArrayList<>();

    PipelineResult run(PlannerModel model, PlanningInput in) {
        PlannerModel spy = req -> {
            sent.add(req);
            return model.plan(req);
        };
        return new PlanPipeline(placeService(), spy, 15).run(in, s -> { }, ids());
    }

    static List<UUID> idsOf(PlaceType type, UUID destination) {
        return new MockPlaceSource().placesOf(destination).stream().filter(p -> p.type() == type).map(Place::id)
                .toList();
    }

    @Test
    void sendsEveryAttractionOnly_optionsStillHaveDiningAndLodging() {
        PipelineResult r = run(new MockPlannerModel(), input(9_000_000L, 3, DA_NANG, HOI_AN));

        List<UUID> attractions = new ArrayList<>(idsOf(PlaceType.ATTRACTION, DA_NANG));
        attractions.addAll(idsOf(PlaceType.ATTRACTION, HOI_AN));
        assertThat(sent).isNotEmpty().allSatisfy(req -> {
            assertThat(req.candidates()).extracting(Candidate::type).containsOnly(PlaceType.ATTRACTION);
            assertThat(req.candidates()).extracting(Candidate::id).containsExactlyElementsOf(attractions);
        });
        assertThat(r.options()).isNotEmpty().allSatisfy(o -> {
            assertThat(o.stayChoices().lodging()).hasSize(2)
                    .allSatisfy(l -> assertThat(l.choices()).isNotEmpty());
            assertThat(o.stayChoices().diningByDay()).hasSize(3).allSatisfy(d -> assertThat(d).isNotEmpty());
        });
    }

    @Test
    void retainedDining_isStillSent_soItsIdIsKnown() {
        UUID dining = idsOf(PlaceType.DINING, DA_NANG).get(0);
        run(new MockPlannerModel(), input(9_000_000L, 2, DA_NANG).withRetained(List.of(
                retained(1, dining.toString().substring(32), "12:00", "13:00", true, false))));

        assertThat(sent).isNotEmpty().allSatisfy(req -> {
            assertThat(req.retained()).extracting(PlannerModel.Retained::placeId).containsExactly(dining);
            assertThat(req.candidates()).filteredOn(c -> c.type() != PlaceType.ATTRACTION)
                    .extracting(Candidate::id).containsExactly(dining);
        });
    }

    @Test
    void overLimit_retainedAttractionIsSentOnTopOf60() {
        List<UUID> all = placeServicePlus(80).placesOf(DA_NANG).stream()
                .filter(p -> p.type() == PlaceType.ATTRACTION).map(Place::id).toList();
        UUID last = all.get(all.size() - 1);
        PlannerModel spy = req -> {
            sent.add(req);
            return new MockPlannerModel().plan(req);
        };
        new PlanPipeline(placeServicePlus(80), spy, 15).run(input(9_000_000L, 2, DA_NANG).withRetained(List.of(
                retained(1, last.toString().substring(32), "09:00", "10:00", true, false))), s -> { }, ids());

        assertThat(sent).isNotEmpty().allSatisfy(req -> assertThat(req.candidates()).hasSize(61)
                .extracting(Candidate::id).contains(last).isSubsetOf(all));
    }

    @Test
    void aiReturnsDining_rejectedAsNotAttraction() {
        UUID dining = idsOf(PlaceType.DINING, DA_NANG).get(0);
        UUID sight = idsOf(PlaceType.ATTRACTION, DA_NANG).get(0);
        PipelineResult r = run(req -> new PlannerResponse(List.of(new OptionChoice(List.of(
                new DayChoice(1, List.of(sight, dining), List.of(), List.of()))))), input(9_000_000L, 1, DA_NANG));

        assertThat(r.rejected()).extracting(PlanPipeline.RejectedPlace::reason).contains(RejectReason.NOT_ATTRACTION);
        assertThat(r.options()).isNotEmpty().allSatisfy(o -> assertThat(o.plan().days().get(0).activities())
                .extracting(a -> a.place().id()).doesNotContain(dining));
    }
}
