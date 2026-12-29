package org.openphc.demo.sehati.web;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.Appointment;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openphc.demo.sehati.IntegrationTest;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Facility;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemAppointment;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemUnavailableException;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Sent;
import org.openphc.demo.sehati.raqeem.RaqeemProperties;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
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

/** "Book appointment" on the referral notice, sent straight to Raqeem as an Appointment based on the referral. */
class BookingTest extends IntegrationTest {

    /** The booking zone's today (default Asia/Kolkata, IST for now). */
    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata"));
    private static final String FACILITY = "Sample PHC";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private String nid;
    private MockHttpSession session;

    /** A patient with one notice for the given CCE action, about the given referral; returns the notice id. */
    private String notice(String actionId, String referralId) throws Exception {
        if (nid == null) {
            nid = newNid();
            patient(nid);
        }
        String deliveryId = UUID.randomUUID().toString();
        deliver("/sehati/fhir", communicationRequest(deliveryId, nid, actionId, "Sehati: PHC referral and appointment",
                referralId), deliveryId).andExpect(status().isCreated());
        if (session == null) {
            session = signIn(nid, "1234");
        }
        return jdbc.queryForObject("select n.id::text from sh_notification n join inbound_delivery d on d.id = n.delivery_id "
                + "where d.delivery_id = ?", String.class, deliveryId);
    }

    private String referral() throws Exception {
        return notice("phc-referral-sehati", "REF-" + UUID.randomUUID().toString().substring(0, 8));
    }

