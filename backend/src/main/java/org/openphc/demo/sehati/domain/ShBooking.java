package org.openphc.demo.sehati.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemAppointment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * The patient's booking of the referral visit ("Book appointment"), sent straight to Raqeem as an Appointment for a
 * day and a facility. One per notice; a FAILED or NOT_SENT booking can be sent again (with another day or facility,
 * too); a SENT one is final. Once SENT, what Raqeem booked (time, doctor, facility) is read back and kept here.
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
    private String facilityId;
    private int eventSeq;
    private String status;
    private int attempts;
    private Integer httpStatus;
    private String error;
    private String outcomeCode;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant sentAt;
    private String appointmentId;
    private String appointmentStatus;
    private Instant appointmentStart;
    private Instant appointmentEnd;
    private String practitioner;
    private String location;
    private Instant checkedAt;

    protected ShBooking() {
    }

    public ShBooking(ShNotification notification, LocalDate preferredDate, String facilityId, Instant now) {
        this.id = UUID.randomUUID();
        this.patient = notification.getPatient();
        this.notification = notification;
        this.preferredDate = preferredDate;
        this.facilityId = facilityId;
        this.eventSeq = 1;
        this.status = NOT_SENT;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean finalised() {
        return SENT.equals(status);
    }

    /**
     * Another day or facility is another event for Raqeem, and so is a new try after Raqeem refused the last one with
     * a reason (re-posting its id would only read that refusal back). Anything else is a resend of the last event.
     */
    public void reschedule(LocalDate date, String facility, Instant now) {
        boolean decided = FAILED.equals(status) && BookingOutcome.settledByRaqeem(outcomeCode);
        if (decided || !Objects.equals(date, preferredDate) || !Objects.equals(facility, facilityId)) {
            eventSeq++;
        }
        this.preferredDate = date;
        this.facilityId = facility;
        this.updatedAt = now;
    }

    /** Booking to Raqeem is off: kept, to be sent on a later retry. */
    public void notSent(Instant now) {
        this.status = NOT_SENT;
        this.httpStatus = null;
        this.error = null;
        this.outcomeCode = null;
        this.updatedAt = now;
    }

    /**
     * Raqeem's answer: {@code booked} (a 201/202, or already_booked) or not, its HTTP status (0: no answer), its
     * diagnostics and the outcome code Sehati read from them.
     */
    public void attempted(int httpStatus, boolean booked, String diagnostics, String outcomeCode, Instant now) {
        this.attempts++;
        this.httpStatus = httpStatus == 0 ? null : httpStatus;
        this.status = booked ? SENT : FAILED;
        this.error = booked ? null : diagnostics;
        this.outcomeCode = outcomeCode;
        this.updatedAt = now;
        if (booked) {
            this.sentAt = now;
        }
    }

    /** The appointment Raqeem booked, read back after the booking was SENT. */
    public void appointment(RaqeemAppointment a, Instant now) {
        this.appointmentId = a.id();
        this.appointmentStatus = a.status();
        this.appointmentStart = a.start();
        this.appointmentEnd = a.end();
        this.practitioner = cut(a.practitioner());
        this.location = cut(a.location());
        this.checkedAt = now;
    }

    /** Raqeem has no appointment for the referral yet (after a 202), or could not be asked. */
    public void checked(Instant now) {
        this.checkedAt = now;
    }

    /** SENT, but Raqeem's appointment not read yet: worth asking again. */
    public boolean awaitingAppointment() {
        return SENT.equals(status) && appointmentId == null;
    }

    /**
     * Raqeem's X-Source-Event-Id: {@code <booking id>:<n>}, the same for a resend (so Raqeem answers the earlier outcome
     * and never books twice), new when the patient picks another day or facility. Facility ids can contain spaces, so
     * they are counted, not embedded.
     */
    public String sourceEventId() {
        return id + ":" + eventSeq;
    }

    private static String cut(String s) {
        return s == null || s.length() <= 200 ? s : s.substring(0, 200);
    }

    public UUID getId() { return id; }
    public ShPatient getPatient() { return patient; }
    public ShNotification getNotification() { return notification; }
    public LocalDate getPreferredDate() { return preferredDate; }
    public String getFacilityId() { return facilityId; }
    public int getEventSeq() { return eventSeq; }
    public String getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public Integer getHttpStatus() { return httpStatus; }
    public String getError() { return error; }
    public String getOutcomeCode() { return outcomeCode; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getSentAt() { return sentAt; }
    public String getAppointmentId() { return appointmentId; }
    public String getAppointmentStatus() { return appointmentStatus; }
    public Instant getAppointmentStart() { return appointmentStart; }
    public Instant getAppointmentEnd() { return appointmentEnd; }
    public String getPractitioner() { return practitioner; }
    public String getLocation() { return location; }
    public Instant getCheckedAt() { return checkedAt; }
}
