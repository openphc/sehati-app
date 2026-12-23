package org.openphc.demo.sehati.web;

import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.IntegrationTest;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Found;
import org.openphc.demo.sehati.raqeem.RaqeemClient.NotFound;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemPatient;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Unavailable;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sign-in with Raqeem as the source of truth: the patient is re-read from Raqeem at every sign-in. */
class RaqeemSignInTest extends IntegrationTest {

    private static String upid() {
        return UUID.randomUUID().toString();
    }

    private static Found found(String upid, String given, String family, String phone) {
        return new Found(new RaqeemPatient(upid, given, family, "female", LocalDate.of(1990, 12, 22), phone));
    }

    @Test
    void firstSignIn_patientOnlyInRaqeem_accountCreatedWithRaqeemsDetails() throws Exception {
        String upid = upid();
        when(raqeem.patient(upid)).thenReturn(found(upid, "Rita", "A", "0500000103"));

        MockHttpSession session = signIn(upid, "1234");
        mvc.perform(get("/api/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nationalId").value(upid))
                .andExpect(jsonPath("$.displayName").value("Rita A"))
                .andExpect(jsonPath("$.phone").value("0500000103"));
        assertThat(jdbc.queryForObject("select source from sh_patient where national_id = ?", String.class, upid))
                .isEqualTo("raqeem");
    }

    @Test
    void uppercaseUpidTyped_matchesTheStoredLowercaseOne() throws Exception {
        String upid = upid();
        when(raqeem.patient(anyString())).thenReturn(found(upid, "Rita", "A", null));
        signIn(upid, "1234");
        MockHttpSession again = signIn(upid.toUpperCase(), "1234");
        mvc.perform(get("/api/me").session(again)).andExpect(jsonPath("$.nationalId").value(upid));
        assertThat(jdbc.queryForObject("select count(*) from sh_patient where lower(national_id) = ?", Integer.class, upid))
                .isEqualTo(1);
    }

    @Test
    void placeholderFromCce_getsRaqeemsNameAtFirstSignIn() throws Exception {
        String upid = upid();
        jdbc.update("INSERT INTO sh_patient (id, national_id, source) VALUES (?, ?, 'cce')", UUID.randomUUID(), upid);
        when(raqeem.patient(upid)).thenReturn(found(upid, "ZZ-Test Demo", null, "0500000104"));

        MockHttpSession session = signIn(upid, "1234");
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.displayName").value("ZZ-Test Demo"));
        assertThat(jdbc.queryForObject("select count(*) from sh_patient where national_id = ?", Integer.class, upid))
                .isEqualTo(1);
    }

    @Test
    void raqeemNoLongerReturnsThePatient_signInRefused_pushStopped_backWhenRaqeemReturnsThemAgain() throws Exception {
        String upid = upid();
        UUID id = patient(upid);
        subscription(id, "https://push.example/" + upid);
        when(raqeem.patient(upid)).thenReturn(new NotFound());

        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", upid).param("pin", "1234"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Wrong patient ID or PIN"));
        assertThat(jdbc.queryForObject("select withdrawn_at is not null from sh_patient where id = ?", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from sh_push_subscription where patient_id = ?", Integer.class, id)).isZero();

        when(raqeem.patient(upid)).thenReturn(found(upid, "Test", "Patient", null));
        signIn(upid, "1234");
        assertThat(jdbc.queryForObject("select withdrawn_at is null from sh_patient where id = ?", Boolean.class, id)).isTrue();
    }

    @Test
    void raqeemUnavailable_knownPatientStillSignsIn_unknownGets503() throws Exception {
        String known = upid();
        patient(known);
        when(raqeem.patient(anyString())).thenReturn(new Unavailable("Raqeem could not be reached"));

        signIn(known, "1234");
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", upid()).param("pin", "1234"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith("Raqeem cannot be reached")));
    }

    @Test
    void wrongPin_neverAsksRaqeem() throws Exception {
        String upid = upid();
        mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("nationalId", upid).param("pin", "0000"))
                .andExpect(status().isUnauthorized());
        verify(raqeem, never()).patient(upid);
    }
}
