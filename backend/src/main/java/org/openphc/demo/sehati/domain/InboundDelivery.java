package org.openphc.demo.sehati.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One delivery from the sehati receiver adaptor, stored once per delivery id (AD-6); the audit trail. */
@Entity
@Table(name = "inbound_delivery")
public class InboundDelivery {

    @Id
    private UUID id;
    private String deliveryId;
    private String resourceType;
    private String nationalId;
    private String payload;
    private Instant receivedAt;

    protected InboundDelivery() {
    }

    public InboundDelivery(String deliveryId, String resourceType, String nationalId, String payload, Instant now) {
        this.id = UUID.randomUUID();
        this.deliveryId = deliveryId;
        this.resourceType = resourceType;
        this.nationalId = nationalId;
        this.payload = payload;
        this.receivedAt = now;
    }

    public UUID getId() { return id; }
    public String getDeliveryId() { return deliveryId; }
    public String getResourceType() { return resourceType; }
    public String getNationalId() { return nationalId; }
    public String getPayload() { return payload; }
    public Instant getReceivedAt() { return receivedAt; }
}