    private ResultActions book(String noticeId, LocalDate date, String facility) throws Exception {
        String body = facility == null ? "{\"preferredDate\":\"" + date + "\"}"
                : "{\"preferredDate\":\"" + date + "\",\"facilityId\":\"" + facility + "\"}";
        return mvc.perform(post("/api/notifications/" + noticeId + "/booking").session(session)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Booking on; Raqeem lists two facilities. */
    private void bookingOn() {
        when(raqeem.bookingEnabled()).thenReturn(true);
        when(raqeem.configured()).thenReturn(true);
        when(raqeem.facilities()).thenReturn(List.of(new Facility(FACILITY, FACILITY),
                new Facility("North PHC", "North Health Centre")));
    }

    private String referralId(String noticeId) {
        return jdbc.queryForObject("select referral_id from sh_notification where id = ?::uuid", String.class, noticeId);
    }

    @Test
    void onlyAReferralNoticeAboutAReferralIsBookable() throws Exception {
        String referral = notice("phc-referral-sehati", "REF-2026-00031");
        String noReferralId = notice("phc-referral-sehati", null);
        String other = notice("lab-result-sehati", "REF-2026-00032");

        mvc.perform(get("/api/notifications/" + referral).session(session))
                .andExpect(jsonPath("$.bookable").value(true))
                .andExpect(jsonPath("$.referralId").value("REF-2026-00031"))
                .andExpect(jsonPath("$.notBookableReason").isEmpty())
                .andExpect(jsonPath("$.bookingFrom").value(TODAY.plusDays(1).toString()))
                .andExpect(jsonPath("$.bookingTo").value(TODAY.plusDays(14).toString()))
                .andExpect(jsonPath("$.booking").isEmpty());
        mvc.perform(get("/api/notifications/" + noReferralId).session(session))
                .andExpect(jsonPath("$.bookable").value(false))
                .andExpect(jsonPath("$.notBookableReason").value("This referral can't be booked from Sehati yet"));
        mvc.perform(get("/api/notifications/" + other).session(session))
                .andExpect(jsonPath("$.bookable").value(false)).andExpect(jsonPath("$.notBookableReason").isEmpty());

        book(other, TODAY.plusDays(3), FACILITY).andExpect(status().isConflict());
        book(noReferralId, TODAY.plusDays(3), FACILITY).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("This referral can't be booked from Sehati yet"));
    }

    @Test
    void bookingOff_keptAsNotSent_sentOnRetryOnceOn_thenFinal() throws Exception {
        String referral = referral();
        book(referral, TODAY.plusDays(3), null).andExpect(status().isOk())   // off: no facility needed yet
                .andExpect(jsonPath("$.booking.status").value("NOT_SENT"))
                .andExpect(jsonPath("$.booking.preferredDate").value(TODAY.plusDays(3).toString()));
        verify(raqeem, never()).book(any(), anyString(), anyString());

        bookingOn();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(201, "Processed."));
        book(referral, TODAY.plusDays(4), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Pick a facility"));
        book(referral, TODAY.plusDays(4), FACILITY).andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.status").value("SENT"))
                .andExpect(jsonPath("$.booking.attempts").value(1))
                .andExpect(jsonPath("$.booking.facilityId").value(FACILITY))
                .andExpect(jsonPath("$.booking.zone").value("Asia/Kolkata"))
                .andExpect(jsonPath("$.booking.preferredDate").value(TODAY.plusDays(4).toString()));
        book(referral, TODAY.plusDays(5), FACILITY).andExpect(status().isConflict());
        mvc.perform(get("/api/notifications").session(session))
                .andExpect(jsonPath("$[0].booking.status").value("SENT"));
    }

    @Test
    void theAppointmentRaqeemGets() throws Exception {
        String referral = referral();
        String deliveryId = jdbc.queryForObject("select d.delivery_id from sh_notification n join inbound_delivery d "
                + "on d.id = n.delivery_id where n.id = ?::uuid", String.class, referral);
        bookingOn();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(201, "Processed."));

        book(referral, TODAY.plusDays(7), FACILITY).andExpect(status().isOk());

        ArgumentCaptor<Appointment> sent = ArgumentCaptor.forClass(Appointment.class);
        ArgumentCaptor<String> eventId = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> correlation = ArgumentCaptor.forClass(String.class);
        verify(raqeem).book(sent.capture(), eventId.capture(), correlation.capture());
        String bookingId = jdbc.queryForObject("select id::text from sh_booking where notification_id = ?::uuid",
                String.class, referral);
        Appointment a = sent.getValue();
        assertThat(a.getIdElement().getIdPart()).isEqualTo(bookingId);
        assertThat(a.getStatus()).isEqualTo(Appointment.AppointmentStatus.PROPOSED);
        assertThat(a.getBasedOnFirstRep().getReference()).isEqualTo("ServiceRequest/" + referralId(referral));
        assertThat(a.getRequestedPeriodFirstRep().getStartElement().getValueAsString())
                .isEqualTo(TODAY.plusDays(7) + "T10:30:00Z");
        assertThat(a.getParticipant()).hasSize(2);
        assertThat(a.getParticipant().get(0).getActor().getReference()).isEqualTo("Patient/" + nid);
        assertThat(a.getParticipant().get(0).getStatus()).isEqualTo(Appointment.ParticipationStatus.NEEDSACTION);
        assertThat(a.getParticipant().get(1).getActor().getReference()).isEqualTo("Location/" + FACILITY);
        assertThat(a.getParticipant().get(1).getStatus()).isEqualTo(Appointment.ParticipationStatus.NEEDSACTION);
        assertThat(eventId.getValue()).isEqualTo(bookingId + ":1").matches("[A-Za-z0-9._:-]{1,128}");
        assertThat(correlation.getValue()).isEqualTo(deliveryId);

        // On the wire: exactly the collection's shape (key order aside)
        String json = FhirContext.forR4().newJsonParser().encodeResourceToString(a);
        assertThat(JSON.readTree(json)).isEqualTo(JSON.readTree(("{\"resourceType\":\"Appointment\",\"id\":\"%s\",\"status\":\"proposed\","
                + "\"basedOn\":[{\"reference\":\"ServiceRequest/%s\"}],\"requestedPeriod\":[{\"start\":\"%sT10:30:00Z\"}],"
                + "\"participant\":[{\"actor\":{\"reference\":\"Patient/%s\"},\"status\":\"needs-action\"},"
                + "{\"actor\":{\"reference\":\"Location/Sample PHC\"},\"status\":\"needs-action\"}]}")
                .formatted(bookingId, referralId(referral), TODAY.plusDays(7), nid)));
    }

    @Test
    void theZoneAndTimeAreSettings() throws Exception {
        String referral = referral();
        when(raqeem.booking()).thenReturn(new RaqeemProperties.Booking(true, List.of("phc-referral-sehati"), "/Appointment",
                "X-Source-Event-Id", "X-Correlation-Id", "Asia/Riyadh", "09:00", null, null));
        bookingOn();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(202, "Received."));
        LocalDate day = LocalDate.now(ZoneId.of("Asia/Riyadh")).plusDays(2);

        book(referral, day, FACILITY).andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.status").value("SENT"))
                .andExpect(jsonPath("$.booking.facilityId").value(FACILITY))
                .andExpect(jsonPath("$.booking.zone").value("Asia/Riyadh"));

