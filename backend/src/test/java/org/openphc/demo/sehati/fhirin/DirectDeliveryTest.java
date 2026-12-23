package org.openphc.demo.sehati.fhirin;

import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.IntegrationTest;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openphc.demo.sehati.Deliveries.communicationRequest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Direct delivery from CCE intelligence (no receiver adaptor): POST /sehati/fhir with CCE's bearer token. */
@TestPropertySource(properties = "sehati.inbound-token=cce-sehati-test-token")
class DirectDeliveryTest extends IntegrationTest {

    private static final String TOKEN = "Bearer cce-sehati-test-token";

    @Test
    void directPost_withTheToken_201_noticeStored_typeFromTheBody() throws Exception {
        String nid = newNid();
        String id = UUID.randomUUID().toString();
        mvc.perform(post("/sehati/fhir").contentType("application/fhir+json").header("Authorization", TOKEN)
                        .header("X-CCE-Intelligence-Delivery-Id", id)
                        .content(communicationRequest(id, nid, "phc-referral-sehati", "Sehati: PHC referral and appointment")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/fhir/CommunicationRequest/")));
        assertThat(jdbc.queryForObject("select count(*) from sh_notification n join sh_patient p on p.id = n.patient_id "
                + "where p.national_id = ?", Integer.class, nid)).isEqualTo(1);

        // The same delivery again: 200, nothing new
        mvc.perform(post("/sehati/fhir").contentType("application/fhir+json").header("Authorization", TOKEN)
                        .header("X-CCE-Intelligence-Delivery-Id", id)
                        .content(communicationRequest(id, nid, "phc-referral-sehati", "Sehati: PHC referral and appointment")))
                .andExpect(status().isOk());
    }

    @Test
    void missingOrWrongToken_401_operationOutcome_nothingStored() throws Exception {
        String nid = newNid();
        String id = UUID.randomUUID().toString();
        String body = communicationRequest(id, nid, "x", "text");
        mvc.perform(post("/sehati/fhir").contentType("application/fhir+json").content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.resourceType").value("OperationOutcome"));
        mvc.perform(post("/sehati/fhir").contentType("application/fhir+json").header("Authorization", "Bearer nope").content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/sehati/fhir/CommunicationRequest").contentType("application/fhir+json").content(body))
                .andExpect(status().isUnauthorized());   // the typed path is guarded too
        assertThat(jdbc.queryForObject("select count(*) from sh_patient where national_id = ?", Integer.class, nid)).isZero();
    }

    @Test
    void theTokenGuardsOnlyFhirIn() throws Exception {
        mvc.perform(get("/api/push/public-key")).andExpect(status().isOk());
        signIn("NID-SA-1001", "1234");
    }
}
