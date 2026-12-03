package com.aitravelplanner.integrations.placedata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class OverpassPlaceDataClientTest {

    private static final String URL = "https://overpass.test/api/interpreter";
    private static final String MIRROR = "https://mirror.test/api/interpreter";

    private MockRestServiceServer server;
    private OverpassPlaceDataClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OverpassPlaceDataClient(builder.build(), List.of(URL),
                new OverpassPlaceDataClient.Settings(8000, 25, 300, 60, 30));
    }

    @Test
    void postsQueryAsForm_mapsNodesAndWayCenters_skipsIrrelevant() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("data=")))
                .andRespond(withSuccess("""
                        {"elements":[
                          {"type":"node","id":11,"lat":11.9361,"lon":108.4302,
                           "tags":{"tourism":"museum","name":"Dinh Bảo Đại","wikidata":"Q1"}},
                          {"type":"way","id":22,"center":{"lat":11.9497,"lon":108.4494},
                           "tags":{"leisure":"garden","name":"Vườn hoa Đà Lạt","fee":"no"}},
                          {"type":"node","id":33,"lat":11.94,"lon":108.44,"tags":{"amenity":"atm","name":"ATM"}},
                          {"type":"node","id":44,"lat":11.942,"lon":108.437,
                           "tags":{"amenity":"cafe","name":"Cà phê Tùng","opening_hours":"07:00-22:00"}}
                        ]}""", MediaType.APPLICATION_JSON));

        List<ExternalPlace> places = client.fetchAround(new BigDecimal("11.940419"), new BigDecimal("108.458313"));

        server.verify();
        assertThat(client.source()).isEqualTo("osm");
        assertThat(places).extracting(ExternalPlace::sourceRef).containsExactly("node/11", "way/22", "node/44");
        ExternalPlace garden = places.get(1);
        assertThat(garden.latitude()).isEqualByComparingTo("11.949700");
        assertThat(garden.estimatedCost()).isZero();
        assertThat(places.get(2).type()).isEqualTo("RESTAURANT");
        assertThat(places.get(2).opensAt()).isEqualTo("07:00");
    }

    @Test
    void transientErrorOnFirstServer_triesNextServer() {
        // Đo thật 04/11: overpass-api.de trả 502 liên tục trong lúc quá tải
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer two = MockRestServiceServer.bindTo(builder).build();
        OverpassPlaceDataClient fallback = new OverpassPlaceDataClient(builder.build(), List.of(URL, MIRROR),
                new OverpassPlaceDataClient.Settings(8000, 25, 300, 60, 30));
        two.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        two.expect(requestTo(MIRROR)).andRespond(withSuccess("""
                {"elements":[{"type":"node","id":11,"lat":15.877,"lon":108.326,
                  "tags":{"tourism":"museum","name":"Bảo tàng Hội An"}}]}""", MediaType.APPLICATION_JSON));

        assertThat(fallback.fetchAround(BigDecimal.ONE, BigDecimal.ONE)).extracting(ExternalPlace::name)
                .containsExactly("Bảo tàng Hội An");
        two.verify();
    }

    @Test
    void emptyResult_isAFailure_triesNextServer_allEmptyThrows() {
        // Thực tế 04/11: một máy chủ trả rỗng cho Hội An ⇒ điểm đến READY mà 0 place, bị kẹt
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer two = MockRestServiceServer.bindTo(builder).build();
        OverpassPlaceDataClient fallback = new OverpassPlaceDataClient(builder.build(), List.of(URL, MIRROR),
                new OverpassPlaceDataClient.Settings(8000, 25, 300, 60, 30));
        two.expect(requestTo(URL)).andRespond(withSuccess("{\"elements\":[]}", MediaType.APPLICATION_JSON));
        two.expect(requestTo(MIRROR)).andRespond(withSuccess("""
                {"elements":[{"type":"node","id":11,"lat":15.877,"lon":108.326,
                  "tags":{"tourism":"museum","name":"Bảo tàng Hội An"}}]}""", MediaType.APPLICATION_JSON));
        assertThat(fallback.fetchAround(BigDecimal.ONE, BigDecimal.ONE)).hasSize(1);
        two.verify();

        two.reset();
        two.expect(requestTo(URL)).andRespond(withSuccess("{\"elements\":[]}", MediaType.APPLICATION_JSON));
        two.expect(requestTo(MIRROR)).andRespond(withSuccess("{\"elements\":[]}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> fallback.fetchAround(BigDecimal.ONE, BigDecimal.ONE))
                .isInstanceOf(PlaceDataException.class).hasMessageContaining("no places");
    }

    @Test
    void badRequest_isNotTransient_otherServersNotTried() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer two = MockRestServiceServer.bindTo(builder).build();
        OverpassPlaceDataClient fallback = new OverpassPlaceDataClient(builder.build(), List.of(URL, MIRROR),
                new OverpassPlaceDataClient.Settings(8000, 25, 300, 60, 30));
        two.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST));

        assertThatThrownBy(() -> fallback.fetchAround(BigDecimal.ONE, BigDecimal.ONE))
                .isInstanceOf(PlaceDataException.class).hasMessageContaining("400");
        two.verify();
    }

    @Test
    void httpError_throwsPlaceDataException() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> client.fetchAround(BigDecimal.ONE, BigDecimal.ONE))
                .isInstanceOf(PlaceDataException.class)
                .hasMessageContaining("429");
    }

    @Test
    void runtimeErrorRemark_isAFailure_notAnEmptyResult() {
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "{\"remark\":\"runtime error: Query timed out in \\\"query\\\" at line 3\",\"elements\":[]}",
                MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchAround(BigDecimal.ONE, BigDecimal.ONE))
                .isInstanceOf(PlaceDataException.class)
                .hasMessageContaining("runtime error");
    }
}
