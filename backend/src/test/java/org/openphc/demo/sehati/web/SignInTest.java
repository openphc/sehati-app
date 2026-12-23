package org.openphc.demo.sehati.web;

import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.IntegrationTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openphc.demo.sehati.Deliveries.communicationRequest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Patient ID + shared PIN sign-in (AD-10, here without Raqeem: Sehati's own registry) and the inbox and push sign-up. */
class SignInTest extends IntegrationTest {

    @Test
    void seededPatientSignsInWithPin1234() throws Exception {
        MockHttpSession session = signIn("NID-SA-1001", "1234");
        mvc.perform(get("/api/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nationalId").value("NID-SA-1001"))
                .andExpect(jsonPath("$.displayName").value("Ahmed Alotaibi"));
    }

    @Test
    void nationalIdIsTrimmedAndCaseInsensitive() throws Exception {
        MockHttpSession session = signIn("  nid-sa-1002 ", "1234");
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.nationalId").value("NID-SA-1002"));
    }

    @Test
    void wrongPinOrUnknownId_401_withAPlainMessage() throws Exception {
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", "NID-SA-1001").param("pin", "9999"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Wrong patient ID or PIN"));
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", "NID-SA-0000").param("pin", "1234"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void malformedNationalIdOrPin_400_namingTheFields_wellFormedButWrongStays401() throws Exception {
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", "NID-SA-1001").param("pin", "123"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("pin"))
                .andExpect(jsonPath("$.errors[0].message").value("must be exactly 4 digits"));
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", "NID-SA-1001").param("pin", "12a4"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", "NID SA/1001").param("pin", "12345"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.contains("nationalId", "pin")));
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("pin", "1234"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("nationalId"));
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", "NID-SA-1001").param("pin", "0000"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void placeholderPatientSignsInWithTheSharedPin_noPerPatientPin() throws Exception {
        String nid = newNid();
        jdbc.update("INSERT INTO sh_patient (id, national_id, source) VALUES (?, ?, 'cce')", UUID.randomUUID(), nid);
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", nid).param("pin", ""))
                .andExpect(status().isBadRequest());   // an empty PIN is not even well formed
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", nid).param("pin", "4321"))
                .andExpect(status().isUnauthorized());
        MockHttpSession session = signIn(nid, "1234");
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.nationalId").value(nid));
    }

    @Test
    void apiNeedsSignIn_butFhirInPublicKeyAndTimelineDoNot() throws Exception {
        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(get("/api/push/public-key")).andExpect(status().isOk())
                .andExpect(jsonPath("$.publicKey").value("BFakePublicKeyForTests"));
        mvc.perform(get("/api/demo/timeline").param("nationalId", "NID-SA-1003")).andExpect(status().isOk());
    }

    @Test
    void inbox_unreadFirstThenNewest_readMarksOnce_otherPatientsNoticeIs404() throws Exception {
        String nid = newNid();
        patient(nid);
        for (String text : new String[] {"first", "second", "third"}) {
            String id = UUID.randomUUID().toString();
            deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "x", text), id).andExpect(status().isCreated());
            Thread.sleep(5);
        }
        MockHttpSession session = signIn(nid, "1234");
        String firstId = jdbc.queryForObject("select id::text from sh_notification where body = 'first' and patient_id = (select id from sh_patient where national_id = ?)",
                String.class, nid);

        mvc.perform(post("/api/notifications/" + firstId + "/read").session(session)).andExpect(status().isOk());
        String readAt = jdbc.queryForObject("select read_at::text from sh_notification where id = ?::uuid", String.class, firstId);
        mvc.perform(post("/api/notifications/" + firstId + "/read").session(session)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select read_at::text from sh_notification where id = ?::uuid", String.class, firstId)).isEqualTo(readAt);

        mvc.perform(get("/api/notifications").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].body").value("third"))
                .andExpect(jsonPath("$[1].body").value("second"))
                .andExpect(jsonPath("$[2].body").value("first"))
                .andExpect(jsonPath("$[2].readAt").isNotEmpty());
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.unread").value(2));
        mvc.perform(get("/api/notifications/" + firstId).session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("first"));

        MockHttpSession other = signIn("NID-SA-1004", "1234");
        mvc.perform(get("/api/notifications/" + firstId).session(other)).andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(post("/api/notifications/" + firstId + "/read").session(other)).andExpect(status().isNotFound());
    }

    @Test
    void pushSubscription_storedPerEndpoint_takenOverOnResubscribe_removedOnDelete() throws Exception {
        String endpoint = "https://push.example/sub-" + UUID.randomUUID();
        String body = "{\"endpoint\":\"" + endpoint + "\",\"keys\":{\"p256dh\":\"BKey\",\"auth\":\"secret\"}}";
        MockHttpSession a = signIn("NID-SA-1003", "1234");
        mvc.perform(post("/api/push/subscription").session(a).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/push/subscription").session(a).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        assertThat(owner(endpoint)).containsExactly("NID-SA-1003");

        MockHttpSession b = signIn("NID-SA-1005", "1234");
        mvc.perform(post("/api/push/subscription").session(b).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        assertThat(owner(endpoint)).containsExactly("NID-SA-1005");

        mvc.perform(post("/api/push/subscription").session(b).contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(delete("/api/push/subscription").session(a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"endpoint\":\"" + endpoint + "\"}")).andExpect(status().isNoContent());
        assertThat(owner(endpoint)).hasSize(1);   // not A's any more
        mvc.perform(delete("/api/push/subscription").session(b).contentType(MediaType.APPLICATION_JSON)
                .content("{\"endpoint\":\"" + endpoint + "\"}")).andExpect(status().isNoContent());
        assertThat(owner(endpoint)).isEmpty();
    }

    @Test
    void logoutEndsTheSession() throws Exception {
        MockHttpSession session = signIn("NID-SA-1001", "1234");
        mvc.perform(post("/api/logout").session(session)).andExpect(status().isNoContent());
        mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
    }

    private java.util.List<String> owner(String endpoint) {
        return jdbc.queryForList("select p.national_id from sh_push_subscription s join sh_patient p on p.id = s.patient_id where s.endpoint = ?",
                String.class, endpoint);
    }
}
