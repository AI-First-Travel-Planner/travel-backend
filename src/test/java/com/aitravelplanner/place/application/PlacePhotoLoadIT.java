package com.aitravelplanner.place.application;

import com.aitravelplanner.integrations.media.MockMediaStorage;
import com.aitravelplanner.integrations.places.PhotoDownloader;
import com.aitravelplanner.place.application.PlaceLoadService.LoadRejectedException;
import com.aitravelplanner.support.WebLayerTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.aitravelplanner.integrations.identity.MockIdentityProvider.TOKEN_USER_A;
import static com.aitravelplanner.place.application.PlacePhotoFileTest.REF;
import static com.aitravelplanner.place.application.PlacePhotoFileTest.file;
import static com.aitravelplanner.place.application.PlacePhotoFileTest.photo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** TASK-115 TC-04 → TC-08 · AC-T115-1, 3 → 6 — nạp ảnh địa điểm vào Postgres thật, kho ảnh giả. */
@WebLayerTest
@TestPropertySource(properties = "app.integration.places.mode=real")
class PlacePhotoLoadIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    PlaceLoadService places;

    @Autowired
    PlacePhotoLoadService service;

    @Autowired
    MockMediaStorage storage;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    PhotoDownloader downloader;

    @BeforeEach
    void load() throws Exception {
        places.load(PlaceFileValidatorTest.parse(PlaceFileValidatorTest.sample()));
        when(downloader.download(endsWith("A.jpg"))).thenReturn(jpeg(40, 30));
        when(downloader.download(endsWith("B.jpg"))).thenReturn(jpeg(30, 40));
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM place");
        storage.clear();
    }

    private static byte[] jpeg(int width, int height) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "jpg", out);
        return out.toByteArray();
    }

    private String detail(String sourceRef) throws Exception {
        UUID id = jdbc.queryForObject("SELECT id FROM place WHERE source_ref = ?", UUID.class, sourceRef);
        return mvc.perform(get("/api/app/v1/place/places/" + id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN_USER_A))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private List<String> publicIds() {
        return jdbc.queryForList("SELECT public_id FROM place_photo ORDER BY place_id, position", String.class);
    }

    @Test
    void tc04_load_thenDetailHasPhotosInOrder() throws Exception {
        PlacePhotoLoadService.LoadResult r = service.load(file(photo(REF, "A.jpg"), photo(REF, "B.jpg")));

        assertThat(r.photos()).isEqualTo(2);
        assertThat(r.uploaded()).isEqualTo(2);
        assertThat(r.deleted()).isZero();
        String body = detail(REF);
        assertThat(JsonPath.<List<String>>read(body, "$.data.photos[*].author"))
                .containsExactly("Tác giả A.jpg", "Tác giả B.jpg");
        assertThat(JsonPath.<List<Integer>>read(body, "$.data.photos[*].width")).containsExactly(40, 30);
        assertThat(JsonPath.<List<Integer>>read(body, "$.data.photos[*].height")).containsExactly(30, 40);
        Map<String, Object> cover = JsonPath.read(body, "$.data.place.coverPhoto");
        assertThat(JsonPath.<String>read(body, "$.data.photos[0].url")).doesNotContain("thumb");
        assertThat((String) cover.get("url")).endsWith("?thumb=1");
        assertThat(cover).containsEntry("width", 320).containsEntry("height", 320)
                .containsEntry("author", "Tác giả A.jpg")
                .containsEntry("license", "CC BY-SA 4.0")
                .containsEntry("licenseUrl", "https://creativecommons.org/licenses/by-sa/4.0")
                .containsEntry("sourceUrl", "https://commons.wikimedia.org/wiki/File:A.jpg");
        assertThat(publicIds()).hasSize(2).allSatisfy(id -> {
            assertThat(id).contains("/places/");
            assertThat(storage.contains(id)).isTrue();
            assertThat((String) cover.get("url")).doesNotContain("missing");
        });
        assertThat(JsonPath.<List<?>>read(detail("manual:bia-hoi-ta-hien"), "$.data.photos")).isEmpty();
    }

    @Test
    void tc05_loadTwice_noDownload_sameRows() throws Exception {
        PlacePhotoFile f = file(photo(REF, "A.jpg"), photo(REF, "B.jpg"));
        service.load(f);
        List<Map<String, Object>> before = jdbc.queryForList("SELECT * FROM place_photo ORDER BY position");
        clearInvocations(downloader);

        PlacePhotoLoadService.LoadResult again = service.load(f);

        assertThat(again.uploaded()).isZero();
        verifyNoMoreInteractions(downloader);
        assertThat(jdbc.queryForList("SELECT * FROM place_photo ORDER BY position")).isEqualTo(before);
        // Nạp lại dữ liệu địa điểm giữ nguyên ảnh
        places.load(PlaceFileValidatorTest.parse(PlaceFileValidatorTest.sample()));
        assertThat(publicIds()).hasSize(2);
    }

    @Test
    void tc06_oneDownloadFails_dbUnchanged_uploadedPhotoReused() throws Exception {
        service.load(file(photo(REF, "A.jpg")));
        List<String> before = publicIds();
        when(downloader.download(endsWith("C.jpg"))).thenThrow(new PhotoDownloader.DownloadException("http 500"));

        assertThatThrownBy(() -> service.load(file(photo(REF, "B.jpg"), photo(REF, "C.jpg"))))
                .isInstanceOf(PhotoDownloader.DownloadException.class);

        assertThat(publicIds()).isEqualTo(before);
        assertThat(storage.contains(before.get(0))).isTrue();
        assertThat(service.load(file(photo(REF, "B.jpg"))).uploaded()).isZero();
    }

    @Test
    void tc07_removedPhoto_rowGoneThenStoreGone_storeFailureReported() throws Exception {
        service.load(file(photo(REF, "A.jpg"), photo(REF, "B.jpg")));
        List<String> ids = publicIds();

        PlacePhotoLoadService.LoadResult r = service.load(file(photo(REF, "B.jpg")));
        assertThat(r.deleted()).isEqualTo(1);
        assertThat(r.notDeleted()).isEmpty();
        assertThat(publicIds()).containsExactly(ids.get(1));
        assertThat(storage.contains(ids.get(0))).isFalse();

        storage.failNextDeletes(1);
        PlacePhotoLoadService.LoadResult failed = service.load(file());
        assertThat(failed.notDeleted()).containsExactly(ids.get(1));
        assertThat(publicIds()).isEmpty();
    }

    @Test
    void tc08_unknownSourceRef_orInvalidFile_rejectedBeforeDownload() throws Exception {
        clearInvocations(downloader);
        assertThatThrownBy(() -> service.load(file(photo(REF, "A.jpg"), photo("osm:node/999", "B.jpg"))))
                .isInstanceOfSatisfying(LoadRejectedException.class, e -> assertThat(e.issues())
                        .extracting(PlaceFileValidator.Issue::sourceRef).containsExactly("osm:node/999"));
        PlacePhotoFile noAuthor = file(photo(REF, "A.jpg").put("author", ""));
        assertThatThrownBy(() -> service.load(noAuthor)).isInstanceOf(LoadRejectedException.class);
        verifyNoInteractions(downloader);
        assertThat(publicIds()).isEmpty();
    }
}
