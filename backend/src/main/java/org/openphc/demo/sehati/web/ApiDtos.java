package org.openphc.demo.sehati.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.openphc.demo.sehati.domain.BookingOutcome;
import org.openphc.demo.sehati.domain.ShBooking;
import org.openphc.demo.sehati.domain.ShNotification;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** JSON shapes of the Sehati REST API for its SPA. */
public final class ApiDtos {

    private ApiDtos() {
    }

    /**
     * The patient being viewed, with every patient on the account ({@code profiles}). {@code chosen}: false right
     * after signing in to an account of several, until the patient picks whom to view.
     */
    public record Me(String nationalId, String givenName, String familyName, String displayName, String phone,
                     long unread, List<Profile> profiles, boolean chosen) {
    }

    /** A patient on the account, for the "Who are you viewing?" list and the switcher. */
    public record Profile(String nationalId, String displayName, long unread) {
    }

    /**
     * {@code bookable}: the notice has a "Book appointment" button (a referral notice about a referral Raqeem knows),
     * with {@code bookingFrom}/{@code bookingTo} the days that can be asked for; {@code notBookableReason}: why a
     * referral notice has no button; {@code booking}: the patient's booking, if any.
     */
    public record NoticeDto(UUID id, String title, String body, String category, String severity, String priority,
                            String actionId, String stepId, String slaStatus, Instant authoredOn, Instant receivedAt,
                            Instant readAt, String referralId, boolean bookable, String notBookableReason,
                            LocalDate bookingFrom, LocalDate bookingTo, BookingDto booking) {
    }

    /**
     * status: SENT (Raqeem has it; final), FAILED (can be sent again), NOT_SENT (booking to Raqeem is switched off).
     * {@code outcome}: Raqeem's refusal code or Sehati's own (switched_off, unreachable, refused), with {@code message}
     * for the patient. {@code appointment}: what Raqeem booked, once read back. {@code zone}: the site's time zone, in
     * which the appointment's time is shown.
     */
    public record BookingDto(UUID id, LocalDate preferredDate, String facilityId, String status, int attempts,
                             Integer httpStatus, String outcome, String message, Instant sentAt, Instant updatedAt,
                             String zone, AppointmentDto appointment) {
        static BookingDto of(ShBooking b, String zone) {
            AppointmentDto appointment = b.getAppointmentId() == null ? null : new AppointmentDto(b.getAppointmentId(),
                    b.getAppointmentStatus(), b.getAppointmentStart(), b.getAppointmentEnd(), b.getPractitioner(),
                    b.getLocation());
            return new BookingDto(b.getId(), b.getPreferredDate(), b.getFacilityId(), b.getStatus(), b.getAttempts(),
                    b.getHttpStatus(), b.getOutcomeCode(), BookingOutcome.message(b.getOutcomeCode()), b.getSentAt(),
                    b.getUpdatedAt(), zone, appointment);
        }
    }

    /** status: booked, checked-in, fulfilled, cancelled or noshow (Raqeem's). */
    public record AppointmentDto(String id, String status, Instant start, Instant end, String practitioner,
                                 String location) {
    }

    /** {@code facilityId}: a Raqeem Location id from {@code GET /api/facilities} (no other is accepted). */
    public record BookingInput(@NotNull LocalDate preferredDate, @Size(max = 140) String facilityId) {
    }

    /** A facility to book at; {@code preselected}: the only one. */
    public record FacilityDto(String id, String name, boolean preselected) {
    }

    public record PublicKey(String publicKey, boolean enabled) {
    }

    /** {@code PushSubscription.toJSON()} from the browser. */
    public record SubscriptionInput(@NotBlank @Size(max = 1000) String endpoint, @NotNull @Valid Keys keys) {
        public record Keys(@NotBlank @Size(max = 200) String p256dh, @NotBlank @Size(max = 100) String auth) {
        }
    }

    public record EndpointInput(@NotBlank @Size(max = 1000) String endpoint) {
    }

    /** One notice with its latency telemetry (OKR-3): CCE delivery → stored → pushed → opened. */
    public record TimelineEntry(UUID notificationId, String deliveryId, String actionId, String stepId, String category,
                                String title, Instant authoredOn, Instant receivedAt, Instant pushSentAt, Instant readAt,
                                Long pushLatencyMs) {
        static TimelineEntry of(ShNotification n) {
            Long pushMs = n.getPushSentAt() == null ? null : n.getPushSentAt().toEpochMilli() - n.getReceivedAt().toEpochMilli();
            return new TimelineEntry(n.getId(), n.getDelivery().getDeliveryId(), n.getActionId(), n.getStepId(),
                    n.getCategory(), n.getTitle(), n.getAuthoredOn(), n.getReceivedAt(), n.getPushSentAt(), n.getReadAt(),
                    pushMs);
        }
    }
}
