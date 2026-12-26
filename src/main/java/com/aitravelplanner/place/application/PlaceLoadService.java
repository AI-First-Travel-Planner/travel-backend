package com.aitravelplanner.place.application;

import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.place.application.PlaceFileValidator.Issue;
import com.aitravelplanner.place.domain.Place.DataStatus;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.Place.PriceUnit;
import com.aitravelplanner.place.persistence.PlaceStore;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Kiểm và nạp tệp địa điểm của một điểm đến (TASK-020 FR-T020-2 → FR-T020-4, TASK-029). {@code load} ghi trong một giao dịch có
 * khoá tư vấn theo điểm đến; lỗi bất kỳ ⇒ không ghi gì.
 */
@Service
public class PlaceLoadService {

    /** Kết quả {@code validate}. */
    public record ValidateResult(List<Issue> errors, PlaceFileValidator.Coverage coverage) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    /** Kết quả {@code load} thành công. */
    public record LoadResult(String destination, int inserted, int updated, int deleted, int retired,
                             PlaceFileValidator.Coverage coverage) {
    }

    /** {@code load} bị từ chối: lỗi tệp, hoặc {@code sourceRef} thuộc điểm đến khác. Không có gì được ghi. */
    public static final class LoadRejectedException extends RuntimeException {
        private final transient List<Issue> issues;

        LoadRejectedException(List<Issue> issues) {
            super("place load rejected: " + issues.size() + " issue(s)");
            this.issues = List.copyOf(issues);
        }

        public List<Issue> issues() {
            return issues;
        }
    }

    private final DestinationService destinations;
    private final PlaceStore store;
    private final List<PlaceUsagePort> usages;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PlaceLoadService(DestinationService destinations, PlaceStore store, List<PlaceUsagePort> usages,
                            TransactionTemplate tx, Clock clock) {
        this.destinations = destinations;
        this.store = store;
        this.usages = usages;
        this.tx = tx;
        this.clock = clock;
    }

    /** Không ghi bảng địa điểm (AC-T020-5). */
    public ValidateResult validate(PlaceFile file) {
        PlaceFileValidator.Result r = PlaceFileValidator.validate(file, codes());
        return new ValidateResult(r.errors(), r.coverage());
    }

    /** Kiểm rồi ghi một giao dịch (AC-T020-1 → AC-T020-4, AC-T020-8). */
    public LoadResult load(PlaceFile file) {
        PlaceFileValidator.Result r = PlaceFileValidator.validate(file, codes());
        if (!r.ok()) {
            throw new LoadRejectedException(r.errors());
        }
        Destination destination = destinations.all().stream()
                .filter(d -> d.code().equals(file.destination()))
                .findFirst().orElseThrow();
        return tx.execute(status -> write(destination, file, r.coverage()));
    }

