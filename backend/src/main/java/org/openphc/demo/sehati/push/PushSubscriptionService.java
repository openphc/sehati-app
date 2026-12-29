package org.openphc.demo.sehati.push;

import org.openphc.demo.sehati.domain.NotFoundException;
import org.openphc.demo.sehati.domain.ShPatient;
import org.openphc.demo.sehati.domain.ShPatientRepository;
import org.openphc.demo.sehati.domain.ShPushSubscription;
import org.openphc.demo.sehati.domain.ShPushSubscriptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The browser subscriptions of an account ("Enable notifications" in the PWA). A browser signed in to a family's
 * account (one mobile number, several patients) gets the pushes of every patient on it: one row per endpoint and
 * patient.
 */
@Service
public class PushSubscriptionService {

    private final ShPushSubscriptionRepository subscriptions;
    private final ShPatientRepository patients;
    private final Clock clock;

    public PushSubscriptionService(ShPushSubscriptionRepository subscriptions, ShPatientRepository patients, Clock clock) {
        this.subscriptions = subscriptions;
        this.patients = patients;
        this.clock = clock;
    }

    /**
     * The browser now gets the pushes of exactly these patients (the signed-in account's): their rows are stored or
     * refreshed, and rows for anyone else are dropped (a shared browser where another account signed in before).
     */
    @Transactional
    public void subscribe(List<String> nationalIds, String endpoint, String p256dh, String auth, String userAgent) {
        List<ShPatient> account = patients.findByNationalIdIn(nationalIds);
        if (account.isEmpty()) {
            throw new NotFoundException("No patient " + nationalIds);
        }
        String ua = userAgent == null ? null : userAgent.substring(0, Math.min(300, userAgent.length()));
        Map<java.util.UUID, ShPatient> byId = account.stream().collect(Collectors.toMap(ShPatient::getId, Function.identity()));
        for (ShPushSubscription s : subscriptions.findByEndpoint(endpoint)) {
            if (byId.remove(s.getPatient().getId()) != null) {
                s.update(s.getPatient(), p256dh, auth, ua);
            } else {
                subscriptions.delete(s);
            }
        }
        subscriptions.flush();   // the deletes first: (endpoint, patient) is unique
        byId.values().forEach(p -> subscriptions.save(new ShPushSubscription(p, endpoint, p256dh, auth, ua, clock.instant())));
    }

    /** Removes the browser's subscription for these patients (sign-out). */
    @Transactional
    public boolean unsubscribe(List<String> nationalIds, String endpoint) {
        return subscriptions.deleteByEndpointAndNationalIdIn(endpoint, nationalIds) > 0;
    }
}
