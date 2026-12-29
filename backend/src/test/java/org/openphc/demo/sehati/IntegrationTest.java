package org.openphc.demo.sehati;

import org.junit.jupiter.api.BeforeEach;
import org.openphc.demo.sehati.domain.FacilityService;
import org.openphc.demo.sehati.push.PushGateway;
import org.openphc.demo.sehati.raqeem.RaqeemGateway;
import org.openphc.demo.sehati.raqeem.RaqeemProperties;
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

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * One Spring context for every integration test (Testcontainers postgres:19, demo seed on, shared PIN 1234), with
 * the push service and Raqeem stubbed: {@link #gateway} stands in for the browsers' push services, {@link #raqeem} for
 * Raqeem (by default: not configured, so sign-in uses Sehati's own registry and bookings are kept as NOT_SENT).
 */
@SpringBootTest(properties = {
        "sehati.demo-seed=true",
        "sehati.pin=1234",
        "sehati.vapid.public-key=BFakePublicKeyForTests",
        "sehati.vapid.private-key=fake-private",
        "logging.structured.format.console="})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @MockitoBean protected PushGateway gateway;
    @MockitoBean protected RaqeemGateway raqeem;

    protected static final RaqeemProperties.Booking BOOKING =
            RaqeemProperties.Booking.defaults(false, List.of("phc-referral-sehati"));

    @Autowired protected FacilityService facilities;

    @BeforeEach
    void raqeemNotConfigured() {
        when(raqeem.booking()).thenReturn(BOOKING);
        facilities.forget();
    }

    protected static String newNid() {
        return "NID-T-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** A patient Sehati knows, with a phone (sign-in by mobile number while Raqeem is down). */
    protected UUID patient(String nid, String phone) {
        UUID id = patient(nid);
        jdbc.update("UPDATE sh_patient SET phone = ? WHERE id = ?", phone, id);
        return id;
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

    /** Signs in with a mobile number or a patient ID ({@code login}). */
    protected MockHttpSession signIn(String nid, String pin) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("login", nid).param("pin", pin))
                .andExpect(status().isNoContent())
                .andReturn().getRequest().getSession();
    }
}