    private LoadResult write(Destination destination, PlaceFile file, PlaceFileValidator.Coverage coverage) {
        UUID destinationId = destination.id();
        store.lockDestination(destinationId);

        Set<String> refs = file.places().stream().map(PlaceFile.Entry::sourceRef)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<String> foreign = store.ownedByOtherDestination(destinationId, refs);
        if (!foreign.isEmpty()) {
            throw new LoadRejectedException(foreign.stream()
                    .map(ref -> new Issue(ref, "sourceRef", "đã thuộc điểm đến khác")).toList());
        }

        Map<String, UUID> existing = store.idsBySourceRef(destinationId);
        Map<UUID, String> removed = new java.util.HashMap<>();
        existing.forEach((ref, id) -> {
            if (!refs.contains(ref)) {
                removed.put(id, ref);
            }
        });
        // OQ-BE-12 (Bình chốt 08/12/2026, TASK-029): còn được tham chiếu ⇒ ẩn, giữ dòng và id; không ⇒ xoá.
        Set<UUID> used = new HashSet<>();
        if (!removed.isEmpty()) {
            for (PlaceUsagePort usage : usages) {
                used.addAll(usage.inUse(removed.keySet()));
            }
        }
        Set<UUID> toDelete = new HashSet<>(removed.keySet());
        toDelete.removeAll(used);

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        List<PlaceStore.Row> rows = new ArrayList<>();
        List<PlaceStore.Period> periods = new ArrayList<>();
        List<PlaceStore.ClosedDate> closedDates = new ArrayList<>();
        int inserted = 0;
        for (PlaceFile.Entry e : file.places()) {
            UUID id = existing.get(e.sourceRef());
            if (id == null) {
                id = UuidV7.next();
                inserted++;
            }
            rows.add(row(id, destinationId, e));
            if (e.openingHours() != null) {
                for (PlaceFile.Day day : e.openingHours().weekly()) {
                    if (day.isClosed()) {
                        periods.add(new PlaceStore.Period(UuidV7.next(), id, day.dayOfWeek(), true, null, null));
                        continue;
                    }
                    for (PlaceFile.Period p : day.periods()) {
                        periods.add(new PlaceStore.Period(UuidV7.next(), id, day.dayOfWeek(), false,
                                PlaceFileValidator.time(p.open()), PlaceFileValidator.time(p.close())));
                    }
                }
                if (e.openingHours().closedDates() != null) {
                    for (String d : e.openingHours().closedDates()) {
                        closedDates.add(new PlaceStore.ClosedDate(id, PlaceFileValidator.parseDate(d).orElseThrow()));
                    }
                }
            }
        }

        store.deleteByIds(toDelete);
        store.retire(used, now);
        store.deleteHoursOf(rows.stream().map(PlaceStore.Row::id).toList());
        store.upsert(rows, now);
        store.insertPeriods(periods);
        store.insertClosedDates(closedDates);
        return new LoadResult(destination.code(), inserted, rows.size() - inserted, toDelete.size(), used.size(),
                coverage);
    }

    private static PlaceStore.Row row(UUID id, UUID destinationId, PlaceFile.Entry e) {
        PlaceType type = PlaceType.parse(e.type()).orElseThrow();
        PriceUnit unit = type == PlaceType.LODGING ? PriceUnit.PER_ROOM_NIGHT : PriceUnit.PER_PERSON;
        PlaceFile.OpeningHours oh = e.openingHours();
        PlaceFile.VisitDuration vd = e.visitDuration();
        PlaceFile.Price price = e.price();
        return new PlaceStore.Row(id, destinationId, e.sourceRef(), type.value(), e.name().trim(),
                e.coordinates() == null ? null : e.coordinates().lat(),
                e.coordinates() == null ? null : e.coordinates().lng(),
                List.copyOf(e.interestTags()), e.dishes() == null ? null : List.copyOf(e.dishes()),
                vd == null ? null : vd.minutes(), vd == null ? null : vd.source().name(),
                vd == null ? null : updatedAt(vd.source()),
                price == null ? null : price.amountVnd(), unit.value(),
                price == null ? null : price.source().name(), price == null ? null : updatedAt(price.source()),
                e.providerUrl(),
                (oh == null ? DataStatus.UNKNOWN : DataStatus.KNOWN).value(),
                oh == null ? null : oh.source().name(), oh == null ? null : updatedAt(oh.source()),
                e.source().name(), updatedAt(e.source()),
                e.address() == null ? null : e.address().trim(), e.category(),
                e.introduction() == null ? null : e.introduction().text().trim(),
                e.introduction() == null ? null : e.introduction().sourceUrl(),
                e.diningCategory(), e.phone());
    }

    private static Instant updatedAt(PlaceFile.Source s) {
        return s.updatedAt() == null ? null : PlaceFileValidator.parseInstant(s.updatedAt()).orElseThrow();
    }

    private Set<String> codes() {
        return destinations.all().stream().map(Destination::code).collect(Collectors.toSet());
    }
}
