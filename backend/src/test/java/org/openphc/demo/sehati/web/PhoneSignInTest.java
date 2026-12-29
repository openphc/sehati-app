package org.openphc.demo.sehati.web;

import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.IntegrationTest;
import org.openphc.demo.sehati.domain.PatientRegistry;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Found;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Matches;
import org.openphc.demo.sehati.raqeem.RaqeemClient.NotFound;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemPatient;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Unavailable;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.openphc.demo.sehati.Deliveries.communicationRequest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sign-in with a mobile number: every patient on it is on the account (a family may share one number), the patient
 * picks whom to view, and every call is about the selected patient.
 */
class PhoneSignInTest extends IntegrationTest {

    private static String upid() {
        return UUID.randomUUID().toString();
    }

    /** A random Saudi mobile: 05 + 8 digits. */
    private static String mobile() {
        return "05" + String.valueOf(10_000_000 + (long) (Math.random() * 89_999_999));
    }

    private static RaqeemPatient raqeemPatient(String upid, String given, String phone) {
        return new RaqeemPatient(upid, given, "Sample", "female", LocalDate.of(1980, 1, 1), phone);
    }

    private org.springframework.test.web.servlet.ResultActions login(String login) throws Exception {
        return mvc.perform(post("/api/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("login", login).param("pin", "1234"));
    }

    @Test
    void whatWasTyped_phoneOrUpid() {
        assertThat(PatientRegistry.phoneDigits("0501234567")).isEqualTo("0501234567");
        assertThat(PatientRegistry.phoneDigits(" +966 (50) 123-45.67 ")).isEqualTo("966501234567");
        assertThat(PatientRegistry.phoneDigits("12345678")).isNull();                  // 8 digits: not a phone
        assertThat(PatientRegistry.phoneDigits("1234567890123456")).isNull();          // 16 digits
        assertThat(PatientRegistry.phoneDigits("NID-SA-1001")).isNull();
        assertThat(PatientRegistry.phoneDigits("01a29765-2918-712e-9b59-6b5f2722b6ea")).isNull();
    }

    @Test
    void onePatientOnTheNumber_signedIn_chosen() throws Exception {
        String upid = upid();
        when(raqeem.patientsByPhone("0501234567")).thenReturn(new Matches(List.of(raqeemPatient(upid, "Rita", "0501234567"))));

        MockHttpSession session = signIn("050 123 4567", "1234");
        mvc.perform(get("/api/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nationalId").value(upid))
                .andExpect(jsonPath("$.displayName").value("Rita Sample"))
                .andExpect(jsonPath("$.chosen").value(true))
                .andExpect(jsonPath("$.profiles.length()").value(1))
                .andExpect(jsonPath("$.profiles[0].nationalId").value(upid));
        assertThat(jdbc.queryForObject("select source from sh_patient where national_id = ?", String.class, upid))
                .isEqualTo("raqeem");
        verify(raqeem, never()).patient(anyString());   // a phone is never looked up as a UPID
    }

    @Test
    void familyOnOneNumber_allOnTheAccount_pickWhomToView_inboxIsTheSelectedPatients() throws Exception {
        String father = upid();
        String mother = upid();
        when(raqeem.patientsByPhone("966550100101")).thenReturn(new Matches(List.of(
                raqeemPatient(father, "Abdullah", "+966550100101"), raqeemPatient(mother, "Noura", "0550100101"))));
        String fatherNotice = UUID.randomUUID().toString();
        String motherNotice = UUID.randomUUID().toString();
        deliver("/sehati/fhir", communicationRequest(fatherNotice, father, "lab-result-sehati", "For Abdullah"), fatherNotice)
                .andExpect(status().isCreated());
        deliver("/sehati/fhir", communicationRequest(motherNotice, mother, "lab-result-sehati", "For Noura"), motherNotice)
                .andExpect(status().isCreated());

        MockHttpSession session = signIn("+966 55-010-0101", "1234");
        mvc.perform(get("/api/me").session(session))
                .andExpect(jsonPath("$.nationalId").value(father))   // the first, until the patient picks
                .andExpect(jsonPath("$.chosen").value(false))
                .andExpect(jsonPath("$.profiles[*].displayName").value(org.hamcrest.Matchers.contains("Abdullah Sample", "Noura Sample")))
                .andExpect(jsonPath("$.profiles[1].unread").value(1));
        mvc.perform(get("/api/profiles").session(session)).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/notifications").session(session))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].title").value("For Abdullah"));

        mvc.perform(post("/api/profiles/" + mother + "/select").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.nationalId").value(mother))
                .andExpect(jsonPath("$.chosen").value(true));
        mvc.perform(get("/api/notifications").session(session))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].title").value("For Noura"));
        String fathersNoticeId = jdbc.queryForObject("select n.id::text from sh_notification n join inbound_delivery d "
                + "on d.id = n.delivery_id where d.delivery_id = ?", String.class, fatherNotice);
        mvc.perform(get("/api/notifications/" + fathersNoticeId).session(session)).andExpect(status().isNotFound());
        mvc.perform(post("/api/notifications/read-all").session(session)).andExpect(jsonPath("$.marked").value(1));
        assertThat(jdbc.queryForObject("select read_at is null from sh_notification n join inbound_delivery d "
                + "on d.id = n.delivery_id where d.delivery_id = ?", Boolean.class, fatherNotice)).isTrue();

        // Not on the account: refused, the selection stays
        mvc.perform(post("/api/profiles/NID-SA-1001/select").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.nationalId").value(mother));
    }

    @Test
    void signingInAgainInTheSameSession_startsFromTheNewAccount() throws Exception {
        String a = upid();
        String b = upid();
        when(raqeem.patientsByPhone("0551112222")).thenReturn(new Matches(List.of(
                raqeemPatient(a, "A", "0551112222"), raqeemPatient(b, "B", "0551112222"))));
        MockHttpSession session = signIn("0551112222", "1234");
        mvc.perform(post("/api/profiles/" + b + "/select").session(session)).andExpect(status().isOk());

        mvc.perform(post("/api/login").session(session).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("login", "NID-SA-1002").param("pin", "1234")).andExpect(status().isNoContent());
        mvc.perform(get("/api/me").session(session))
                .andExpect(jsonPath("$.nationalId").value("NID-SA-1002"))
                .andExpect(jsonPath("$.chosen").value(true))
                .andExpect(jsonPath("$.profiles.length()").value(1));
    }

    @Test
    void nobodyOnTheNumber_401_noOneWithdrawn() throws Exception {
        String phone = mobile();
        UUID known = patient(upid(), phone);
        when(raqeem.patientsByPhone(phone)).thenReturn(new NotFound());

        login(phone).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("No patient with this mobile number"));
        assertThat(jdbc.queryForObject("select withdrawn_at is null from sh_patient where id = ?", Boolean.class, known)).isTrue();
    }

