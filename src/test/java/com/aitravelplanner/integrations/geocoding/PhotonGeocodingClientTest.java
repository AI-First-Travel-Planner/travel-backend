package com.aitravelplanner.integrations.geocoding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** AC 7 (journal 2026-11-04-no-mock-criteria-planner): tìm điểm đến bằng Photon (OSM) khi không có token Mapbox. */
class PhotonGeocodingClientTest {

    private static final String API = "https://photon.test/api";

    // Dạng phản hồi thật của photon.komoot.io (kiểm 04/11 với "Nha Trang", layer=city)
    private static final String BODY = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","geometry":{"type":"Point","coordinates":[109.1892066,12.247185]},
               "properties":{"osm_type":"N","osm_id":13955251794,"osm_key":"place","osm_value":"city","type":"city",
                 "name":"Nha Trang","state":"Khánh Hòa","country":"Việt Nam","countrycode":"VN"}},
              {"type":"Feature","geometry":{"type":"Point","coordinates":[2.35,48.85]},
               "properties":{"osm_type":"N","osm_id":1,"type":"city","name":"Nha Trang Restaurant Town",
                 "country":"France","countrycode":"FR"}},
              {"type":"Feature","geometry":{"type":"Point","coordinates":[109.0,12.3]},
               "properties":{"osm_type":"R","osm_id":1880,"type":"state","name":"Khánh Hòa",
                 "country":"Việt Nam","countrycode":"VN"}}]}""";

    private MockRestServiceServer server;
    private PhotonGeocodingClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://photon.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PhotonGeocodingClient(builder.build(),
                new PhotonGeocodingClient.Settings("VN", List.of("city", "district", "locality", "state")));
    }

    @Test
    void search_filtersToCountry_mapsOsmFeatures() {
        server.expect(requestTo(Matchers.startsWith(API)))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("q", "nha"))
                .andExpect(queryParam("layer", "city", "district", "locality", "state"))
                .andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));

        List<GeocodedPlace> places = client.search("nha", 5);

        server.verify();
        assertThat(client.source()).isEqualTo("photon");
        assertThat(places).extracting(GeocodedPlace::providerRef).containsExactly("N13955251794", "R1880");
        GeocodedPlace nt = places.get(0);
        assertThat(nt.name()).isEqualTo("Nha Trang");
        assertThat(nt.fullName()).isEqualTo("Nha Trang, Khánh Hòa, Việt Nam");
        assertThat(nt.region()).isEqualTo("Khánh Hòa");
        assertThat(nt.featureType()).isEqualTo("city");
        assertThat(nt.countryCode()).isEqualTo("VN");
        assertThat(nt.latitude()).isEqualByComparingTo("12.247185");
        assertThat(nt.longitude()).isEqualByComparingTo("109.189207");
        // Bản ghi cấp tỉnh: không có "state" ⇒ region null, tên đầy đủ không lặp
        assertThat(places.get(1).region()).isNull();
        assertThat(places.get(1).fullName()).isEqualTo("Khánh Hòa, Việt Nam");
    }

    @Test
    void resolveForStorage_findsTheSameOsmObject() {
        server.expect(requestTo(Matchers.startsWith(API))).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));

        assertThat(client.resolveForStorage("Nha Trang", "N13955251794")).map(GeocodedPlace::name)
                .contains("Nha Trang");
    }

    @Test
    void error_becomesGeocodingException() {
        server.expect(requestTo(Matchers.startsWith(API))).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.search("nha", 5)).isInstanceOf(GeocodingException.class)
                .hasMessageContaining("502");
    }
}
