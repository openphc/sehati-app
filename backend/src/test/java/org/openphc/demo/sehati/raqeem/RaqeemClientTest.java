package org.openphc.demo.sehati.raqeem;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.Appointment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Facility;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Found;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Matches;
import org.openphc.demo.sehati.raqeem.RaqeemClient.NotFound;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemAppointment;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemUnavailableException;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Sent;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Unavailable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
        return new RaqeemProperties.Booking(true, java.util.List.of("phc-referral-sehati"), path, sourceEventHeader,
                correlationHeader, "Asia/Kolkata", "10:30", RaqeemProperties.Booking.DEFAULT_FACILITIES_PATH,
                RaqeemProperties.Booking.DEFAULT_APPOINTMENTS_PATH);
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

    private static final String OO = """
            {"resourceType":"OperationOutcome","issue":[{"severity":"%s","code":"%s","diagnostics":"%s"}]}""";

    @Test
    void book_postsTheAppointmentWithTheEventHeaders_readsTheOperationOutcome() {
        server.expect(requestTo(BASE + "/Appointment")).andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.CONTENT_TYPE, "application/fhir+json"))
                .andExpect(header("X-Source-Event-Id", "booking-1:1"))
                .andExpect(header("X-Correlation-Id", "delivery-1"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"resourceType\":\"Appointment\"")))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.parseMediaType("application/fhir+json"))
                        .body(OO.formatted("information", "informational", "Processed.")));
        server.expect(requestTo(BASE + "/Appointment")).andRespond(withStatus(HttpStatus.ACCEPTED)
                .body(OO.formatted("information", "informational", "Received.")));
        server.expect(requestTo(BASE + "/Appointment")).andRespond(withStatus(HttpStatus.CONFLICT)
                .contentType(MediaType.parseMediaType("application/fhir+json"))
                .body(OO.formatted("error", "business-rule", "no_slot: no free slot on 2026-12-30")));
        server.expect(requestTo(BASE + "/Appointment")).andRespond(withStatus(HttpStatus.FORBIDDEN).body("not an inbound source"));

        Appointment a = new Appointment().setStatus(Appointment.AppointmentStatus.PROPOSED);
        Sent ok = client.book(a, "booking-1:1", "delivery-1");
        assertThat(ok.accepted()).isTrue();
        assertThat(ok.status()).isEqualTo(201);
        assertThat(ok.diagnostics()).isEqualTo("Processed.");
        Sent received = client.book(a, "booking-2:1", "delivery-2");
        assertThat(received.status()).isEqualTo(202);
        Sent noSlot = client.book(a, "booking-3:1", "delivery-3");
        assertThat(noSlot.accepted()).isFalse();
        assertThat(noSlot.status()).isEqualTo(409);
        assertThat(noSlot.diagnostics()).isEqualTo("no_slot: no free slot on 2026-12-30");
        Sent refused = client.book(a, "booking-4:1", "delivery-4");
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.diagnostics()).isEqualTo("not an inbound source");   // not FHIR: the text as it came
        server.verify();
    }

    @Test
    void phoneSearch_everyPatientOnTheNumber_upidFromTheIdentifierElseTheId() {
        server.expect(requestTo(BASE + "/Patient?phone=966550100101")).andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "token key:secret"))
                .andRespond(withSuccess("""
                        {"resourceType":"Bundle","type":"searchset","total":3,"entry":[
                         {"resource":{"resourceType":"Patient","id":"upid-1",
                           "identifier":[{"type":{"coding":[{"code":"UPID"}]},"value":"upid-1"}],
                           "name":[{"text":"Abdullah Sample","family":"Sample","given":["Abdullah"]}],
                           "telecom":[{"system":"phone","value":"+966550100101"}]}},
                         {"resource":{"resourceType":"Patient","id":"upid-2",
                           "name":[{"text":"Noura Sample","family":"Sample","given":["Noura"]}],
                           "telecom":[{"system":"phone","value":"0550100101"}]}},
                         {"resource":{"resourceType":"Patient","name":[{"text":"No id at all"}]}}]}""",
                        MediaType.parseMediaType("application/fhir+json")));
        server.expect(requestTo(BASE + "/Patient?phone=0559999999")).andRespond(withSuccess(
                "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"total\":0,\"entry\":[]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/Patient?phone=0551111111")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        Matches m = (Matches) client.patientsByPhone("966550100101");
        assertThat(m.patients()).extracting(RaqeemClient.RaqeemPatient::upid).containsExactly("upid-1", "upid-2");
        assertThat(m.patients().get(1).givenName()).isEqualTo("Noura");
        assertThat(m.patients().get(1).phone()).isEqualTo("0550100101");
        assertThat(client.patientsByPhone("0559999999")).isInstanceOf(NotFound.class);
        assertThat(client.patientsByPhone("0551111111")).isInstanceOf(Unavailable.class);
        server.verify();
    }

    @Test
    void facilities_locationIdAndName_errorsAreUnavailable() {
        server.expect(requestTo(BASE + "/Location?_count=50")).andExpect(method(HttpMethod.GET)).andRespond(withSuccess("""
                {"resourceType":"Bundle","type":"searchset","total":2,"entry":[
                 {"resource":{"resourceType":"Location","id":"Sample PHC","status":"active","name":"Sample PHC","type":[{"text":"PHC"}]}},
                 {"resource":{"resourceType":"Location","id":"North PHC"}}]}""", MediaType.parseMediaType("application/fhir+json")));
        server.expect(requestTo(BASE + "/Location?_count=50")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThat(client.facilities()).containsExactly(new Facility("Sample PHC", "Sample PHC"),
                new Facility("North PHC", "North PHC"));
        assertThatThrownBy(() -> client.facilities()).isInstanceOf(RaqeemUnavailableException.class);
        server.verify();
    }

    @Test
    void appointmentReadBack_byReferral_liveOneFirst() {
        server.expect(requestTo(BASE + "/Appointment?based-on=ServiceRequest/REF-2026-00001")).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"resourceType":"Bundle","type":"searchset","total":2,"entry":[
                         {"resource":{"resourceType":"Appointment","id":"HLC-APP-OLD","status":"cancelled",
                           "start":"2026-12-30T03:30:00Z"}},
                         {"resource":{"resourceType":"Appointment","id":"HLC-APP-2026-00001","status":"booked",
                           "basedOn":[{"reference":"ServiceRequest/REF-2026-00001"}],
                           "start":"2026-12-29T03:30:00Z","end":"2026-12-29T03:45:00Z","minutesDuration":15,
                           "participant":[
                             {"actor":{"reference":"Patient/upid-1","type":"Patient"},"status":"accepted"},
                             {"actor":{"reference":"Location/Sample PHC","type":"Location","display":"Sample PHC"},"status":"accepted"},
                             {"actor":{"reference":"Practitioner/HLC-PRAC-2026-00001","type":"Practitioner","display":"Dr Sample Doctor"},"status":"accepted"}]}}]}""",
                        MediaType.parseMediaType("application/fhir+json")));
        server.expect(requestTo(BASE + "/Appointment?based-on=ServiceRequest/REF-2"))
                .andRespond(withSuccess("{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"total\":0}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/Appointment?based-on=ServiceRequest/REF-3")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        RaqeemAppointment a = client.appointment("REF-2026-00001").orElseThrow();
        assertThat(a.id()).isEqualTo("HLC-APP-2026-00001");
        assertThat(a.status()).isEqualTo("booked");
        assertThat(a.start()).isEqualTo(Instant.parse("2026-12-29T03:30:00Z"));
        assertThat(a.end()).isEqualTo(Instant.parse("2026-12-29T03:45:00Z"));
        assertThat(a.practitioner()).isEqualTo("Dr Sample Doctor");
        assertThat(a.locationId()).isEqualTo("Sample PHC");
        assertThat(a.location()).isEqualTo("Sample PHC");
        assertThat(client.appointment("REF-2")).isEmpty();   // after a 202 it may not exist yet
        assertThat(client.appointment("REF-3")).isEmpty();
        server.verify();
    }

    @Test
    void configuredPatientRead_answersAPatient_customUpidType() {
        RaqeemClient c = clientWith(new RaqeemProperties.Patient("/Patient/{upid}", null, "NATIONAL-UPID"),
                booking("/Appointment", "X-Source-Event-Id", "X-Correlation-Id"));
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
        RaqeemClient c = clientWith(new RaqeemProperties.Patient("/Patient?identifier=urn:upid|{upid}", null, null),
                booking("/Appointment", "X-Source-Event-Id", "X-Correlation-Id"));
        server.expect(requestTo(org.hamcrest.Matchers.containsString("/Patient?identifier=urn:upid%7CA%20B")))
                .andRespond(withSuccess("{\"resourceType\":\"Bundle\",\"type\":\"searchset\"}", MediaType.APPLICATION_JSON));
        assertThat(c.patient("A B")).isInstanceOf(NotFound.class);
        server.verify();
    }

    @Test
    void configuredBookingPathAndHeaders_blankHeaderNotSent() {
        RaqeemClient c = clientWith(RaqeemProperties.Patient.defaults(), booking("/api/method/book_referral", "X-Event", ""));
        server.expect(requestTo(BASE + "/api/method/book_referral")).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Event", "booking-1:1"))
                .andExpect(r -> assertThat(r.getHeaders().containsHeader("X-Correlation-Id")).isFalse())
                .andRespond(withStatus(HttpStatus.OK));
        assertThat(c.book(new Appointment(), "booking-1:1", "delivery-1").accepted()).isTrue();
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
