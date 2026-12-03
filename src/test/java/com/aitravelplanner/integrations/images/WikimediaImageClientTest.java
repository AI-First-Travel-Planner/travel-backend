package com.aitravelplanner.integrations.images;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class WikimediaImageClientTest {

    private static final String VI = "https://vi.wikipedia.org/w/api.php";
    private static final String EN = "https://en.wikipedia.org/w/api.php";
    private static final String COMMONS = "https://commons.wikimedia.org/w/api.php";
    private static final String WIKIDATA = "https://www.wikidata.org/w/api.php";
    private static final BigDecimal HUE_LAT = new BigDecimal("16.463700");
    private static final BigDecimal HUE_LNG = new BigDecimal("107.590900");

    private MockRestServiceServer server;
    private WikimediaImageClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new WikimediaImageClient(builder.build(),
                new WikimediaImageClient.Settings(List.of("vi", "en"), 800, 20_000));
    }

    private static String commonsPage(String requested, String normalized, String file) {
        return """
                {"query":{"normalized":[{"from":"%s","to":"%s"}],"pages":[{"ns":6,"title":"%s","imageinfo":[{
                  "thumburl":"https://upload.wikimedia.org/thumb/800px-%s","url":"https://upload.wikimedia.org/%s",
                  "descriptionurl":"https://commons.wikimedia.org/wiki/%s",
                  "extmetadata":{
                    "Artist":{"value":"<a href=\\"//commons.wikimedia.org/wiki/User:N\\" title=\\"User:N\\">Nguyễn Văn A</a> &amp; B"},
                    "LicenseShortName":{"value":"CC BY-SA 4.0"},
                    "LicenseUrl":{"value":"https://creativecommons.org/licenses/by-sa/4.0"}}}]}]}}
                """.formatted(requested, normalized, normalized, file, file, requested);
    }

    @Test
    void destination_picksFirstSearchHitWithinDistanceThatHasAFreeImage_thenReadsCommonsLicense() {
        server.expect(requestTo(Matchers.startsWith(VI)))
                .andExpect(queryParam("generator", "search"))
                .andExpect(queryParam("gsrsearch", "Hue"))
                .andExpect(queryParam("pilicense", "free"))
                .andRespond(withSuccess("""
                        {"query":{"pages":[
                          {"pageid":3,"title":"Thừa Thiên Huế","index":2,"coordinates":[{"lat":16.0,"lon":107.5}],
                           "pageimage":"Far.jpg"},
                          {"pageid":2,"title":"Huế (phim)","index":1,"pageimage":"Poster.jpg"},
                          {"pageid":1,"title":"Huế","index":3,"coordinates":[{"lat":16.4637,"lon":107.5909}],
                           "pageimage":"Hue_Citadel.jpg"}]}}""", MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(COMMONS)))
                .andExpect(queryParam("prop", "imageinfo"))
                .andExpect(queryParam("iiurlwidth", "800"))
                .andRespond(withSuccess(commonsPage("File:Hue_Citadel.jpg", "File:Hue Citadel.jpg", "Hue_Citadel.jpg"),
                        MediaType.APPLICATION_JSON));

        Optional<ImageInfo> image = client.forDestination("Hue", HUE_LAT, HUE_LNG);

        server.verify();
        assertThat(client.source()).isEqualTo("wikimedia");
        assertThat(image).isPresent();
        assertThat(image.get().url()).isEqualTo("https://upload.wikimedia.org/thumb/800px-Hue_Citadel.jpg");
        assertThat(image.get().sourceUrl()).isEqualTo("https://commons.wikimedia.org/wiki/File:Hue_Citadel.jpg");
        assertThat(image.get().author()).isEqualTo("Nguyễn Văn A & B");
        assertThat(image.get().license()).isEqualTo("CC BY-SA 4.0");
        assertThat(image.get().licenseUrl()).isEqualTo("https://creativecommons.org/licenses/by-sa/4.0");
    }

    @Test
    void destination_noNearbyHitInVietnamese_triesEnglish_thenGivesUp() {
        server.expect(requestTo(Matchers.startsWith(VI))).andRespond(withSuccess(
                "{\"query\":{\"pages\":[{\"pageid\":3,\"title\":\"Huế\",\"index\":1,"
                        + "\"coordinates\":[{\"lat\":16.0,\"lon\":107.5}],\"pageimage\":\"Far.jpg\"}]}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(EN))).andRespond(withSuccess(
                "{\"batchcomplete\":true}", MediaType.APPLICATION_JSON));

        assertThat(client.forDestination("Hue", HUE_LAT, HUE_LNG)).isEmpty();
        server.verify();
    }

    @Test
    void destination_providerError_isEmpty_withoutFurtherCalls() {
        server.expect(requestTo(Matchers.startsWith(VI))).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(client.forDestination("Hue", HUE_LAT, HUE_LNG)).isEmpty();
        server.verify();
    }

    @Test
    void destination_skipsNonPhotoLeadImages_andArticlesAboutSomethingElse() {
        // Đo thật 04/11: ảnh đầu bài "Nha Trang" (vi) là .png (bản đồ định vị); bỏ png thì lại vớ ảnh bài "Phước Hải"
        // (một phường) ⇒ chỉ nhận bài có tiêu đề đúng tên điểm đến
        server.expect(requestTo(Matchers.startsWith(VI))).andRespond(withSuccess("""
                {"query":{"pages":[
                  {"pageid":1,"title":"Huế","index":1,"coordinates":[{"lat":16.46,"lon":107.59}],
                   "pageimage":"Hue_locator_map.png"},
                  {"pageid":2,"title":"Phú Hội","index":2,"coordinates":[{"lat":16.47,"lon":107.6}],
                   "pageimage":"Phu_Hoi.jpg"}]}}""", MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(EN))).andRespond(withSuccess("""
                {"query":{"pages":[
                  {"pageid":8,"title":"Hue Citadel","index":1,"coordinates":[{"lat":16.47,"lon":107.58}],
                   "pageimage":"Citadel_gate.jpg"},
                  {"pageid":9,"title":"Huế","index":2,"coordinates":[{"lat":16.46,"lon":107.59}],
                   "pageimage":"Hue_Citadel.JPG"}]}}""", MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(COMMONS)))
                .andRespond(withSuccess(commonsPage("File:Hue_Citadel.JPG", "File:Hue Citadel.JPG", "Hue_Citadel.JPG"),
                        MediaType.APPLICATION_JSON));

        assertThat(client.forDestination("Hue", HUE_LAT, HUE_LNG)).map(ImageInfo::license).contains("CC BY-SA 4.0");
        server.verify();
    }

    @Test
    void places_wikidataP18InOneBatchedCall_plusCommonsFile_oneCommonsCall_missingFilesSkipped() {
        // Đo thật 04/11: gọi wbgetclaims từng mã liên tiếp ⇒ Wikidata trả 429 ⇒ gộp một lần wbgetentities
        server.expect(requestTo(Matchers.startsWith(WIKIDATA)))
                .andExpect(queryParam("action", "wbgetentities"))
                .andExpect(queryParam("ids", "Q1%7CQ3"))
                .andExpect(queryParam("props", "claims"))
                .andRespond(withSuccess("""
                        {"entities":{
                          "Q1":{"claims":{"P18":[{"mainsnak":{"datavalue":{"value":"A pic.jpg","type":"string"}}}]}},
                          "Q3":{"claims":{}}}}""", MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(COMMONS)))
                .andRespond(withSuccess("""
                        {"query":{"pages":[
                          {"ns":6,"title":"File:A pic.jpg","imageinfo":[{"thumburl":"https://u/800px-A.jpg",
                            "descriptionurl":"https://commons.wikimedia.org/wiki/File:A_pic.jpg",
                            "extmetadata":{"LicenseShortName":{"value":"CC BY 4.0"}}}]},
                          {"ns":6,"title":"File:B.jpg","missing":true}]}}""", MediaType.APPLICATION_JSON));

        Map<String, ImageInfo> images = client.forPlaces(List.of(
                new ImageRef("k1", "Q1", null),
                new ImageRef("k2", null, "File:B.jpg"),
                new ImageRef("k3", "Q3", null),
                new ImageRef("k4", null, null)));

        server.verify();
        assertThat(images).containsOnlyKeys("k1");
        assertThat(images.get("k1").url()).isEqualTo("https://u/800px-A.jpg");
        assertThat(images.get("k1").author()).isNull();
        assertThat(images.get("k1").license()).isEqualTo("CC BY 4.0");
    }

    @Test
    void plainText_stripsTagsAndCommonEntities() {
        assertThat(WikimediaImageClient.plainText("<a href=\"x\">Trần&nbsp;B</a>, <i>C</i> &quot;D&quot;"))
                .isEqualTo("Trần B, C \"D\"");
        assertThat(WikimediaImageClient.plainText("  ")).isNull();
        assertThat(WikimediaImageClient.plainText(null)).isNull();
    }
}
