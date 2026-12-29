package org.openphc.demo.sehati.domain;

import org.openphc.demo.sehati.raqeem.RaqeemClient.Found;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Lookup;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Matches;
import org.openphc.demo.sehati.raqeem.RaqeemClient.NotFound;
import org.openphc.demo.sehati.raqeem.RaqeemClient.PhoneLookup;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemPatient;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Unavailable;
import org.openphc.demo.sehati.raqeem.RaqeemGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Sehati's thin patient registry. At every sign-in the patient is re-read from Raqeem (the source of truth): known to
 * Raqeem, the account is created or refreshed; no longer returned by Raqeem (e.g. sharing consent withdrawn), the
 * account is marked withdrawn, its push subscriptions are dropped and sign-in is refused. Without a Raqeem, or while
 * Raqeem cannot answer, a patient Sehati already knows (and not withdrawn) may still sign in.
 * <p>
 * The patient signs in with a mobile number or a UPID. A mobile number can be a whole family's: every patient Raqeem
 * returns for it is created or refreshed, and the account holds them all (the patient picks whom to view). A phone
 * search never withdraws anyone: a patient missing from it may simply have another number.
 */
@Service
public class PatientRegistry {

    private static final Logger log = LoggerFactory.getLogger(PatientRegistry.class);

    private final ShPatientRepository patients;
    private final ShPushSubscriptionRepository subscriptions;
    private final RaqeemGateway raqeem;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PatientRegistry(ShPatientRepository patients, ShPushSubscriptionRepository subscriptions,
                           RaqeemGateway raqeem, TransactionTemplate tx, Clock clock) {
        this.patients = patients;
        this.subscriptions = subscriptions;
        this.raqeem = raqeem;
        this.tx = tx;
        this.clock = clock;
    }

    /** Neither Raqeem nor Sehati knows the patient, or Raqeem no longer returns them. */
    public static class UnknownPatientException extends RuntimeException {
        public UnknownPatientException(String message) { super(message); }
    }

    /** Raqeem could not answer, and Sehati cannot let the patient in without it. */
    public static class RaqeemUnavailableException extends RuntimeException {
        public RaqeemUnavailableException(String message) { super(message); }
    }

    /** Neither Raqeem nor Sehati has a patient on this mobile number. */
    public static class UnknownPhoneException extends UnknownPatientException {
        public UnknownPhoneException(String message) { super(message); }
    }

    /** Spaces, dashes, dots and parentheses people type in a phone number. */
    private static final Pattern PHONE_SEPARATORS = Pattern.compile("[\\s().-]");
    /** A phone number once the separators are gone: an optional '+' and 9 to 15 digits. */
    private static final Pattern PHONE = Pattern.compile("\\+?\\d{9,15}");

    /** The mobile number typed, as digits only (no '+'), or null when what was typed is not one (a UPID). */
    public static String phoneDigits(String typed) {
        if (typed == null) {
            return null;
        }
        String compact = PHONE_SEPARATORS.matcher(typed.strip()).replaceAll("");
        return PHONE.matcher(compact).matches() ? compact.replace("+", "") : null;
    }

    /**
     * Signs in with a mobile number or a UPID; the national IDs (UPIDs as Sehati stores them) of the account's
     * patients, never empty: one for a UPID, every patient on the number for a mobile number.
     */
    public List<String> signIn(String typed) {
        String phone = phoneDigits(typed);
        return phone != null ? signInByPhone(phone) : List.of(signInByUpid(typed));
    }

    private List<String> signInByPhone(String digits) {
        PhoneLookup lookup = raqeem.patientsByPhone(digits);
        return switch (lookup) {
            case null -> localByPhone(digits)
                    .orElseThrow(() -> new UnknownPhoneException("No patient with this mobile number"));
            case Matches m -> tx.execute(s -> {
                List<String> ids = new ArrayList<>();
                for (RaqeemPatient r : m.patients()) {
                    ids.add(patients.save(createOrRefresh(r.upid(), r)).getNationalId());
                }
                log.atInfo().addKeyValue("patients", ids.size()).log("Signed in by mobile number");
                return List.copyOf(new LinkedHashSet<>(ids));
            });
            case NotFound n -> throw new UnknownPhoneException("No patient with this mobile number");
            case Unavailable u -> localByPhone(digits).map(ids -> {
                log.atWarn().addKeyValue("patients", ids.size()).addKeyValue("reason", u.reason())
                        .log("Raqeem unavailable: signed in by mobile number with Sehati's copy");
                return ids;
            }).orElseThrow(() -> new RaqeemUnavailableException(u.reason()));
        };
    }

    /** Sehati's own patients on the number (last 9 digits, as Raqeem compares), not withdrawn; empty for none. */
    private Optional<List<String>> localByPhone(String digits) {
        if (digits.length() < 9) {
            return Optional.empty();
        }
        List<String> ids = patients.findActiveByPhoneSuffix(digits.substring(digits.length() - 9)).stream()
                .map(ShPatient::getNationalId).toList();
        return ids.isEmpty() ? Optional.empty() : Optional.of(ids);
    }

    private ShPatient createOrRefresh(String typed, RaqeemPatient r) {
        return find(typed).or(() -> find(r.upid()))
                .map(existing -> {
                    existing.refresh(r, clock.instant());
                    return existing;
                })
                .orElseGet(() -> {
                    log.atInfo().addKeyValue("nationalId", r.upid()).log("First sign-in: patient added to Sehati from Raqeem");
                    return ShPatient.fromRaqeem(r, clock.instant());
                });
    }

    /** The signed-in patient's national ID (the UPID as Sehati stores it). */
    private String signInByUpid(String typed) {
        String input = typed == null ? "" : typed.strip();
        Optional<ShPatient> local = find(input);
        Lookup lookup = raqeem.patient(local.map(ShPatient::getNationalId).orElse(input));

        return switch (lookup) {
            case null -> local.filter(p -> !p.withdrawn()).map(ShPatient::getNationalId)
                    .orElseThrow(() -> new UnknownPatientException("No patient " + input + " in Sehati"));
            case Found f -> tx.execute(s -> patients.save(createOrRefresh(input, f.patient())).getNationalId());
            case NotFound n -> {
                local.ifPresent(p -> tx.executeWithoutResult(s -> {
                    ShPatient fresh = patients.findById(p.getId()).orElseThrow();
                    boolean already = fresh.withdrawn();
                    fresh.withdraw(clock.instant());
                    subscriptions.deleteAll(subscriptions.findByPatientId(fresh.getId()));
                    if (!already) {
                        log.atWarn().addKeyValue("nationalId", fresh.getNationalId())
                                .log("Raqeem no longer returns the patient: account withdrawn, push stopped");
                    }
                }));
                throw new UnknownPatientException("Raqeem does not return patient " + input);
            }
            case Unavailable u -> local.filter(p -> !p.withdrawn()).map(p -> {
                log.atWarn().addKeyValue("nationalId", p.getNationalId()).addKeyValue("reason", u.reason())
                        .log("Raqeem unavailable: known patient signed in with Sehati's copy");
                return p.getNationalId();
            }).orElseThrow(() -> new RaqeemUnavailableException(u.reason()));
        };
    }

    /** As typed, then upper-case (NID-SA-…), then lower-case (a UPID UUID). */
    private Optional<ShPatient> find(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        return patients.findByNationalId(id)
                .or(() -> patients.findByNationalId(id.toUpperCase(Locale.ROOT)))
                .or(() -> patients.findByNationalId(id.toLowerCase(Locale.ROOT)));
    }
}
