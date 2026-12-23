package org.openphc.demo.sehati.domain;

import org.openphc.demo.sehati.raqeem.RaqeemClient.Found;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Lookup;
import org.openphc.demo.sehati.raqeem.RaqeemClient.NotFound;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Unavailable;
import org.openphc.demo.sehati.raqeem.RaqeemGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Locale;
import java.util.Optional;

/**
 * Sehati's thin patient registry. At every sign-in the patient is re-read from Raqeem (the source of truth): known to
 * Raqeem, the account is created or refreshed; no longer returned by Raqeem (e.g. sharing consent withdrawn), the
 * account is marked withdrawn, its push subscriptions are dropped and sign-in is refused. Without a Raqeem, or while
 * Raqeem cannot answer, a patient Sehati already knows (and not withdrawn) may still sign in.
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

    /** The signed-in patient's national ID (the UPID as Sehati stores it). */
    public String signIn(String typed) {
        String input = typed == null ? "" : typed.strip();
        Optional<ShPatient> local = find(input);
        Lookup lookup = raqeem.patient(local.map(ShPatient::getNationalId).orElse(input));

        return switch (lookup) {
            case null -> local.filter(p -> !p.withdrawn()).map(ShPatient::getNationalId)
                    .orElseThrow(() -> new UnknownPatientException("No patient " + input + " in Sehati"));
            case Found f -> tx.execute(s -> {
                ShPatient p = find(input).or(() -> find(f.patient().upid()))
                        .map(existing -> {
                            existing.refresh(f.patient(), clock.instant());
                            return existing;
                        })
                        .orElseGet(() -> {
                            log.atInfo().addKeyValue("nationalId", f.patient().upid())
                                    .log("First sign-in: patient added to Sehati from Raqeem");
                            return ShPatient.fromRaqeem(f.patient(), clock.instant());
                        });
                return patients.save(p).getNationalId();
            });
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