    @Test
    void raqeemDown_sehatisOwnPatientsOnTheNumber_withdrawnLeftOut_noneIs503() throws Exception {
        String digits = mobile().substring(1);   // 9 digits after the leading 0
        String stored = "+966" + digits;
        String a = upid();
        String b = upid();
        patient(a, stored);
        patient(b, "0" + digits.substring(0, 2) + " " + digits.substring(2));   // stored with a space
        UUID gone = patient(upid(), stored);
        jdbc.update("update sh_patient set withdrawn_at = now() where id = ?", gone);
        when(raqeem.patientsByPhone(anyString())).thenReturn(new Unavailable("Raqeem could not be reached"));

        MockHttpSession session = signIn("0" + digits, "1234");
        mvc.perform(get("/api/me").session(session))
                .andExpect(jsonPath("$.profiles[*].nationalId").value(org.hamcrest.Matchers.containsInAnyOrder(a, b)))
                .andExpect(jsonPath("$.chosen").value(false));

        login("0" + mobile().substring(1)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith("Raqeem cannot be reached")));
    }

    @Test
    void noRaqeem_sehatisOwnPatientsOnTheNumber_elseUnknown() throws Exception {
        String phone = mobile();
        String a = upid();
        patient(a, phone);   // raqeem.patientsByPhone answers null: no Raqeem configured

        MockHttpSession session = signIn(phone, "1234");
        mvc.perform(get("/api/me").session(session)).andExpect(jsonPath("$.nationalId").value(a));
        login(mobile()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("No patient with this mobile number"));
    }

    @Test
    void upidSignInStillWorks_anAccountOfOne() throws Exception {
        String upid = upid();
        when(raqeem.patient(upid)).thenReturn(new Found(raqeemPatient(upid, "Rita", null)));
        MockHttpSession session = signIn(upid, "1234");
        mvc.perform(get("/api/me").session(session))
                .andExpect(jsonPath("$.nationalId").value(upid))
                .andExpect(jsonPath("$.chosen").value(true))
                .andExpect(jsonPath("$.profiles.length()").value(1));
        verify(raqeem, never()).patientsByPhone(anyString());
    }

    @Test
    void pushOnAFamilyAccount_theBrowserGetsEveryPatientsPushes_signOutDropsThemAll() throws Exception {
        String a = upid();
        String b = upid();
        when(raqeem.patientsByPhone("0553334444")).thenReturn(new Matches(List.of(
                raqeemPatient(a, "A", "0553334444"), raqeemPatient(b, "B", "0553334444"))));
        MockHttpSession session = signIn("0553334444", "1234");
        String endpoint = "https://push.example/family-" + UUID.randomUUID();
        String body = "{\"endpoint\":\"" + endpoint + "\",\"keys\":{\"p256dh\":\"BKey\",\"auth\":\"secret\"}}";

        mvc.perform(post("/api/push/subscription").session(session).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/push/subscription").session(session).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        assertThat(owners(endpoint)).containsExactlyInAnyOrder(a, b);

        // Another account on the same browser takes it over
        MockHttpSession other = signIn("NID-SA-1003", "1234");
        mvc.perform(post("/api/push/subscription").session(other).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        assertThat(owners(endpoint)).containsExactly("NID-SA-1003");

        mvc.perform(post("/api/push/subscription").session(session).contentType(MediaType.APPLICATION_JSON).content(body));
        mvc.perform(delete("/api/push/subscription").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"endpoint\":\"" + endpoint + "\"}")).andExpect(status().isNoContent());
        assertThat(owners(endpoint)).isEmpty();
    }

    @Test
    void malformedLogin_400() throws Exception {
        login("+96655 01 00 10 10 10 10 1").andExpect(status().isBadRequest())   // 18 digits: not a phone, not an ID
                .andExpect(jsonPath("$.errors[0].field").value("login"));
    }

    private List<String> owners(String endpoint) {
        return jdbc.queryForList("select p.national_id from sh_push_subscription s join sh_patient p on p.id = s.patient_id "
                + "where s.endpoint = ?", String.class, endpoint);
    }
}
