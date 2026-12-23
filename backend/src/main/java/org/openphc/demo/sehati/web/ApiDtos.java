package org.openphc.demo.sehati.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.openphc.demo.sehati.domain.ShBooking;
import org.openphc.demo.sehati.domain.ShNotification;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** JSON shapes of the Sehati REST API for its SPA. */
public final class ApiDtos {

    private ApiDtos() {
    }

    public record Me(String nationalId, String givenName, String familyName, String displayName, String phone,
                     long unread) {
    }

    /** {@code bookable}: the notice has a "Book appointment" button; {@code booking}: the patient's booking, if any. */
    public record NoticeDto(UUID id, String title, String body, String category, String severity, String priority,
                            String actionId, String stepId, String slaStatus, Instant authoredOn, Instant receivedAt,
                            Instant readAt, boolean bookable, BookingDto booking) {
        static NoticeDto of(ShNotification n, boolean bookable, ShBooking booking) {
            return new NoticeDto(n.getId(), n.getTitle(), n.getBody(), n.getCategory(), n.getSeverity(), n.getPriority(),
                    n.getActionId(), n.getStepId(), n.getSlaStatus(), n.getAuthoredOn(), n.getReceivedAt(), n.getReadAt(),
                    bookable, booking == null ? null : BookingDto.of(booking));
        }
    }

    /** status: SENT (Raqeem accepted it), FAILED (can be sent again), NOT_SENT (booking to Raqeem is switched off). */
    public record BookingDto(UUID id, LocalDate preferredDate, String status, int attempts, Integer httpStatus,
                             Instant sentAt, Instant updatedAt) {
        static BookingDto of(ShBooking b) {
            return new BookingDto(b.getId(), b.getPreferredDate(), b.getStatus(), b.getAttempts(), b.getHttpStatus(),
                    b.getSentAt(), b.getUpdatedAt());
        }
    }

    public record BookingInput(@NotNull LocalDate preferredDate) {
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
