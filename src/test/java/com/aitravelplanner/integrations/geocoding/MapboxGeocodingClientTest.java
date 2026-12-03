package com.aitravelplanner.integrations.geocoding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MapboxGeocodingClientTest {

    private static final String TOKEN = "pk.test-secret-token";
    private static final String FORWARD = "https://mapbox.test/search/geocode/v6/forward";

    private static final String NHA_TRANG = """
            {"type":"Feature","id":"mb.nt","geometry":{"type":"Point","coordinates":[109.1967,12.2388]},
             "properties":{"mapbox_id":"mb.nt","feature_type":"place","name":"Nha Trang","name_preferred":"Nha Trang",
               "place_formatted":"Khánh Hòa, Việt Nam","full_address":"Nha Trang, Khánh Hòa, Việt Nam",
               "coordinates":{"longitude":109.1967,"latitude":12.2388},
               "context":{"region":{"name":"Khánh Hòa"},"country":{"name":"Việt Nam","country_code":"vn"}}}}""";
    private static final String HUE = """
            {"type":"Feature","id":"mb.hue","geometry":{"type":"Point","coordinates":[107.5909,16.4637]},
             "properties":{"mapbox_id":"mb.hue","feature_type":"place","name":"Huế",
               "place_formatted":"Thừa Thiên Huế, Việt Nam",
               "context":{"region":{"name":"Thừa Thiên Huế"},"country":{"country_code":"VN"}}}}""";

    private MockRestServiceServer server;
    private MapboxGeocodingClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://mapbox.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new MapboxGeocodingClient(builder.build(),
                new MapboxGeocodingClient.Settings(TOKEN, "vn", "vi", "place,locality,district,region"));
    }

    private static String collection(String... features) {
        return "{\"type\":\"FeatureCollection\",\"features\":[" + String.join(",", features) + "]}";
    }

    @Test
    void search_isTemporaryAutocomplete_restrictedToCountry_parsesV6Features() {
        server.expect(requestTo(Matchers.startsWith(FORWARD)))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("q", "hue"))
                .andExpect(queryParam("permanent", "false"))
                .andExpect(queryParam("autocomplete", "true"))
                .andExpect(queryParam("country", "vn"))
                .andExpect(queryParam("language", "vi"))
                .andExpect(queryParam("types", "place,locality,district,region"))
                .andExpect(queryParam("limit", "5"))
                .andExpect(queryParam("access_token", TOKEN))
                .andRespond(withSuccess(collection(NHA_TRANG, HUE), MediaType.APPLICATION_JSON));

        List<GeocodedPlace> places = client.search("hue", 5);

        server.verify();
        assertThat(client.source()).isEqualTo("mapbox");
        assertThat(places).hasSize(2);
        GeocodedPlace nt = places.get(0);
        assertThat(nt.providerRef()).isEqualTo("mb.nt");
        assertThat(nt.name()).isEqualTo("Nha Trang");
        assertThat(nt.fullName()).isEqualTo("Nha Trang, Khánh Hòa, Việt Nam");
        assertThat(nt.featureType()).isEqualTo("place");
        assertThat(nt.region()).isEqualTo("Khánh Hòa");
        assertThat(nt.countryCode()).isEqualTo("VN");
        assertThat(nt.latitude()).isEqualByComparingTo("12.238800");
        assertThat(nt.longitude()).isEqualByComparingTo("109.196700");
        // Không có full_address ⇒ ghép name + place_formatted; toạ độ lấy từ geometry khi thiếu properties.coordinates
        GeocodedPlace hue = places.get(1);
        assertThat(hue.fullName()).isEqualTo("Huế, Thừa Thiên Huế, Việt Nam");
        assertThat(hue.latitude()).isEqualByComparingTo("16.463700");
    }

    @Test
    void resolveForStorage_isPermanent_picksExactProviderRef() {
        server.expect(requestTo(Matchers.startsWith(FORWARD)))
                .andExpect(queryParam("q", "hue"))
                .andExpect(queryParam("permanent", "true"))
                .andExpect(queryParam("autocomplete", "false"))
                .andRespond(withSuccess(collection(NHA_TRANG, HUE), MediaType.APPLICATION_JSON));

        Optional<GeocodedPlace> hue = client.resolveForStorage("hue", "mb.hue");

        assertThat(hue).isPresent();
        assertThat(hue.get().name()).isEqualTo("Huế");
    }

    @Test
    void resolveForStorage_refNotInResults_isEmpty() {
        server.expect(requestTo(Matchers.startsWith(FORWARD)))
                .andRespond(withSuccess(collection(NHA_TRANG), MediaType.APPLICATION_JSON));

        assertThat(client.resolveForStorage("hue", "mb.hue")).isEmpty();
    }

    @Test
    void errors_becomeGeocodingException_withoutLeakingTheAccessToken() {
        server.expect(requestTo(Matchers.startsWith(FORWARD))).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(() -> client.search("hue", 5))
                .isInstanceOf(GeocodingException.class)
                .hasMessageContaining("401")
                .hasMessageNotContaining(TOKEN)
                .hasNoCause();

        server.reset();
        server.expect(requestTo(Matchers.startsWith(FORWARD))).andRespond(withException(new IOException("timeout")));
        assertThatThrownBy(() -> client.search("hue", 5))
                .isInstanceOf(GeocodingException.class)
                .hasMessageNotContaining(TOKEN)
                .hasNoCause();
    }
}
