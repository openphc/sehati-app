package org.openphc.demo.sehati.domain;

import java.time.Instant;

/**
 * What a CommunicationRequest says to the patient, as Sehati shows it. {@code referralId}: the Raqeem referral
 * (ServiceRequest id) the notice is about, when CCE names one; a booking needs it.
 */
public record Notice(String nationalId, String title, String body, String category, String severity, String priority,
                     String actionId, String stepId, String slaStatus, Instant authoredOn, String referralId) {
}
