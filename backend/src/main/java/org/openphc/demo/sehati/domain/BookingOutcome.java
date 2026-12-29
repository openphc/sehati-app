package org.openphc.demo.sehati.domain;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What Raqeem's answer to a booking means for the patient. Raqeem explains a refusal in the OperationOutcome's
 * {@code diagnostics}, naming one of its refusal codes (no_slot, referral_closed, already_booked, wrong_patient,
 * facility_not_found, date_out_of_window, sharing_not_consented, no_referral, bad_request). Sehati adds its own for
 * the rest: switched_off (503, inbound is off at the site), unreachable (no answer) and refused (anything else).
 */
public final class BookingOutcome {

    public static final String ALREADY_BOOKED = "already_booked";
    public static final String SWITCHED_OFF = "switched_off";
    public static final String UNREACHABLE = "unreachable";
    public static final String REFUSED = "refused";

    /** Raqeem's refusal codes, with what the patient reads. */
    private static final Map<String, String> MESSAGES = Map.ofEntries(
            Map.entry("no_slot", "There is no free slot at this facility on that day. Please pick another day."),
            Map.entry("referral_closed", "This referral is closed at your PHC, so it can't be booked any more."),
            Map.entry(ALREADY_BOOKED, "Your visit for this referral is already booked."),
            Map.entry("wrong_patient", "This referral is for another patient, so it can't be booked from here."),
            Map.entry("facility_not_found", "Your PHC does not know this facility. Please pick another one."),
            Map.entry("date_out_of_window", "Please pick a day from tomorrow to 14 days ahead."),
            Map.entry("sharing_not_consented",
                    "Your PHC record is not shared with Sehati, so the visit can't be booked here. Please call your PHC."),
            Map.entry("no_referral", "Your PHC has no record of this referral yet. Please try again later."),
            Map.entry("bad_request", "Your PHC could not read the booking. Please try again later."),
            Map.entry(SWITCHED_OFF, "Booking is switched off at the PHC right now. Please try again later."),
            Map.entry(UNREACHABLE, "Your PHC could not be reached. Please try again."),
            Map.entry(REFUSED, "Your PHC could not take the booking. Please try again later."));

    private static final Pattern RAQEEM_CODE = Pattern.compile("\\b(no_slot|referral_closed|already_booked|wrong_patient"
            + "|facility_not_found|date_out_of_window|sharing_not_consented|no_referral|bad_request)\\b");

    private BookingOutcome() {
    }

    /**
     * The outcome code: a Raqeem refusal code named in the diagnostics (whatever the status: a re-posted event id
     * answers 200 with the earlier outcome), else Sehati's own for a failure, else null (booked).
     */
    public static String code(int status, String diagnostics) {
        if (diagnostics != null) {
            Matcher m = RAQEEM_CODE.matcher(diagnostics.toLowerCase(Locale.ROOT));
            if (m.find()) {
                return m.group(1);
            }
        }
        if (status == 0) {
            return UNREACHABLE;
        }
        if (status == 503) {
            return SWITCHED_OFF;
        }
        return status >= 200 && status < 300 ? null : REFUSED;
    }

    /** Booked: Raqeem processed it or will shortly (201, 202, 200 for a re-post), or it was booked already. */
    public static boolean booked(int status, String code) {
        return ALREADY_BOOKED.equals(code) || (status >= 200 && status < 300 && code == null);
    }

    /** The plain message for the patient, or null for none (booked). */
    public static String message(String code) {
        return code == null ? null : MESSAGES.getOrDefault(code, MESSAGES.get(REFUSED));
    }

    /**
     * Raqeem decided the event (named one of its refusal codes): sending the same event id again would only read that
     * decision back, so a new attempt needs a new id. No answer, a 503 or an unexplained refusal may never have been
     * recorded: a resend keeps the id, so it can never be applied twice.
     */
    public static boolean settledByRaqeem(String code) {
        return code != null && !UNREACHABLE.equals(code) && !SWITCHED_OFF.equals(code) && !REFUSED.equals(code);
    }
}
