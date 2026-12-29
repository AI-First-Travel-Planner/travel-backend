package com.aitravelplanner.trip.application;

import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.integrations.places.PhotoDownloader;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.trip.application.DestinationPhotoFileTest.file;
import static com.aitravelplanner.trip.application.DestinationPhotoFileTest.photo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-174 TC-01 → TC-08 · AC-T174-1 → 6, 8 — nạp ảnh điểm đến vào Postgres thật, kho ảnh giả. */
@WebLayerTest
class DestinationPhotoLoadIT {

    private static final String ROWS = "SELECT * FROM destination_photo ORDER BY destination_id, position";

    @Autowired
    MockMvc mvc;

    @Autowired
    DestinationPhotoLoadService service;

    @Autowired
    MockMediaStorage storage;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    PhotoDownloader downloader;

    @BeforeEach
    void images() throws Exception {
        clean();
        image("A.jpg", 1600, 900);
        image("B.jpg", 1200, 800);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM destination_photo");
        storage.clear();
    }

    private void image(String name, int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpg", out);
        when(downloader.download(endsWith("/" + name))).thenReturn(out.toByteArray());
    }

    private String destinations(String query) throws Exception {
        return mvc.perform(get(ApiPaths.TRIP_DESTINATIONS + query)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private List<String> publicIds() {
        return jdbc.queryForList("SELECT public_id FROM destination_photo ORDER BY destination_id, position",
                String.class);
    }

    @Test
    void tc01_noPhotos_emptyListAndNullCover() throws Exception {
        List<Map<String, Object>> data = JsonPath.read(destinations(""), "$.data");

        assertThat(data).hasSize(6).allSatisfy(d -> {
            assertThat(d.get("photos")).isEqualTo(List.of());
            assertThat(d).containsEntry("coverPhoto", null);
        });
    }

    @Test
    void tc02_load_thenCatalogHasPhotosInOrder() throws Exception {
        DestinationPhotoLoadService.LoadResult r = service.load(
                file(photo("ha_noi", "B.jpg"), photo("hoi_an", "A.jpg"), photo("ha_noi", "A.jpg")));

        assertThat(r.photosByDestination()).isEqualTo(Map.of("ha_noi", 2, "hoi_an", 1));
        assertThat(r.uploaded()).isEqualTo(2);
        assertThat(r.deleted()).isZero();
        String body = destinations("");
        assertThat(JsonPath.<List<String>>read(body, "$.data[0].photos[*].author"))
                .containsExactly("Tác giả B.jpg", "Tác giả A.jpg");
        assertThat(JsonPath.<List<Integer>>read(body, "$.data[0].photos[*].width")).containsExactly(1200, 1600);
        assertThat(JsonPath.<List<Integer>>read(body, "$.data[0].photos[*].height")).containsExactly(800, 900);
        Map<String, Object> first = JsonPath.read(body, "$.data[0].photos[0]");
        Map<String, Object> cover = JsonPath.read(body, "$.data[0].coverPhoto");
        assertThat(first.keySet()).containsExactlyInAnyOrder("url", "width", "height", "author", "license",
                "licenseUrl", "sourceUrl");
        assertThat((String) first.get("url")).doesNotContain("missing").doesNotContain("thumb");
        assertThat((String) cover.get("url")).isEqualTo(first.get("url") + "?thumb=1");
        assertThat(cover).containsEntry("width", 320).containsEntry("height", 320)
                .containsEntry("author", "Tác giả B.jpg").containsEntry("license", "CC BY-SA 4.0")
                .containsEntry("licenseUrl", "https://creativecommons.org/licenses/by-sa/4.0")
                .containsEntry("sourceUrl", "https://commons.wikimedia.org/wiki/File:B.jpg");
        assertThat(JsonPath.<List<?>>read(body, "$.data[1].photos")).isEmpty();
        assertThat(JsonPath.<List<?>>read(body, "$.data[2].photos")).hasSize(1);
        assertThat(publicIds()).allSatisfy(id -> assertThat(id).contains("/destinations/"));

        String page = destinations("?limit=1&offset=2");
        assertThat(JsonPath.<List<String>>read(page, "$.data[*].code")).containsExactly("hoi_an");
        assertThat(JsonPath.<List<?>>read(page, "$.data[0].photos")).hasSize(1);
    }

    @Test
    void tc03_loadTwice_noDownload_sameRows() throws Exception {
        DestinationPhotoFile f = file(photo("ha_noi", "A.jpg"), photo("ha_noi", "B.jpg"));
        service.load(f);
        List<Map<String, Object>> before = jdbc.queryForList(ROWS);
        clearInvocations(downloader);

        assertThat(service.load(f).uploaded()).isZero();

        verifyNoInteractions(downloader);
        assertThat(jdbc.queryForList(ROWS)).isEqualTo(before).hasSize(2);
    }

    @Test
    void tc04_oneDownloadFails_dbUnchanged_uploadedPhotoReused() throws Exception {
        service.load(file(photo("ha_noi", "A.jpg")));
        List<Map<String, Object>> before = jdbc.queryForList(ROWS);
        when(downloader.download(endsWith("/C.jpg"))).thenThrow(new PhotoDownloader.DownloadException("http 500"));

        assertThatThrownBy(() -> service.load(file(photo("ha_noi", "B.jpg"), photo("ha_noi", "C.jpg"))))
                .isInstanceOf(PhotoDownloader.DownloadException.class);

        assertThat(jdbc.queryForList(ROWS)).isEqualTo(before);
        assertThat(service.load(file(photo("ha_noi", "B.jpg"))).uploaded()).isZero();
    }

    @Test
    void tc05_removedPhoto_rowGoneThenStoreGone_storeFailureReported() throws Exception {
        service.load(file(photo("ha_noi", "A.jpg"), photo("da_lat", "B.jpg")));
        List<String> ids = publicIds();

        DestinationPhotoLoadService.LoadResult r = service.load(file(photo("da_lat", "B.jpg")));
        assertThat(r.deleted()).isEqualTo(1);
        assertThat(r.notDeleted()).isEmpty();
        assertThat(publicIds()).containsExactly(ids.get(1));
        assertThat(storage.contains(ids.get(0))).isFalse();

        storage.failNextDeletes(1);
        assertThat(service.load(file()).notDeleted()).containsExactly(ids.get(1));
        assertThat(publicIds()).isEmpty();
    }

    @Test
    void tc05_photoSharedByTwoDestinations_droppedFromOne_staysInStore() throws Exception {
        service.load(file(photo("ha_noi", "A.jpg"), photo("da_lat", "A.jpg")));

        assertThat(service.load(file(photo("da_lat", "A.jpg"))).deleted()).isZero();

        assertThat(publicIds()).singleElement().satisfies(id -> assertThat(storage.contains(id)).isTrue());
    }

    @Test
    void tc05_dbWriteFails_oldRowsAndOldPhotoKept() throws Exception {
        service.load(file(photo("ha_noi", "A.jpg")));
        List<Map<String, Object>> before = jdbc.queryForList(ROWS);
        jdbc.execute("ALTER TABLE destination_photo ADD CONSTRAINT tc05_reject_b CHECK (author NOT LIKE '%B.jpg')");
        try {
            assertThatThrownBy(() -> service.load(file(photo("ha_noi", "B.jpg"))))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.execute("ALTER TABLE destination_photo DROP CONSTRAINT tc05_reject_b");
        }

        assertThat(jdbc.queryForList(ROWS)).isEqualTo(before);
        assertThat(storage.contains(publicIds().get(0))).isTrue();
    }

    @Test
    void tc06_portraitSquareOrNarrow_rejected_nothingLeftBehind() throws Exception {
        service.load(file(photo("ha_noi", "A.jpg")));
        List<Map<String, Object>> before = jdbc.queryForList(ROWS);
        int[][] sizes = {{1199, 800}, {1200, 1200}, {1200, 1600}};
        for (int i = 0; i < sizes.length; i++) {
            String name = "bad" + i + ".jpg";
            image(name, sizes[i][0], sizes[i][1]);

            assertThatThrownBy(() -> service.load(file(photo("ha_noi", "A.jpg"), photo("ha_noi", name))))
                    .isInstanceOfSatisfying(DestinationPhotoLoadService.LoadRejectedException.class,
                            e -> assertThat(e.issues()).singleElement().asString().contains(name));

            assertThat(jdbc.queryForList(ROWS)).as(name).isEqualTo(before);
            // ảnh vừa tải không còn ở kho ⇒ lần sau phải tải lại
            clearInvocations(downloader);
            image(name, 1200, 800);
            assertThat(service.load(file(photo("ha_noi", "A.jpg"), photo("ha_noi", name))).uploaded()).isEqualTo(1);
            service.load(file(photo("ha_noi", "A.jpg")));
        }
    }

    @Test
    void tc06_badSizeThenDownloadFails_badPhotoNotLeftInStore() throws Exception {
        image("small.jpg", 1199, 800);
        when(downloader.download(endsWith("/C.jpg"))).thenThrow(new PhotoDownloader.DownloadException("http 500"));

        assertThatThrownBy(() -> service.load(file(photo("ha_noi", "small.jpg"), photo("ha_noi", "C.jpg"))))
                .isInstanceOf(PhotoDownloader.DownloadException.class);

        // ảnh sai cỡ không còn ở kho ⇒ lần sau phải tải lại
        image("small.jpg", 1200, 800);
        assertThat(service.load(file(photo("ha_noi", "small.jpg"))).uploaded()).isEqualTo(1);
    }

    @Test
    void tc06_badPhotoNotDeletedFromStore_reported() throws Exception {
        image("small.jpg", 1199, 800);
        storage.failNextDeletes(1);

        assertThatThrownBy(() -> service.load(file(photo("ha_noi", "small.jpg"))))
                .isInstanceOfSatisfying(DestinationPhotoLoadService.LoadRejectedException.class,
                        e -> assertThat(e.issues()).hasSize(2)
                                .anySatisfy(i -> assertThat(i).contains("chưa xoá được ở kho").contains("/destinations/")));
    }

    @Test
    void tc07_invalidFile_rejectedBeforeDownload() throws Exception {
        clearInvocations(downloader);
        DestinationPhotoFile bad = file(photo("ha_noi", "A.jpg"), photo("ha_long", "B.jpg"));

        assertThatThrownBy(() -> service.load(bad))
                .isInstanceOf(DestinationPhotoLoadService.LoadRejectedException.class);

        verifyNoInteractions(downloader);
        assertThat(publicIds()).isEmpty();
    }

    @Test
    void tc08_tableHasNoSignedUrl() throws Exception {
        service.load(file(photo("ha_noi", "A.jpg")));
        destinations("");

        assertThat(jdbc.queryForList(ROWS)).singleElement().satisfies(row -> row.forEach((column, value) -> {
            if (!column.equals("license_url") && !column.equals("source_url")) {
                assertThat(String.valueOf(value)).as(column).doesNotContain("http");
            }
        }));
    }
}
