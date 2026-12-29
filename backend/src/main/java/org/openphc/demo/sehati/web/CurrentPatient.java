package org.openphc.demo.sehati.web;

import java.util.List;

/**
 * The patient being viewed (the selected one of the signed-in account's patients). Declare it as a controller
 * parameter instead of reading {@code Authentication.getName()}: on a family's account that is the mobile number, not
 * a patient.
 *
 * @param nationalId the selected patient's UPID: every inbox, booking and profile call is about this patient
 * @param profiles   every patient on the account (one for a UPID sign-in)
 * @param chosen     the patient picked whom to view; false right after signing in to an account of several
 */
public record CurrentPatient(String nationalId, List<String> profiles, boolean chosen) {
}
