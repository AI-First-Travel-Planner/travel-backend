package com.aitravelplanner.trip.application;

import com.aitravelplanner.integrations.geocoding.GeocodedPlace;
import com.aitravelplanner.integrations.geocoding.GeocodingClient;
import com.aitravelplanner.trip.persistence.DestinationEntity;
import com.aitravelplanner.trip.persistence.DestinationRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DestinationServiceTest {

    private static final UUID DA_NANG_ID = UUID.fromString("01900000-0000-7000-8000-000000000002");
    private static final UUID DA_LAT_ID = UUID.fromString("01900000-0000-7000-8000-000000000004");
    private static final UUID TP_HCM_ID = UUID.fromString("01900000-0000-7000-8000-000000000005");

    private static List<DestinationEntity> seedEntities() {
        return List.of(
                DestinationEntity.create(DA_NANG_ID, "da_nang", "Đà Nẵng", "Asia/Ho_Chi_Minh", 2),
                DestinationEntity.create(DA_LAT_ID, "da_lat", "Đà Lạt", "Asia/Ho_Chi_Minh", 4),
                DestinationEntity.create(TP_HCM_ID, "tp_hcm", "TP.HCM", "Asia/Ho_Chi_Minh", 5)
        );
    }

    @Test
    void mockMode_withoutQuery_readsDatabaseOnly() {
        DestinationRepository repo = mock(DestinationRepository.class);
        GeocodingClient geo = mock(GeocodingClient.class);
        when(repo.findAllByOrderBySortOrderAsc()).thenReturn(seedEntities());

        DestinationService service = new DestinationService(repo, geo, null, "mock");
        DestinationService.Page page = service.page(null, 20, 0);

        assertThat(page.items()).hasSize(3);
        verify(geo, never()).search(anyString(), anyInt());
    }

    @Test
    void mockMode_withQuery_filtersDatabaseInMemory() {
        DestinationRepository repo = mock(DestinationRepository.class);
        GeocodingClient geo = mock(GeocodingClient.class);
        when(repo.findAllByOrderBySortOrderAsc()).thenReturn(seedEntities());

        DestinationService service = new DestinationService(repo, geo, null, "mock");
        DestinationService.Page page = service.page("da", 20, 0);

        assertThat(page.items()).extracting(d -> d.code()).containsExactly("da_nang", "da_lat");
        verify(geo, never()).search(anyString(), anyInt());
    }

    @Test
    void realMode_blankQuery_readsDatabaseWithoutCallingMapbox() {
        DestinationRepository repo = mock(DestinationRepository.class);
        GeocodingClient geo = mock(GeocodingClient.class);
        when(repo.findAllByOrderBySortOrderAsc()).thenReturn(seedEntities());

        DestinationService service = new DestinationService(repo, geo, null, "real");
        DestinationService.Page page = service.page("   ", 20, 0);

        assertThat(page.items()).hasSize(3);
        verify(geo, never()).search(anyString(), anyInt());
    }

    @Test
    void realMode_matchingExistingCity_reusesDbRecordWithoutInsert() {
        DestinationRepository repo = mock(DestinationRepository.class);
        GeocodingClient geo = mock(GeocodingClient.class);
        when(repo.findAllByOrderBySortOrderAsc()).thenReturn(seedEntities());
        when(geo.search("ho chi minh", 10)).thenReturn(List.of(
                new GeocodedPlace("mb.hcm", "Thành phố Hồ Chí Minh", "Thành phố Hồ Chí Minh, Việt Nam",
                        "place", "TP.HCM", "VN", new BigDecimal("10.776900"), new BigDecimal("106.700900")),
                new GeocodedPlace("mb.dn", "Thành phố Đà Nẵng", "Đà Nẵng, Việt Nam",
                        "place", "Đà Nẵng", "VN", new BigDecimal("16.054400"), new BigDecimal("108.202200"))
        ));

        DestinationService service = new DestinationService(repo, geo, null, "real");
        DestinationService.Page page = service.page("ho chi minh", 20, 0);

        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).id()).isEqualTo(TP_HCM_ID);
        assertThat(page.items().get(0).code()).isEqualTo("tp_hcm");
        assertThat(page.items().get(1).id()).isEqualTo(DA_NANG_ID);
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void realMode_newCity_savesToDatabaseAndDeduplicatesSamePlace() {
        DestinationRepository repo = mock(DestinationRepository.class);
        GeocodingClient geo = mock(GeocodingClient.class);
        when(repo.findAllByOrderBySortOrderAsc()).thenReturn(seedEntities());
        when(repo.saveAndFlush(any(DestinationEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(geo.search("nha trang", 10)).thenReturn(List.of(
                new GeocodedPlace("mb.nt1", "Nha Trang", "Nha Trang, Khánh Hòa", "place", "Khánh Hòa", "VN",
                        new BigDecimal("12.238800"), new BigDecimal("109.196700")),
                new GeocodedPlace("mb.nt2", "Thành phố Nha Trang", "Nha Trang, Khánh Hòa", "district", "Khánh Hòa", "VN",
                        new BigDecimal("12.240000"), new BigDecimal("109.190000"))
        ));

        DestinationService service = new DestinationService(repo, geo, null, "real");
        DestinationService.Page page = service.page("nha trang", 20, 0);

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).code()).isEqualTo("nha_trang");
        assertThat(page.items().get(0).name()).isEqualTo("Nha Trang");
        assertThat(page.items().get(0).timezone()).isEqualTo("Asia/Ho_Chi_Minh");
    }

    @Test
    void uniqueCode_truncatesTo16CharsAndResolvesCollisions() {
        Set<String> used = new LinkedHashSet<>(Set.of("ha_noi", "nha_trang", "nha_trang_2"));
        assertThat(DestinationService.uniqueCode("nha trang", used)).isEqualTo("nha_trang_3");

        String longCode = DestinationService.uniqueCode("thanh pho buon ma thuot dak lak", used);
        assertThat(longCode.length()).isLessThanOrEqualTo(16);
        assertThat(longCode).doesNotEndWith("_");

        used.add(longCode);
        String collidedLong = DestinationService.uniqueCode("thanh pho buon ma thuot dak lak", used);
        assertThat(collidedLong.length()).isLessThanOrEqualTo(16);
        assertThat(collidedLong).endsWith("_2");
    }
}
