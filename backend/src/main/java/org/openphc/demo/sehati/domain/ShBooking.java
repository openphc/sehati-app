package org.openphc.demo.sehati.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The patient's appointment booking for a referral notice ("Book appointment"), sent straight to Raqeem. One per
 * notice; a FAILED or NOT_SENT booking can be sent again (with another date, too); a SENT one is final.
 */
@Entity
@Table(name = "sh_booking")
public class ShBooking {

    public static final String SENT = "SENT";
    public static final String FAILED = "FAILED";
    public static final String NOT_SENT = "NOT_SENT";

    @Id
    private UUID id;
    @ManyToOne(optional = false)
    @JoinColumn(name = "patient_id")
    private ShPatient patient;
    @OneToOne(optional = false)
    @JoinColumn(name = "notification_id")
    private ShNotification notification;
    private LocalDate preferredDate;
    private String status;
    private int attempts;
    private Integer httpStatus;
    private String error;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant sentAt;

    protected ShBooking() {
    }

    public ShBooking(ShNotification notification, LocalDate preferredDate, Instant now) {
        this.id = UUID.randomUUID();
        this.patient = notification.getPatient();
        this.notification = notification;
        this.preferredDate = preferredDate;
        this.status = NOT_SENT;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean finalised() {
        return SENT.equals(status);
    }

    public void reschedule(LocalDate date, Instant now) {
        this.preferredDate = date;
        this.updatedAt = now;
    }

    /** Booking to Raqeem is off: kept, to be sent on a later retry. */
    public void notSent(Instant now) {
        this.status = NOT_SENT;
        this.httpStatus = null;
        this.error = null;
        this.updatedAt = now;
    }

    public void attempted(int httpStatus, boolean accepted, String error, Instant now) {
        this.attempts++;
        this.httpStatus = httpStatus == 0 ? null : httpStatus;
        this.status = accepted ? SENT : FAILED;
        this.error = accepted ? null : error;
        this.updatedAt = now;
        if (accepted) {
            this.sentAt = now;
        }
    }

    /**
     * Raqeem's X-Source-Event-Id: the same for a resend of the same date (so Raqeem treats it as one booking), new when
     * the patient picks another date.
     */
    public String sourceEventId() {
        return id + ":" + preferredDate;
    }

    public UUID getId() { return id; }
    public ShPatient getPatient() { return patient; }
    public ShNotification getNotification() { return notification; }
    public LocalDate getPreferredDate() { return preferredDate; }
    public String getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public Integer getHttpStatus() { return httpStatus; }
    public String getError() { return error; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getSentAt() { return sentAt; }
}
