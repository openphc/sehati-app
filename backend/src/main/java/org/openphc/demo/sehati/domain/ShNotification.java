package org.openphc.demo.sehati.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A notice in the patient's inbox. Read status lives only here ({@code read_at}); nothing goes back to CCE. */
@Entity
@Table(name = "sh_notification")
public class ShNotification {

    @Id
    private UUID id;
    @ManyToOne(optional = false)
    @JoinColumn(name = "patient_id")
    private ShPatient patient;
    @OneToOne(optional = false)
    @JoinColumn(name = "delivery_id")
    private InboundDelivery delivery;
    private String title;
    private String body;
    private String category;
    private String severity;
    private String priority;
    private String actionId;
    private String stepId;
    private String slaStatus;
    /** Raqeem's referral (ServiceRequest id) from CommunicationRequest.about: what a booking is based on. */
    private String referralId;
    private Instant authoredOn;
    private Instant receivedAt;
    private Instant pushSentAt;
    private Instant readAt;

    protected ShNotification() {
    }

    public ShNotification(ShPatient patient, InboundDelivery delivery, Notice notice, Instant now) {
        this.id = UUID.randomUUID();
        this.patient = patient;
        this.delivery = delivery;
        this.title = notice.title();
        this.body = notice.body();
        this.category = notice.category();
        this.severity = notice.severity();
        this.priority = notice.priority();
        this.actionId = notice.actionId();
        this.stepId = notice.stepId();
        this.slaStatus = notice.slaStatus();
        this.referralId = notice.referralId();
        this.authoredOn = notice.authoredOn();
        this.receivedAt = now;
    }

    /** First open marks it read; later opens keep the first time. */
    public void markRead(Instant now) {
        if (readAt == null) {
            readAt = now;
        }
    }

    public UUID getId() { return id; }
    public ShPatient getPatient() { return patient; }
    public InboundDelivery getDelivery() { return delivery; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public String getCategory() { return category; }
    public String getSeverity() { return severity; }
    public String getPriority() { return priority; }
    public String getActionId() { return actionId; }
    public String getStepId() { return stepId; }
    public String getSlaStatus() { return slaStatus; }
    public String getReferralId() { return referralId; }
    public Instant getAuthoredOn() { return authoredOn; }
    public Instant getReceivedAt() { return receivedAt; }
    public Instant getPushSentAt() { return pushSentAt; }
    public Instant getReadAt() { return readAt; }
}
