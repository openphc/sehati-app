package org.openphc.demo.sehati.raqeem;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Found;
import org.openphc.demo.sehati.raqeem.RaqeemClient.NotFound;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Sent;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Unavailable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** RaqeemClient against the shapes the real Raqeem (Frappe fhir_gateway) answers. */
class RaqeemClientTest {

    private static final FhirContext FHIR = FhirContext.forR4();
    private static final String BASE = "https://raqeem.test/fhir";
    private static final String UPID = "01a29765-2918-712e-9b59-6b5f2722b6ea";

    private MockRestServiceServer server;
    private RaqeemClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "token key:secret");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RaqeemClient(builder.build(), FHIR, props(RaqeemProperties.Patient.defaults(), booking(
                RaqeemProperties.Booking.DEFAULT_PATH, "X-Source-Event-Id", "X-Correlation-Id")));
    }

    private static RaqeemProperties props(RaqeemProperties.Patient patient, RaqeemProperties.Booking booking) {
        return new RaqeemProperties(BASE, "key", "secret", null, "Authorization", java.time.Duration.ofSeconds(5),
                patient, booking);
    }

    private static RaqeemProperties.Booking booking(String path, String sourceEventHeader, String correlationHeader) {
        return new RaqeemProperties.Booking(true, java.util.List.of("phc-referral-sehati"), null, "Patient via Sehati",
                path, sourceEventHeader, correlationHeader, RaqeemProperties.Booking.DEFAULT_CATEGORY,
                RaqeemProperties.Booking.DEFAULT_REASON);
    }

    /** A client with other settings, on a fresh mock server. */
    private RaqeemClient clientWith(RaqeemProperties.Patient patient, RaqeemProperties.Booking booking) {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        return new RaqeemClient(builder.build(), FHIR, props(patient, booking));
    }

    /** As the real Raqeem sends it: name only as text (given = the full name), UPID by type code, no system. */
    private static final String REAL_RAQEEM_BUNDLE = """
            {"resourceType":"Bundle","type":"searchset","total":1,"entry":[{"resource":{
              "resourceType":"Patient","id":"%s","active":true,
              "identifier":[{"system":"urn:fhir-gateway:patient","value":"ZZ-Test Demo"},
                            {"type":{"coding":[{"code":"UPID","display":"UPID"}]},"value":"%s"}],
              "name":[{"text":"ZZ-Test Demo","given":["ZZ-Test Demo"]}],
              "telecom":[{"system":"phone","value":"0500000103"}],
              "gender":"male","birthDate":"2026-12-01"}}]}""".formatted(UPID, UPID);

    @Test
    void found_realRaqeemShape() {
        server.expect(requestTo(BASE + "/Patient?identifier=" + UPID)).andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "token key:secret"))
                .andRespond(withSuccess(REAL_RAQEEM_BUNDLE, MediaType.parseMediaType("application/fhir+json")));

        Found f = (Found) client.patient(UPID);
        assertThat(f.patient().upid()).isEqualTo(UPID);
        assertThat(f.patient().givenName()).isEqualTo("ZZ-Test Demo");
        assertThat(f.patient().familyName()).isNull();
        assertThat(f.patient().gender()).isEqualTo("male");
        assertThat(f.patient().birthDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(f.patient().phone()).isEqualTo("0500000103");
        server.verify();
    }

    @Test
    void found_standInShape_upidBySystem() {
        server.expect(requestTo(BASE + "/Patient?identifier=NID-SA-1001")).andRespond(withSuccess("""
                {"resourceType":"Bundle","type":"searchset","entry":[{"resource":{"resourceType":"Patient",
                 "identifier":[{"system":"http://openphc.org/identifier/upid","value":"NID-SA-1001"}],
                 "name":[{"family":"Alotaibi","given":["Ahmed"]}],"gender":"male","birthDate":"1974-03-12"}}]}""",
                MediaType.APPLICATION_JSON));
        Found f = (Found) client.patient("NID-SA-1001");
        assertThat(f.patient().upid()).isEqualTo("NID-SA-1001");
        assertThat(f.patient().givenName()).isEqualTo("Ahmed");
        assertThat(f.patient().familyName()).isEqualTo("Alotaibi");
    }

    @Test
    void emptyBundleOr404_notFound_otherErrors_unavailable() {
        server.expect(requestTo(BASE + "/Patient?identifier=a"))
                .andRespond(withSuccess("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"total\":0}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/Patient?identifier=b")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(BASE + "/Patient?identifier=c")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(BASE + "/Patient?identifier=d")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThat(client.patient("a")).isInstanceOf(NotFound.class);
        assertThat(client.patient("b")).isInstanceOf(NotFound.class);
        assertThat(client.patient("c")).isInstanceOf(Unavailable.class);
        assertThat(client.patient("d")).isInstanceOf(Unavailable.class);
    }

    @Test
    void book_postsTheServiceRequestWithTheEventHeaders() {
        server.expect(requestTo(BASE + "/ServiceRequest")).andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.CONTENT_TYPE, "application/fhir+json"))
                .andExpect(header("X-Source-Event-Id", "booking-1:2026-12-30"))
                .andExpect(header("X-Correlation-Id", "delivery-1"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"resourceType\":\"ServiceRequest\"")))
                .andRespond(withStatus(HttpStatus.CREATED));
        server.expect(requestTo(BASE + "/ServiceRequest")).andRespond(withStatus(HttpStatus.FORBIDDEN).body("not an inbound source"));

        ServiceRequest sr = new ServiceRequest().setStatus(ServiceRequest.ServiceRequestStatus.ACTIVE);
        Sent ok = client.book(sr, "booking-1:2026-12-30", "delivery-1");
        assertThat(ok.accepted()).isTrue();
        Sent refused = client.book(sr, "booking-2:2026-12-30", "delivery-2");
        assertThat(refused.accepted()).isFalse();
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.error()).isEqualTo("not an inbound source");
    }

    @Test
    void configuredPatientRead_answersAPatient_customUpidType() {
        RaqeemClient c = clientWith(new RaqeemProperties.Patient("/Patient/{upid}", "NATIONAL-UPID"),
                booking("/ServiceRequest", "X-Source-Event-Id", "X-Correlation-Id"));
        server.expect(requestTo(BASE + "/Patient/" + UPID)).andExpect(method(HttpMethod.GET)).andRespond(withSuccess("""
                {"resourceType":"Patient","identifier":[{"value":"internal-7"},
                 {"type":{"coding":[{"code":"NATIONAL-UPID"}]},"value":"%s"}],
                 "name":[{"given":["Rita"],"family":"A"}],"gender":"female"}""".formatted(UPID), MediaType.APPLICATION_JSON));
        Found f = (Found) c.patient(UPID);
        assertThat(f.patient().upid()).isEqualTo(UPID);
        assertThat(f.patient().givenName()).isEqualTo("Rita");
        server.verify();
    }

    @Test
    void patientLookup_theUpidIsEncodedIntoThePath() {
        RaqeemClient c = clientWith(new RaqeemProperties.Patient("/Patient?identifier=urn:upid|{upid}", null),
                booking("/ServiceRequest", "X-Source-Event-Id", "X-Correlation-Id"));
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/Patient?identifier=urn:upid%7CA%20B")))
                .andRespond(withSuccess("{\"resourceType\":\"Bundle\",\"type\":\"searchset\"}", MediaType.APPLICATION_JSON));
        assertThat(c.patient("A B")).isInstanceOf(NotFound.class);
        server.verify();
    }

    @Test
    void configuredBookingPathAndHeaders_blankHeaderNotSent() {
        RaqeemClient c = clientWith(RaqeemProperties.Patient.defaults(), booking("/api/method/book_referral", "X-Event", ""));
        server.expect(requestTo(BASE + "/api/method/book_referral")).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Event", "booking-1:2026-12-30"))
                .andExpect(r -> assertThat(r.getHeaders().containsHeader("X-Correlation-Id")).isFalse())
                .andRespond(withStatus(HttpStatus.OK));
        assertThat(c.book(new ServiceRequest(), "booking-1:2026-12-30", "delivery-1").accepted()).isTrue();
        server.verify();
    }

    @Test
    void anotherResourceThanBundleOrPatient_unavailable() {
        server.expect(requestTo(BASE + "/Patient?identifier=x")).andRespond(withSuccess(
                "{\"resourceType\":\"OperationOutcome\",\"issue\":[{\"severity\":\"error\",\"code\":\"processing\"}]}",
                MediaType.APPLICATION_JSON));
        assertThat(client.patient("x")).isInstanceOf(Unavailable.class);
    }
}
