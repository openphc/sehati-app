package org.openphc.demo.sehati.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A browser's Web Push subscription for one patient (the endpoint is unique). */
@Entity
@Table(name = "sh_push_subscription")
public class ShPushSubscription {

    @Id
    private UUID id;
    @ManyToOne(optional = false)
    @JoinColumn(name = "patient_id")
    private ShPatient patient;
    private String endpoint;
    private String p256dh;
    private String auth;
    private String userAgent;
    private Instant createdAt;

    protected ShPushSubscription() {
    }

    public ShPushSubscription(ShPatient patient, String endpoint, String p256dh, String auth, String userAgent, Instant now) {
        this.id = UUID.randomUUID();
        this.patient = patient;
        this.endpoint = endpoint;
        update(patient, p256dh, auth, userAgent);
        this.createdAt = now;
    }

    /** The same browser subscribing again (possibly signed in as another patient) takes over the endpoint. */
    public void update(ShPatient patient, String p256dh, String auth, String userAgent) {
        this.patient = patient;
        this.p256dh = p256dh;
        this.auth = auth;
        this.userAgent = userAgent;
    }

    public UUID getId() { return id; }
    public ShPatient getPatient() { return patient; }
    public String getEndpoint() { return endpoint; }
    public String getP256dh() { return p256dh; }
    public String getAuth() { return auth; }
    public String getUserAgent() { return userAgent; }
    public Instant getCreatedAt() { return createdAt; }
}
