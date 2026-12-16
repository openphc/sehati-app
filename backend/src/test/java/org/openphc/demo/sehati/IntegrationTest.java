package org.openphc.demo.sehati;

import org.openphc.demo.sehati.push.PushGateway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * One Spring context for every integration test (Testcontainers postgres:19, demo seed on), with the push service
 * stubbed: {@link #gateway} stands in for the browsers' push services.
 */
@SpringBootTest(properties = {
        "sehati.demo-seed=true",
        "sehati.vapid.public-key=BFakePublicKeyForTests",
        "sehati.vapid.private-key=fake-private",
        "logging.structured.format.console="})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @MockitoBean protected PushGateway gateway;

    protected static String newNid() {
        return "NID-T-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** A signed-in patient with PIN 1234 (as the demo seed creates them). */
    protected UUID patient(String nid) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO sh_patient (id, national_id, given_name, family_name, pin, source) VALUES (?, ?, 'Test', 'Patient', '{noop}1234', 'seed')",
                id, nid);
        return id;
    }

    protected void subscription(UUID patientId, String endpoint) {
        jdbc.update("INSERT INTO sh_push_subscription (id, patient_id, endpoint, p256dh, auth, created_at) VALUES (?, ?, ?, 'p256dh-key', 'auth-secret', now())",
                UUID.randomUUID(), patientId, endpoint);
    }

    protected ResultActions deliver(String path, String body, String deliveryIdHeader) throws Exception {
        var req = post(path).contentType("application/fhir+json").content(body);
        if (deliveryIdHeader != null) {
            req.header("x-cce-intelligence-delivery-id", deliveryIdHeader);
        }
        return mvc.perform(req);
    }

    protected MockHttpSession signIn(String nid, String pin) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", nid).param("pin", pin))
                .andExpect(status().isNoContent())
                .andReturn().getRequest().getSession();
    }
}