        ArgumentCaptor<Appointment> sent = ArgumentCaptor.forClass(Appointment.class);
        verify(raqeem).book(sent.capture(), anyString(), anyString());
        assertThat(sent.getValue().getRequestedPeriodFirstRep().getStartElement().getValueAsString())
                .isEqualTo(day + "T09:00:00Z");   // the zone sets the window; the time is sent as in Raqeem's examples
    }

    @Test
    void eventId_resendKeepsIt_newDayOrFacilityOrADecidedRefusalChangesIt() throws Exception {
        String referral = referral();
        bookingOn();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(0, "Raqeem could not be reached: timeout"));

        book(referral, TODAY.plusDays(2), FACILITY).andExpect(jsonPath("$.booking.status").value("FAILED"))
                .andExpect(jsonPath("$.booking.outcome").value("unreachable"));
        book(referral, TODAY.plusDays(2), FACILITY).andExpect(jsonPath("$.booking.attempts").value(2));   // resend
        book(referral, TODAY.plusDays(6), FACILITY);                                                     // new day
        book(referral, TODAY.plusDays(6), "North PHC");                                                  // new facility
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(409, "no_slot: no free slot"));
        book(referral, TODAY.plusDays(6), "North PHC");                                                  // resend, refused
        book(referral, TODAY.plusDays(6), "North PHC");                                                  // a new try

        ArgumentCaptor<String> ids = ArgumentCaptor.forClass(String.class);
        verify(raqeem, times(6)).book(any(), ids.capture(), anyString());
        List<String> seq = ids.getAllValues().stream().map(id -> id.substring(id.lastIndexOf(':') + 1)).toList();
        assertThat(seq).containsExactly("1", "1", "2", "3", "3", "4");
        assertThat(ids.getAllValues()).allSatisfy(id -> assertThat(id).doesNotContain(" "));
    }

    @Test
    void raqeemsAnswers_202Sent_noSlotFailed_alreadyBookedSent_503SwitchedOff() throws Exception {
        bookingOn();

        String received = referral();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(202, "Received."));
        book(received, TODAY.plusDays(1), FACILITY).andExpect(jsonPath("$.booking.status").value("SENT"))
                .andExpect(jsonPath("$.booking.outcome").isEmpty()).andExpect(jsonPath("$.booking.message").isEmpty());

        String noSlot = referral();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(400, "no_slot: no free slot on that day"));
        book(noSlot, TODAY.plusDays(2), FACILITY).andExpect(status().isOk())
                .andExpect(jsonPath("$.booking.status").value("FAILED"))
                .andExpect(jsonPath("$.booking.httpStatus").value(400))
                .andExpect(jsonPath("$.booking.outcome").value("no_slot"))
                .andExpect(jsonPath("$.booking.message").value(
                        "There is no free slot at this facility on that day. Please pick another day."));

        String already = referral();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(409, "already_booked: HLC-APP-2026-00001"));
        book(already, TODAY.plusDays(3), FACILITY)
                .andExpect(jsonPath("$.booking.status").value("SENT"))
                .andExpect(jsonPath("$.booking.outcome").value("already_booked"));

        String off = referral();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(503, "Inbound is not enabled on this site."));
        book(off, TODAY.plusDays(3), FACILITY)
                .andExpect(jsonPath("$.booking.status").value("FAILED"))
                .andExpect(jsonPath("$.booking.outcome").value("switched_off"))
                .andExpect(jsonPath("$.booking.message").value(
                        "Booking is switched off at the PHC right now. Please try again later."));

        String closed = referral();   // a re-posted event id answers 200 with the earlier refusal
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(200, "Already received: referral_closed"));
        book(closed, TODAY.plusDays(3), FACILITY)
                .andExpect(jsonPath("$.booking.status").value("FAILED"))
                .andExpect(jsonPath("$.booking.outcome").value("referral_closed"));
    }

    @Test
    void afterSent_theAppointmentIsReadBack_rightAwayOrLaterThrottled() throws Exception {
        bookingOn();
        RaqeemAppointment booked = new RaqeemAppointment("HLC-APP-2026-00001", "booked",
                Instant.parse("2026-12-29T03:30:00Z"), Instant.parse("2026-12-29T03:45:00Z"), "Dr Sample Doctor",
                FACILITY, FACILITY);

        // 201: Raqeem has it already
        String now = referral();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(201, "Processed."));
        when(raqeem.appointment(referralId(now))).thenReturn(Optional.of(booked));
        book(now, TODAY.plusDays(1), FACILITY)
                .andExpect(jsonPath("$.booking.appointment.id").value("HLC-APP-2026-00001"))
                .andExpect(jsonPath("$.booking.appointment.status").value("booked"))
                .andExpect(jsonPath("$.booking.appointment.start").value("2026-12-29T03:30:00Z"))
                .andExpect(jsonPath("$.booking.appointment.practitioner").value("Dr Sample Doctor"))
                .andExpect(jsonPath("$.booking.appointment.location").value(FACILITY));

        // 202: not there yet; reading the inbox again within 30 s does not ask Raqeem again
        String later = referral();
        String ref = referralId(later);
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(202, "Received."));
        when(raqeem.appointment(ref)).thenReturn(Optional.empty());
        book(later, TODAY.plusDays(2), FACILITY).andExpect(jsonPath("$.booking.status").value("SENT"))
                .andExpect(jsonPath("$.booking.appointment").isEmpty());
        mvc.perform(get("/api/notifications").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/notifications/" + later).session(session)).andExpect(jsonPath("$.booking.appointment").isEmpty());
        verify(raqeem, times(1)).appointment(ref);

        // 30 s on, Raqeem has booked it
        jdbc.update("update sh_booking set checked_at = checked_at - interval '31 seconds' where notification_id = ?::uuid", later);
        when(raqeem.appointment(ref)).thenReturn(Optional.of(booked));
        mvc.perform(get("/api/notifications/" + later).session(session))
                .andExpect(jsonPath("$.booking.appointment.id").value("HLC-APP-2026-00001"));
        verify(raqeem, times(2)).appointment(ref);
        mvc.perform(get("/api/notifications/" + later).session(session));
        verify(raqeem, times(2)).appointment(ref);   // known now: not asked again
    }

    @Test
    void dayMustBeTomorrowTo14DaysAhead_otherPatientsNoticeIs404() throws Exception {
        String referral = referral();
        book(referral, TODAY, FACILITY).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Pick a day from tomorrow to 14 days ahead"));
        book(referral, TODAY.plusDays(15), FACILITY).andExpect(status().isBadRequest());
        book(referral, TODAY.plusDays(14), FACILITY).andExpect(status().isOk());
        book(referral, TODAY.plusDays(1), FACILITY).andExpect(status().isOk());
        verify(raqeem, never()).book(any(), anyString(), anyString());   // booking off: nothing sent

        MockHttpSession other = signIn("NID-SA-1004", "1234");
        mvc.perform(post("/api/notifications/" + referral + "/booking").session(other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"preferredDate\":\"" + TODAY.plusDays(1) + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/notifications/" + referral + "/booking").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyAFacilityRaqeemListsCanBeBooked() throws Exception {
        String referral = referral();
        bookingOn();
        when(raqeem.book(any(), anyString(), anyString())).thenReturn(new Sent(201, "Processed."));

        book(referral, TODAY.plusDays(3), "Some Other Clinic").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Pick one of the facilities listed"));
        verify(raqeem, never()).book(any(), anyString(), anyString());

        facilities.forget();
        when(raqeem.facilities()).thenThrow(new RaqeemUnavailableException("Raqeem answered 502"));
        book(referral, TODAY.plusDays(3), FACILITY).andExpect(status().isServiceUnavailable());
        verify(raqeem, never()).book(any(), anyString(), anyString());
    }

    @Test
    void facilities_fromRaqeem_onlyOnePreselected_cached_unavailable503() throws Exception {
        session = signIn("NID-SA-1001", "1234");
        when(raqeem.facilities()).thenReturn(List.of(new Facility("Sample PHC", "Sample PHC"),
                new Facility("North PHC", "North Health Centre")));
        when(raqeem.configured()).thenReturn(true);
        mvc.perform(get("/api/facilities").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].id").value("North PHC"))
                .andExpect(jsonPath("$[1].name").value("North Health Centre"))
                .andExpect(jsonPath("$[0].preselected").value(false));
        mvc.perform(get("/api/facilities").session(session)).andExpect(jsonPath("$.length()").value(2));
        verify(raqeem, times(1)).facilities();   // kept for 5 minutes

        facilities.forget();
        when(raqeem.booking()).thenReturn(BOOKING);
        when(raqeem.facilities()).thenReturn(List.of(new Facility("Sample PHC", "Sample PHC")));
        mvc.perform(get("/api/facilities").session(session)).andExpect(jsonPath("$[0].preselected").value(true));

        facilities.forget();
        when(raqeem.facilities()).thenThrow(new RaqeemUnavailableException("Raqeem answered 502"));
        mvc.perform(get("/api/facilities").session(session)).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/facilities")).andExpect(status().isUnauthorized());
    }
}
