package org.openphc.demo.sehati.web;

import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openphc.demo.sehati.IntegrationTest;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Sent;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.openphc.demo.sehati.Deliveries.communicationRequest;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Book appointment" on the referral notice, sent straight to Raqeem as a ServiceRequest. */
class BookingTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Riyadh"));

    private String nid;
    private MockHttpSession session;

    /** A patient with one notice for the given CCE action; returns the notice id. */
    private String notice(String actionId) throws Exception {
        if (nid == null) {
            nid = newNid();
            patient(nid);
        }
        String deliveryId = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(deliveryId, nid, actionId, "Sehati: PHC referral and appointment"),
                deliveryId).andExpect(status().isCreated());
        if (session == null) {
            session = signIn(nid, "1234");
        }
        return jdbc.queryForObject("select n.id::text from sh_notification n join inbound_delivery d on d.id = n.delivery_id "
                + "where d.delivery_id = ?", String.class, deliveryId);
    }

    private ResultActions book(String noticeId, LocalDate date) throws Exception {
        return mvc.perform(post("/api/notifications/" + noticeId + "/booking").session(session)
                .contentType(MediaType.APPLICATION_JSON).content("{\"preferredDate\":\"" + date + "\"}"));
    }

    @Test
    void onlyTheReferralNoticeIsBookable() throws Exception {
        String referral = notice("phc-referral-sehati");
        String other = notice("lab-result-sehati");
        mvc.perform(get("/api/notifications/" + referral).session(session))
                .andExpect(jsonPath("$.bookable").value(true)).andExpect(jsonPath("$.booking").isEmpty());
        mvc.perform(get("/api/notifications/" + other).session(session)).andExpect(jsonPath("$.bookable").value(false));
        book(other, TODAY.plusDays(3)).andExpect(status().isConflict());
    }

    @Test
    void bookingOff_keptAsNotSent_sentOnRetryOnceOn_thenFinal() throws Exception {
        String referral = notice("phc-referral-sehati");
        book(referral, TODAY.plusDays(3)).andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.status").value("NOT_SENT"))
                .andExpect(jsonPath("$.booking.preferredDate").value(TODAY.plusDays(3).toString()));
        verify(raqeem, never()).book(any(), anyString(), anyString());

        when(raqeem.bookingEnabled()).thenReturn(true);
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(201, null));
        book(referral, TODAY.plusDays(4)).andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.status").value("SENT"))
                .andExpect(jsonPath("$.booking.attempts").value(1))
                .andExpect(jsonPath("$.booking.preferredDate").value(TODAY.plusDays(4).toString()));
        book(referral, TODAY.plusDays(5)).andExpect(status().isConflict());
        mvc.perform(get("/api/notifications").session(session))
                .andExpect(jsonPath("$[0].booking.status").value("SENT"));
    }

    @Test
    void raqeemRefuses_failedAndRetryable_sameDateKeepsTheSourceEventId_newDateChangesIt() throws Exception {
        String referral = notice("phc-referral-sehati");
        when(raqeem.bookingEnabled()).thenReturn(true);
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(500, "boom"));

        book(referral, TODAY.plusDays(2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.status").value("FAILED"))
                .andExpect(jsonPath("$.booking.httpStatus").value(500));
        book(referral, TODAY.plusDays(2)).andExpect(jsonPath("$.booking.attempts").value(2));
        book(referral, TODAY.plusDays(6)).andExpect(jsonPath("$.booking.attempts").value(3));

        ArgumentCaptor<String> sourceIds = ArgumentCaptor.forClass(String.class);
        verify(raqeem, times(3)).book(any(), sourceIds.capture(), anyString());
        assertThat(sourceIds.getAllValues().get(0)).isEqualTo(sourceIds.getAllValues().get(1));
        assertThat(sourceIds.getAllValues().get(2)).isNotEqualTo(sourceIds.getAllValues().get(0));
    }

    @Test
    void theServiceRequestRaqeemGets() throws Exception {
        String referral = notice("phc-referral-sehati");
        String deliveryId = jdbc.queryForObject("select d.delivery_id from sh_notification n join inbound_delivery d "
                + "on d.id = n.delivery_id where n.id = ?::uuid", String.class, referral);
        when(raqeem.bookingEnabled()).thenReturn(true);
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(201, null));

        book(referral, TODAY.plusDays(7)).andExpect(status().isOk());

        ArgumentCaptor<ServiceRequest> sr = ArgumentCaptor.forClass(ServiceRequest.class);
        ArgumentCaptor<String> correlation = ArgumentCaptor.forClass(String.class);
        verify(raqeem).book(sr.capture(), anyString(), correlation.capture());
        ServiceRequest r = sr.getValue();
        assertThat(r.getStatus()).isEqualTo(ServiceRequest.ServiceRequestStatus.ACTIVE);
        assertThat(r.getIntent()).isEqualTo(ServiceRequest.ServiceRequestIntent.ORDER);
        assertThat(r.getCategoryFirstRep().getCodingFirstRep().getCode()).isEqualTo("3457005");
        assertThat(r.getSubject().getReference()).isEqualTo("Patient/" + nid);
        assertThat(r.getSubject().getIdentifier().getValue()).isEqualTo(nid);
        assertThat(r.getOccurrencePeriod().getStartElement().getValueAsString()).isEqualTo(TODAY.plusDays(7).toString());
        assertThat(r.getPerformerFirstRep().getIdentifier().getValue()).isEqualTo("PHC-AL-NOOR");
        assertThat(r.getRequester().getDisplay()).isEqualTo("Patient via Sehati");
        assertThat(correlation.getValue()).isEqualTo(deliveryId);
    }

    @Test
    void theServiceRequestFollowsTheSettings_categoryReasonUpidType() throws Exception {
        String referral = notice("phc-referral-sehati");
        when(raqeem.booking()).thenReturn(new org.openphc.demo.sehati.raqeem.RaqeemProperties.Booking(true,
                java.util.List.of("phc-referral-sehati"), "PHC-9", "Sehati app", "/x", "X-E", "",
                "http://example.org/cs|appt|Appointment request", ""));
        when(raqeem.upidType()).thenReturn("NATIONAL-UPID");
        when(raqeem.bookingEnabled()).thenReturn(true);
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(201, null));

        book(referral, TODAY.plusDays(3)).andExpect(status().isOk());

        ArgumentCaptor<ServiceRequest> sr = ArgumentCaptor.forClass(ServiceRequest.class);
        verify(raqeem).book(sr.capture(), anyString(), anyString());
        ServiceRequest r = sr.getValue();
        assertThat(r.getCategoryFirstRep().getCodingFirstRep().getSystem()).isEqualTo("http://example.org/cs");
        assertThat(r.getCategoryFirstRep().getCodingFirstRep().getCode()).isEqualTo("appt");
        assertThat(r.getCategoryFirstRep().getCodingFirstRep().getDisplay()).isEqualTo("Appointment request");
        assertThat(r.getSubject().getIdentifier().getType().getCodingFirstRep().getCode()).isEqualTo("NATIONAL-UPID");
        assertThat(r.hasReasonCode()).isFalse();   // reason left empty
        assertThat(r.getRequester().getDisplay()).isEqualTo("Sehati app");
        assertThat(r.getPerformerFirstRep().getIdentifier().getValue()).isEqualTo("PHC-9");
    }

    @Test
    void dateMustBeTodayToOneYearAhead_otherPatientsNoticeIs404() throws Exception {
        String referral = notice("phc-referral-sehati");
        book(referral, TODAY.minusDays(1)).andExpect(status().isBadRequest());
        book(referral, TODAY.plusYears(1).plusDays(1)).andExpect(status().isBadRequest());
        book(referral, TODAY).andExpect(status().isOk());

        MockHttpSession other = signIn("NID-SA-1004", "1234");
        mvc.perform(post("/api/notifications/" + referral + "/booking").session(other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"preferredDate\":\"" + TODAY.plusDays(1) + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/notifications/" + referral + "/booking").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }
}
