package com.aitravelplanner.integrations.places;

import com.aitravelplanner.integrations.media.MediaStorage;
import com.aitravelplanner.place.persistence.DbPlaceSource;
import com.aitravelplanner.place.persistence.PlacePhotoStore;
import com.aitravelplanner.place.persistence.PlaceStore;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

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

    @Test
    void unknownMode_failsToStart() {
        runner.withPropertyValues("app.integration.places.mode=osm")
                .run(ctx -> assertThat(ctx).hasFailed());
    }
}
