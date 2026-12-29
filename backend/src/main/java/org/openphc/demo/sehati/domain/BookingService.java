package org.openphc.demo.sehati.domain;

import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Reference;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemAppointment;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Sent;
import org.openphc.demo.sehati.raqeem.RaqeemClient;
import org.openphc.demo.sehati.raqeem.RaqeemGateway;
import org.openphc.demo.sehati.raqeem.RaqeemProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * "Book appointment" on a referral notice: the patient picks a day and a facility, and Sehati sends them straight to
 * Raqeem as a FHIR Appointment ({@code POST /Appointment}, based on the referral the notice is about). Raqeem books the
 * earliest free slot that day. The booking is saved before it is sent, so a refused or unreachable Raqeem leaves a
 * FAILED booking the patient can send again. Once SENT, the appointment Raqeem booked is read back (right away, and
 * again when the inbox is read while it is not known yet).
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    /** Raqeem takes bookings for tomorrow to this many days ahead. */
    static final int WINDOW_DAYS = 14;
    /** The read-back of a SENT booking's appointment runs at most this often (the inbox polls every 5 s). */
    static final Duration READ_BACK_EVERY = Duration.ofSeconds(30);
    public static final String NOT_BOOKABLE_YET = "This referral can't be booked from Sehati yet";
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final FacilityService facilities;
    private final ShNotificationRepository notifications;
    private final ShBookingRepository bookings;
    private final RaqeemGateway raqeem;
    private final TransactionTemplate tx;
    private final Clock clock;

    public BookingService(ShNotificationRepository notifications, ShBookingRepository bookings, RaqeemGateway raqeem,
                          FacilityService facilities, TransactionTemplate tx, Clock clock) {
        this.facilities = facilities;
        this.notifications = notifications;
        this.bookings = bookings;
        this.raqeem = raqeem;
        this.tx = tx;
        this.clock = clock;
    }

    /** The days a booking may ask for, in the booking zone: tomorrow to 14 days ahead. */
    public record Window(LocalDate from, LocalDate to) {
    }

    public Window window() {
        LocalDate today = LocalDate.now(clock.withZone(zone()));
        return new Window(today.plusDays(1), today.plusDays(WINDOW_DAYS));
    }

    /** The site's time zone (SEHATI_BOOKING_ZONE). */
    public ZoneId zone() {
        return raqeem.booking().zoneId();
    }

    /** Whether the notice gets the "Book appointment" button: a bookable action, about a referral Raqeem knows. */
    public boolean bookable(ShNotification n) {
        return raqeem.booking().bookable(n.getActionId()) && n.getReferralId() != null;
    }

    /** Why a referral notice has no button (CCE did not name the referral), else null. */
    public String notBookableReason(ShNotification n) {
        return raqeem.booking().bookable(n.getActionId()) && n.getReferralId() == null ? NOT_BOOKABLE_YET : null;
    }

    /**
     * The patient's bookings by notice id. A SENT booking whose appointment is not known yet is read back from Raqeem
     * first (at most every 30 s per booking).
     */
    public Map<UUID, ShBooking> byNotice(String nationalId) {
        return bookings.findByPatientNationalId(nationalId).stream()
                .map(this::readBackIfDue)
                .collect(Collectors.toMap(b -> b.getNotification().getId(), b -> b));
    }

    public ShBooking book(String nationalId, UUID notificationId, LocalDate date, String facilityId) {
        Window window = window();
        if (date == null || date.isBefore(window.from()) || date.isAfter(window.to())) {
            throw new BookingRejectedException(400, "Pick a day from tomorrow to " + WINDOW_DAYS + " days ahead");
        }
        String facility = facilityId == null || facilityId.isBlank() ? null : facilityId.strip();
        if (facility == null && raqeem.bookingEnabled()) {
            throw new BookingRejectedException(400, "Pick a facility");
        }
        // Only a facility Raqeem lists may be booked (checked whenever Raqeem is there to ask)
        if (facility != null && (raqeem.bookingEnabled() || raqeem.configured())) {
            boolean listed;
            try {
                listed = facilities.listed(facility);
            } catch (RaqeemClient.RaqeemUnavailableException e) {
                throw new BookingRejectedException(503, "The list of facilities can't be loaded right now. Please try again in a moment");
            }
            if (!listed) {
                throw new BookingRejectedException(400, "Pick one of the facilities listed");
            }
        }
        UUID bookingId = tx.execute(s -> {
            ShNotification n = notifications.findByIdAndPatientNationalId(notificationId, nationalId)
                    .orElseThrow(() -> new NotFoundException("No notice " + notificationId));
            if (!raqeem.booking().bookable(n.getActionId())) {
                throw new BookingRejectedException(409, "This notice has no appointment to book");
            }
            if (n.getReferralId() == null) {
                throw new BookingRejectedException(409, NOT_BOOKABLE_YET);
            }
            ShBooking b = bookings.findByNotificationId(n.getId()).orElse(null);
            if (b == null) {
                b = new ShBooking(n, date, facility, clock.instant());
            } else if (b.finalised()) {
                throw new BookingRejectedException(409, "Already booked");
            } else {
                b.reschedule(date, facility, clock.instant());
            }
            return bookings.saveAndFlush(b).getId();
        });

        if (!raqeem.bookingEnabled()) {
            return tx.execute(s -> {
                ShBooking b = bookings.findById(bookingId).orElseThrow();
                b.notSent(clock.instant());
                log.atInfo().addKeyValue("bookingId", b.getId()).addKeyValue("nationalId", nationalId)
                        .log("Booking kept in Sehati: booking to Raqeem is switched off");
                return b;
            });
        }

        ShBooking draft = tx.execute(s -> {
            ShBooking b = bookings.findById(bookingId).orElseThrow();
            b.getNotification().getDelivery().getDeliveryId();   // load for the correlation id
            return b;
        });
        Sent sent = raqeem.book(appointment(draft), draft.sourceEventId(),
                draft.getNotification().getDelivery().getDeliveryId());
        String code = BookingOutcome.code(sent.status(), sent.diagnostics());
        boolean booked = BookingOutcome.booked(sent.status(), code);
        ShBooking saved = tx.execute(s -> {
            ShBooking b = bookings.findById(bookingId).orElseThrow();
            b.attempted(sent.status(), booked, sent.diagnostics(), code, clock.instant());
            log.atInfo().addKeyValue("bookingId", b.getId()).addKeyValue("nationalId", nationalId)
                    .addKeyValue("sourceEventId", b.sourceEventId()).addKeyValue("status", b.getStatus())
                    .addKeyValue("httpStatus", sent.status()).addKeyValue("outcome", code)
                    .log(booked ? "Booking sent to Raqeem" : "Booking not accepted by Raqeem");
            return b;
        });
        return booked ? readBack(saved) : saved;
    }

    private ShBooking readBackIfDue(ShBooking b) {
        boolean due = b.awaitingAppointment()
                && (b.getCheckedAt() == null || b.getCheckedAt().plus(READ_BACK_EVERY).isBefore(clock.instant()));
        return due ? readBack(b) : b;
    }

    /** Asks Raqeem what it booked for the referral (outside any transaction) and keeps the answer. */
    private ShBooking readBack(ShBooking b) {
        String referralId = b.getNotification().getReferralId();
        Optional<RaqeemAppointment> found = referralId == null ? Optional.empty() : raqeem.appointment(referralId);
        return tx.execute(s -> {
            ShBooking fresh = bookings.findById(b.getId()).orElseThrow();
            if (found.isPresent()) {
                fresh.appointment(found.get(), clock.instant());
                log.atInfo().addKeyValue("bookingId", fresh.getId()).addKeyValue("appointmentId", fresh.getAppointmentId())
                        .addKeyValue("appointmentStatus", fresh.getAppointmentStatus())
                        .log("Appointment read back from Raqeem");
            } else {
                fresh.checked(clock.instant());
            }
            return fresh;
        });
    }

    /**
     * The booking as Raqeem's "book the referral visit" Appointment: proposed, based on the referral, for the day asked
     * (at the configured time, written {@code <day>T<time>:00Z} as in Raqeem's examples), naming the patient (UPID)
     * and the facility.
     */
    Appointment appointment(ShBooking b) {
        RaqeemProperties.Booking settings = raqeem.booking();
        Appointment a = new Appointment();
        a.setId(b.getId().toString());
        a.setStatus(Appointment.AppointmentStatus.PROPOSED);
        a.addBasedOn(new Reference("ServiceRequest/" + b.getNotification().getReferralId()));
        String start = b.getPreferredDate() + "T" + settings.localTime().format(HH_MM) + ":00Z";
        a.addRequestedPeriod(new Period().setStartElement(new DateTimeType(start)));
        a.addParticipant().setActor(new Reference("Patient/" + b.getPatient().getNationalId()))
                .setStatus(Appointment.ParticipationStatus.NEEDSACTION);
        a.addParticipant().setActor(new Reference("Location/" + b.getFacilityId()))
                .setStatus(Appointment.ParticipationStatus.NEEDSACTION);
        return a;
    }
}
