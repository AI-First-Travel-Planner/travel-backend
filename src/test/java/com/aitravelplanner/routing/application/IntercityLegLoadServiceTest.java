package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.routing.persistence.IntercityLegStore;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** TASK-035 §10 TC-17, TC-18 — tính dòng {@code private_car} còn thiếu bằng dịch vụ tuyến lúc nạp. */
class IntercityLegLoadServiceTest {

    static final UUID HN = UUID.fromString("01900000-0000-7000-8000-000000000001");
    static final UUID DN = UUID.fromString("01900000-0000-7000-8000-000000000002");

    static final String FILE = """
            {"checkedOn":"2026-12-09",
             "representativePoints":[
               {"destination":"ha_noi","name":"Nhà hát Lớn","lat":21.024192,"lng":105.857825},
               {"destination":"da_nang","name":"Bảo tàng Đà Nẵng","lat":16.0752977,"lng":108.2235705}],
             "legs":[{"from":"ha_noi","to":"da_nang","mode":"plane","durationMinutes":85,"sourceName":"Hãng bay",
                      "sourceUrl":"https://example.invalid/a","note":null}]}""";

    static IntercityLegFile file() throws Exception {
        return IntercityLegFile.read(new ByteArrayInputStream(FILE.getBytes(StandardCharsets.UTF_8)));
    }

    @SuppressWarnings("unchecked")
    static TransactionTemplate tx() {
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> ((TransactionCallback<Object>) inv.getArgument(0)).doInTransaction(null));
        return tx;
    }

    static DestinationService destinations() {
        DestinationService d = mock(DestinationService.class);
        when(d.all()).thenReturn(List.of(new Destination(HN, "ha_noi", "Hà Nội", "Asia/Ho_Chi_Minh"),
                new Destination(DN, "da_nang", "Đà Nẵng", "Asia/Ho_Chi_Minh")));
        return d;
    }

    @Test
    @SuppressWarnings("unchecked")
    void tc17_computesMissingCarRowsAndSkipsFailures() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        RoutingFakes.CountingProvider provider = new RoutingFakes.CountingProvider(p -> {
            // Lần 1 (HN → ĐN) có tuyến 13 giờ 20 phút 30 giây; lần 2 (ĐN → HN) dịch vụ lỗi.
            return calls.incrementAndGet() == 1 ? RouteResult.available(48_030, 765_000, "abc") : null;
        });
        IntercityLegStore store = mock(IntercityLegStore.class);
        when(store.replaceAll(anyList())).thenReturn(new int[]{0, 2});
        IntercityLegLoadService service = new IntercityLegLoadService(destinations(), store, provider, tx(),
                RoutingFakes.CLOCK, "vietmap");

        IntercityLegLoadService.LoadResult r = service.load(file());

        assertThat(provider.calls).containsExactly(RouteProfile.AUTO, RouteProfile.AUTO);
        assertThat(r.fileRows()).isEqualTo(1);
        assertThat(r.computedRows()).isEqualTo(1);
        assertThat(r.warnings()).hasSize(1).first().asString().contains("da_nang → ha_noi");
        org.mockito.ArgumentCaptor<List<IntercityLegStore.Row>> rows = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(store).replaceAll(rows.capture());
        IntercityLegStore.Row car = rows.getValue().stream()
                .filter(x -> x.mode() == TransportMode.PRIVATE_CAR).findFirst().orElseThrow();
        assertThat(car.fromDestinationId()).isEqualTo(HN);
        assertThat(car.toDestinationId()).isEqualTo(DN);
        assertThat(car.durationMinutes()).isEqualTo(801);
        assertThat(car.distanceMeters()).isEqualTo(765_000);
        assertThat(car.sourceName()).isEqualTo(provider.sourceName(RouteProfile.AUTO));
        assertThat(car.updatedAt()).isEqualTo(RoutingFakes.CLOCK.instant());
        IntercityLegStore.Row plane = rows.getValue().stream()
                .filter(x -> x.mode() == TransportMode.PLANE).findFirst().orElseThrow();
        assertThat(plane.updatedAt()).isEqualTo(java.time.Instant.parse("2026-12-08T17:00:00Z"));
    }

    @Test
    void tc18_mockModeDoesNotCallProvider() throws Exception {
        RoutingFakes.CountingProvider provider = new RoutingFakes.CountingProvider(p -> RouteResult.noRoute());
        IntercityLegStore store = mock(IntercityLegStore.class);
        when(store.replaceAll(anyList())).thenReturn(new int[]{0, 1});
        IntercityLegLoadService service = new IntercityLegLoadService(destinations(), store, provider, tx(),
                RoutingFakes.CLOCK, "mock");

        IntercityLegLoadService.LoadResult r = service.load(file());

        assertThat(provider.calls).isEmpty();
        assertThat(r.computedRows()).isZero();
    }
}
