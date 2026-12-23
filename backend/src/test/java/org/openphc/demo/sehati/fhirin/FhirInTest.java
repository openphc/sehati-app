package org.openphc.demo.sehati.fhirin;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.IntegrationTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.openphc.demo.sehati.Deliveries.communicationRequest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The E04 I/O and edge-case matrix through fhir-in (AD-6, INV-6, INV-8, CAP-6, CAP-8, OKR-3). */
class FhirInTest extends IntegrationTest {

    @BeforeEach
    void pushServiceAccepts() throws Exception {
        when(gateway.enabled()).thenReturn(true);
        when(gateway.send(anyString(), anyString(), anyString(), any())).thenReturn(201);
    }

    @Test
    void newNotice_knownPatient_201_storedWithItsFields_pushedToEachSubscription() throws Exception {
        String nid = newNid();
        UUID patientId = patient(nid);
        subscription(patientId, "https://push.example/a-" + nid);
        subscription(patientId, "https://push.example/b-" + nid);
        String id = UUID.randomUUID().toString();

        String location = deliver("/sehati/fhir/CommunicationRequest",
                communicationRequest(id, nid, "check-in-overdue-sehati", "Reminder: please attend your hospital appointment."), id)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith("application/fhir+json"))
                .andExpect(jsonPath("$.resourceType").value("OperationOutcome"))
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/fhir/CommunicationRequest/")))
                .andReturn().getResponse().getHeader("Location");
        assertThat(location).isNotBlank();

        Map<String, Object> row = jdbc.queryForMap("""
                select n.title, n.body, n.category, n.severity, n.action_id, n.step_id, n.sla_status, n.priority, d.delivery_id
                from sh_notification n join inbound_delivery d on d.id = n.delivery_id join sh_patient p on p.id = n.patient_id
                where p.national_id = ?""", nid);
        assertThat(row).containsEntry("title", "Reminder: please attend your hospital appointment.")   // CCE's text
                .containsEntry("body", "Reminder: please attend your hospital appointment.")
                .containsEntry("category", "reminder").containsEntry("severity", "high")
                .containsEntry("action_id", "check-in-overdue-sehati").containsEntry("step_id", "check-in")
                .containsEntry("sla_status", "overdue").containsEntry("priority", "urgent")
                .containsEntry("delivery_id", id);

