package org.openphc.demo.sehati.domain;

import org.hl7.fhir.r4.model.Annotation;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Sent;
import org.openphc.demo.sehati.raqeem.RaqeemGateway;
import org.openphc.demo.sehati.raqeem.RaqeemProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.UUID;

/**
 * "Book appointment" on a referral notice: the patient's preferred date goes straight to Raqeem as a FHIR
 * ServiceRequest ({@code POST /ServiceRequest}, Raqeem's inbound referral endpoint). The booking is saved before it
 * is sent, so a refused or unreachable Raqeem leaves a FAILED booking the patient can send again.
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    /** Dates are the patient's local dates. */
    static final ZoneId ZONE = ZoneId.of("Asia/Riyadh");

    private final ShNotificationRepository notifications;
    private final ShBookingRepository bookings;
    private final RaqeemGateway raqeem;
    private final TransactionTemplate tx;
    private final Clock clock;

    public BookingService(ShNotificationRepository notifications, ShBookingRepository bookings, RaqeemGateway raqeem,
                          TransactionTemplate tx, Clock clock) {
        this.notifications = notifications;
        this.bookings = bookings;
        this.raqeem = raqeem;
        this.tx = tx;
        this.clock = clock;
    }

    /** Whether the notice gets the "Book appointment" button. */
    public boolean bookable(ShNotification n) {
        return raqeem.booking().bookable(n.getActionId());
    }

    /** The patient's bookings by notice id. */
    public java.util.Map<UUID, ShBooking> byNotice(String nationalId) {
        return bookings.findByPatientNationalId(nationalId).stream()
                .collect(java.util.stream.Collectors.toMap(b -> b.getNotification().getId(), b -> b));
    }

    public ShBooking book(String nationalId, UUID notificationId, LocalDate date) {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        if (date == null || date.isBefore(today) || date.isAfter(today.plusYears(1))) {
            throw new BookingRejectedException(400, "Pick a date from today to one year ahead");
        }
        UUID bookingId = tx.execute(s -> {
            ShNotification n = notifications.findByIdAndPatientNationalId(notificationId, nationalId)
                    .orElseThrow(() -> new NotFoundException("No notice " + notificationId));
            if (!bookable(n)) {
                throw new BookingRejectedException(409, "This notice has no appointment to book");
            }
            ShBooking b = bookings.findByNotificationId(n.getId()).orElse(null);
            if (b == null) {
                b = new ShBooking(n, date, clock.instant());
            } else if (b.finalised()) {
                throw new BookingRejectedException(409, "Already booked for " + b.getPreferredDate());
            } else {
                b.reschedule(date, clock.instant());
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
        Sent sent = raqeem.book(serviceRequest(draft), draft.sourceEventId(),
                draft.getNotification().getDelivery().getDeliveryId());
        return tx.execute(s -> {
            ShBooking b = bookings.findById(bookingId).orElseThrow();
            b.attempted(sent.status(), sent.accepted(), sent.error(), clock.instant());
            log.atInfo().addKeyValue("bookingId", b.getId()).addKeyValue("nationalId", nationalId)
                    .addKeyValue("status", b.getStatus()).addKeyValue("httpStatus", sent.status())
                    .log(sent.accepted() ? "Booking sent to Raqeem" : "Booking not accepted by Raqeem");
            return b;
        });
    }

    /** The booking as Raqeem's inbound referral (the shape of its "New referral from CCE" request). */
    ServiceRequest serviceRequest(ShBooking b) {
        String upid = b.getPatient().getNationalId();
        ServiceRequest sr = new ServiceRequest();
        sr.setId(b.getId().toString());
        sr.setStatus(ServiceRequest.ServiceRequestStatus.ACTIVE);
        sr.setIntent(ServiceRequest.ServiceRequestIntent.ORDER);
        RaqeemProperties.Booking settings = raqeem.booking();
        String[] category = settings.categoryParts();   // system|code|display, configurable
        sr.addCategory(new CodeableConcept(new Coding(category[0], category[1], category[2])));
        String upidType = raqeem.upidType() == null || raqeem.upidType().isBlank()
                ? RaqeemProperties.Patient.DEFAULT_UPID_TYPE : raqeem.upidType();
        Reference subject = new Reference("Patient/" + upid).setType("Patient");
        subject.setIdentifier(new Identifier().setValue(upid)
                .setType(new CodeableConcept(new Coding().setCode(upidType).setDisplay(upidType))));
        sr.setSubject(subject);
        sr.setRequester(new Reference().setDisplay(settings.requester()));
        sr.setAuthoredOn(Date.from(clock.instant()));
        DateTimeType start = new DateTimeType(b.getPreferredDate().toString());   // a date: day precision
        sr.setOccurrence(new Period().setStartElement(start));
        String performer = settings.performer();
        if (performer != null && !performer.isBlank()) {
            sr.addPerformer(new Reference().setIdentifier(new Identifier().setValue(performer.strip())));
        }
        if (settings.reason() != null && !settings.reason().isBlank()) {
            sr.addReasonCode(new CodeableConcept().setText(settings.reason().strip()));
        }
        sr.addNote(new Annotation().setText("Preferred date " + b.getPreferredDate() + ", chosen in Sehati for the notice '"
                + b.getNotification().getTitle() + "'"));
        return sr;
    }
}
