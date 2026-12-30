package com.aitravelplanner.integrations.places;

import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.place.persistence.DbPlaceSource;
import com.aitravelplanner.place.persistence.PlacePhotoStore;
import com.aitravelplanner.place.persistence.PlaceStore;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** TASK-008 · FR-T008-6 · TASK-021 FR-T021-1 · R-BE-09 · ADR-E07 — chọn adapter dữ liệu địa điểm theo {@code INTEGRATION_PLACES}. */
class PlaceSourceConfigTest {

    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PlaceSourceConfig.class);

    @Test
    void mockWithoutProd_usesMockPlaceSource() {
        runner.withPropertyValues("app.integration.places.mode=mock")
                .run(ctx -> assertThat(ctx).hasSingleBean(PlaceSource.class)
                        .getBean(PlaceSource.class).isInstanceOf(MockPlaceSource.class));
    }

    @Test
    void defaultIsMock() {
        runner.run(ctx -> assertThat(ctx.getBean(PlaceSource.class)).isInstanceOf(MockPlaceSource.class));
    }

    @Test
    void mockWithProdProfile_failsToStart() {
        runner.withPropertyValues("app.integration.places.mode=mock")
                .withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    /** TASK-021 thay ca {@code real} của TASK-008 (bảng delta): {@code real} ⇒ đọc CSDL. */
    @Test
    void real_usesDbPlaceSource() {
        runner.withPropertyValues("app.integration.places.mode=real")
                .withBean(PlaceStore.class, () -> mock(PlaceStore.class))
                .withBean(PlacePhotoStore.class, () -> mock(PlacePhotoStore.class))
                .withBean(MediaStorage.class, () -> mock(MediaStorage.class))
                .run(ctx -> assertThat(ctx).hasNotFailed().getBean(PlaceSource.class)
                        .isInstanceOf(DbPlaceSource.class));
    }

    /** TASK-180 AC-T180-1 — cờ ảnh ngoài mặc định tắt; tắt thì không đọc bảng ảnh ngoài. */
    @Test
    void externalPhotos_offByDefault_readOnlyWhenOn() {
        for (boolean on : new boolean[]{false, true}) {
            PlacePhotoStore photos = mock(PlacePhotoStore.class);
            PlaceStore store = mock(PlaceStore.class);
            UUID destination = UUID.randomUUID();
            when(store.placesOf(destination)).thenReturn(List.of(mock(PlaceStore.StoredPlace.class)));
            ApplicationContextRunner r = on
                    ? runner.withPropertyValues("app.integration.places.external-photos=true") : runner;
            r.withPropertyValues("app.integration.places.mode=real")
                    .withBean(PlaceStore.class, () -> store)
                    .withBean(PlacePhotoStore.class, () -> photos)
                    .withBean(MediaStorage.class, () -> mock(MediaStorage.class))
                    .run(ctx -> {
                        // Dòng địa điểm giả không đủ dữ liệu để dựng Place; chỉ cần biết bảng nào được đọc.
                        catchThrowable(() -> ctx.getBean(PlaceSource.class).placesOf(destination));
                        verify(photos).photosOf(destination);
                        verify(photos, times(on ? 1 : 0)).externalPhotosOf(destination);
                    });
        }
    }

    @Test
    void unknownMode_failsToStart() {
        runner.withPropertyValues("app.integration.places.mode=osm")
                .run(ctx -> assertThat(ctx).hasFailed());
    }
}
