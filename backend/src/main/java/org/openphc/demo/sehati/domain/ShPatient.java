package org.openphc.demo.sehati.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** The patient, keyed by national ID (INV-3). A placeholder ({@code source = cce}, no PIN) cannot sign in. */
@Entity
@Table(name = "sh_patient")
public class ShPatient {

    public static final String SOURCE_CCE = "cce";

    @Id
    private UUID id;
    private String nationalId;
    private String givenName;
    private String familyName;
    private String pin;
    private String source;
    private Instant createdAt;

    protected ShPatient() {
    }

    /** INV-8: a CCE delivery named a national ID Sehati does not know; the notice is kept for it. */
    public static ShPatient placeholder(String nationalId, Instant now) {
        ShPatient p = new ShPatient();
        p.id = UUID.randomUUID();
        p.nationalId = nationalId;
        p.source = SOURCE_CCE;
        p.createdAt = now;
        return p;
    }

    public String displayName() {
        String name = ((givenName == null ? "" : givenName) + " " + (familyName == null ? "" : familyName)).trim();
        return name.isEmpty() ? nationalId : name;
    }

    public UUID getId() { return id; }
    public String getNationalId() { return nationalId; }
    public String getGivenName() { return givenName; }
    public String getFamilyName() { return familyName; }
    public String getPin() { return pin; }
    public String getSource() { return source; }
    public Instant getCreatedAt() { return createdAt; }
}
