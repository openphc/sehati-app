package org.openphc.demo.sehati.web;

import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.IntegrationTest;
import org.springframework.mock.web.MockHttpSession;

import java.util.UUID;

import static org.openphc.demo.sehati.Deliveries.communicationRequest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Mark all as read": every unread notice of the signed-in patient, and nobody else's. */
class MarkAllReadTest extends IntegrationTest {

    @Test
    void marksEveryUnreadNoticeOfThePatient_onlyTheirs() throws Exception {
        String nid = newNid();
        String other = newNid();
        for (int i = 0; i < 3; i++) {
            String id = UUID.randomUUID().toString();
            deliver("/sehati/fhir", communicationRequest(id, nid, "lab-result-sehati", "Notice " + i), id).andExpect(status().isCreated());
        }
        String otherId = UUID.randomUUID().toString();
        deliver("/sehati/fhir", communicationRequest(otherId, other, "lab-result-sehati", "Not theirs"), otherId)
                .andExpect(status().isCreated());

        MockHttpSession session = signIn(nid, "1234");
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.unread").value(3));
        mvc.perform(post("/api/notifications/read-all").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.marked").value(3));
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.unread").value(0));
        mvc.perform(get("/api/notifications").session(session)).andExpect(jsonPath("$[?(@.readAt == null)]").isEmpty());

        // Again: nothing left to mark. The other patient's notice is still unread.
        mvc.perform(post("/api/notifications/read-all").session(session)).andExpect(jsonPath("$.marked").value(0));
        mvc.perform(get("/api/me").session(signIn(other, "1234"))).andExpect(jsonPath("$.unread").value(1));
    }

    @Test
    void needsSignIn() throws Exception {
        mvc.perform(post("/api/notifications/read-all")).andExpect(status().isUnauthorized());
    }
}
