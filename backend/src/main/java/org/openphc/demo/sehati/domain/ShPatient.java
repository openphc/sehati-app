package org.openphc.demo.sehati.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemPatient;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The patient, keyed by national ID, which holds the patient's UPID (INV-3). Sehati's thin registry: Raqeem is the
 * source of truth, and its details (name, gender, birth date, phone) are copied at each sign-in. A placeholder
 * ({@code source = cce}) is created when CCE names a patient Sehati does not know yet. Every patient signs in with the
 * one shared PIN ({@code sehati.pin}); the {@code pin} column is no longer used.
 */
@Entity
@Table(name = "sh_patient")
public class ShPatient {

    public static final String SOURCE_CCE = "cce";
    public static final String SOURCE_RAQEEM = "raqeem";

    @Id
    private UUID id;
    private String nationalId;
    private String givenName;
    private String familyName;
    private String pin;
    private String source;
    private Instant createdAt;
    private String phone;
    private String gender;
    private LocalDate birthDate;
    private Instant syncedAt;
    private Instant withdrawnAt;

    protected ShPatient() {
    }

    /**
     * INV-8: a CCE delivery named a patient Sehati does not know; the notice is kept for it. The name comes from Raqeem
     * at the patient's first sign-in.
     */
    public static ShPatient placeholder(String nationalId, Instant now) {
        ShPatient p = new ShPatient();
        p.id = UUID.randomUUID();
        p.nationalId = nationalId;
        p.source = SOURCE_CCE;
        p.createdAt = now;
        return p;
    }

    /** First sign-in of a patient Raqeem knows and Sehati does not. */
    public static ShPatient fromRaqeem(RaqeemPatient r, Instant now) {
        ShPatient p = new ShPatient();
        p.id = UUID.randomUUID();
        p.nationalId = r.upid();
        p.source = SOURCE_RAQEEM;
        p.createdAt = now;
        p.refresh(r, now);
        return p;
    }

    /** Copies Raqeem's details (Raqeem is the source of truth) and clears a withdrawal. */
    public void refresh(RaqeemPatient r, Instant now) {
        if (r.givenName() != null || r.familyName() != null) {
            givenName = r.givenName();
            familyName = r.familyName();
        }
        gender = r.gender();
        birthDate = r.birthDate();
        phone = r.phone();
        syncedAt = now;
        withdrawnAt = null;
    }

    /** Raqeem no longer returns the patient (e.g. sharing consent withdrawn). */
    public void withdraw(Instant now) {
        if (withdrawnAt == null) {
            withdrawnAt = now;
        }
        syncedAt = now;
    }

    public boolean withdrawn() {
        return withdrawnAt != null;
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
    public String getPhone() { return phone; }
    public String getGender() { return gender; }
    public LocalDate getBirthDate() { return birthDate; }
    public Instant getSyncedAt() { return syncedAt; }
    public Instant getWithdrawnAt() { return withdrawnAt; }
}