        verify(gateway, timeout(3000)).send(eq("https://push.example/a-" + nid), eq("p256dh-key"), eq("auth-secret"), any());
        verify(gateway, timeout(3000)).send(eq("https://push.example/b-" + nid), eq("p256dh-key"), eq("auth-secret"), any());
        await().atMost(Duration.ofSeconds(3)).until(() -> pushSentAt(nid) != null);
    }

    @Test
    void adaptorRetry_sameDeliveryId_200_sameLocation_noSecondRow_noSecondPush() throws Exception {
        String nid = newNid();
        subscription(patient(nid), "https://push.example/" + nid);
        String id = UUID.randomUUID().toString();
        String body = communicationRequest(id, nid, "upward-referral-sehati", "Sehati: hospital appointment");

        String first = deliver("/sehati/fhir/CommunicationRequest", body, id).andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");
        String second = deliver("/sehati/fhir/CommunicationRequest", body, id).andExpect(status().isOk())
                .andReturn().getResponse().getHeader("Location");

        assertThat(second).isEqualTo(first);
        assertThat(count("select count(*) from inbound_delivery where delivery_id = ?", id)).isEqualTo(1);
        assertThat(notices(nid)).isEqualTo(1);
        verify(gateway, after(1500).times(1)).send(eq("https://push.example/" + nid), anyString(), anyString(), any());
    }

    @Test
    void deliveryId_fromTheIdentifierWithoutTheHeader_elseFromAHashOfTheBody() throws Exception {
        String nid = newNid();
        patient(nid);
        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "x", "one"), null).andExpect(status().isCreated());
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "x", "one"), null).andExpect(status().isOk());
        assertThat(count("select count(*) from inbound_delivery where delivery_id = ?", id)).isEqualTo(1);

        String noId = communicationRequest(null, nid, "x", "no delivery id " + UUID.randomUUID());
        deliver("/sehati/fhir/CommunicationRequest", noId, null).andExpect(status().isCreated());
        deliver("/sehati/fhir/CommunicationRequest", noId, null).andExpect(status().isOk());
        assertThat(notices(nid)).isEqualTo(2);
        assertThat(count("select count(*) from inbound_delivery where national_id = ? and delivery_id like 'sha256:%'", nid)).isEqualTo(1);
    }

    @Test
    void unknownPatient_201_placeholderCreated_signsInWithTheSharedPinAndSeesTheNotice() throws Exception {
        String nid = newNid();
        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "lab-result-sehati", "Sehati: results"), id)
                .andExpect(status().isCreated());

        Map<String, Object> p = jdbc.queryForMap("select source, pin from sh_patient where national_id = ?", nid);
        assertThat(p).containsEntry("source", "cce").containsEntry("pin", null);
        assertThat(notices(nid)).isEqualTo(1);
        verify(gateway, after(500).never()).send(anyString(), anyString(), anyString(), any());   // no subscription yet

        // The wrong PIN is refused; the shared PIN signs in (no Raqeem here: Sehati's own registry) and the notice is there
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("nationalId", nid).param("pin", "9999")).andExpect(status().isUnauthorized());
        MockHttpSession session = signIn(nid, "1234");
        mvc.perform(get("/api/notifications").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].title").value("Sehati: results"));   // the text CCE sends
    }

    @Test
    void notFhir_400_operationOutcome_nothingStored() throws Exception {
        long before = count("select count(*) from inbound_delivery");
        deliver("/sehati/fhir/CommunicationRequest", "{oops", "bad-1").andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/fhir+json"))
                .andExpect(jsonPath("$.resourceType").value("OperationOutcome"))
                .andExpect(jsonPath("$.issue[0].severity").value("error"));
        deliver("/sehati/fhir/CommunicationRequest", "{\"status\":\"active\",\"payload\":[{\"contentString\":\"x\"}]}", "bad-2")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resourceType").value("OperationOutcome"));
        deliver("/sehati/fhir/CommunicationRequest", "", "bad-3").andExpect(status().isBadRequest());
        assertThat(count("select count(*) from inbound_delivery")).isEqualTo(before);
        verify(gateway, never()).send(anyString(), anyString(), anyString(), any());
    }

    @Test
    void otherResourceType_201_deliveryStored_noNotice() throws Exception {
        String nid = newNid();
        patient(nid);
        String id = UUID.randomUUID().toString();
        String sr = """
                {"resourceType":"ServiceRequest","status":"active","intent":"order",
                 "subject":{"identifier":{"system":"http://openphc.org/fhir/patient-upid","value":"%s"}}}""".formatted(nid);
        deliver("/sehati/fhir/ServiceRequest", sr, id).andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/fhir/ServiceRequest/")));
        assertThat(count("select count(*) from inbound_delivery where delivery_id = ? and resource_type = 'ServiceRequest'", id)).isEqualTo(1);
        assertThat(notices(nid)).isZero();
    }

    @Test
    void noPatientIdentifier_201_deliveryStoredWithoutNotice() throws Exception {
        String id = UUID.randomUUID().toString();
        long noticesBefore = count("select count(*) from sh_notification");
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, null, "x", "nobody"), id)
                .andExpect(status().isCreated());
        assertThat(count("select count(*) from inbound_delivery where delivery_id = ? and national_id is null", id)).isEqualTo(1);
        assertThat(count("select count(*) from sh_notification")).isEqualTo(noticesBefore);
    }

    @Test
    void plainFhirPathIsServedToo() throws Exception {
        String nid = newNid();
        patient(nid);
        String id = UUID.randomUUID().toString();
        deliver("/fhir/CommunicationRequest", communicationRequest(id, nid, "x", "via /fhir"), id).andExpect(status().isCreated());
        assertThat(notices(nid)).isEqualTo(1);
    }

    @Test
    void timeline_showsReceivedPushedAndReadTimes() throws Exception {
        String nid = newNid();
        subscription(patient(nid), "https://push.example/" + nid);
        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "phc-lab-result-sehati", "Results"), id)
                .andExpect(status().isCreated());
        await().atMost(Duration.ofSeconds(3)).until(() -> pushSentAt(nid) != null);

        mvc.perform(get("/api/demo/timeline").param("nationalId", nid)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].deliveryId").value(id))
                .andExpect(jsonPath("$[0].receivedAt").isNotEmpty())
                .andExpect(jsonPath("$[0].pushSentAt").isNotEmpty())
                .andExpect(jsonPath("$[0].readAt").doesNotExist());

        MockHttpSession session = signIn(nid, "1234");
        String noticeId = jdbc.queryForObject("select n.id::text from sh_notification n join sh_patient p on p.id = n.patient_id where p.national_id = ?",
                String.class, nid);
        mvc.perform(post("/api/notifications/" + noticeId + "/read").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").isNotEmpty());
        mvc.perform(get("/api/demo/timeline").param("nationalId", nid))
                .andExpect(jsonPath("$[0].readAt").isNotEmpty());
    }

    private Object pushSentAt(String nid) {
        return jdbc.queryForObject("select n.push_sent_at from sh_notification n join sh_patient p on p.id = n.patient_id where p.national_id = ?",
                Object.class, nid);
    }

    private long notices(String nid) {
        return count("select count(*) from sh_notification n join sh_patient p on p.id = n.patient_id where p.national_id = ?", nid);
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    @Test
    void directPost_noTokenConfigured_isOpen_typeFromTheBody() throws Exception {
        String nid = newNid();
        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir", communicationRequest(id, nid, "lab-result-sehati", "Sehati: results"), id)
                .andExpect(status().isCreated());
        assertThat(notices(nid)).isEqualTo(1);
    }
}
