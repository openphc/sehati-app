package org.openphc.demo.sehati.push;

import org.openphc.demo.sehati.domain.NotFoundException;
import org.openphc.demo.sehati.domain.ShPatient;
import org.openphc.demo.sehati.domain.ShPatientRepository;
import org.openphc.demo.sehati.domain.ShPushSubscription;
import org.openphc.demo.sehati.domain.ShPushSubscriptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** The browser subscriptions of a patient ("Enable notifications" in the PWA). */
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

    /** Stores or refreshes the browser's subscription for this patient (one row per endpoint). */
    @Transactional
    public ShPushSubscription subscribe(String nationalId, String endpoint, String p256dh, String auth, String userAgent) {
        ShPatient patient = patients.findByNationalId(nationalId)
                .orElseThrow(() -> new NotFoundException("No patient " + nationalId));
        String ua = userAgent == null ? null : userAgent.substring(0, Math.min(300, userAgent.length()));
        return subscriptions.findByEndpoint(endpoint)
                .map(s -> {
                    s.update(patient, p256dh, auth, ua);
                    return s;
                })
                .orElseGet(() -> subscriptions.save(new ShPushSubscription(patient, endpoint, p256dh, auth, ua, clock.instant())));
    }

    /** Removes the browser's subscription if it belongs to this patient. */
    @Transactional
    public boolean unsubscribe(String nationalId, String endpoint) {
        return subscriptions.deleteByEndpointAndNationalId(endpoint, nationalId) > 0;
    }
}
