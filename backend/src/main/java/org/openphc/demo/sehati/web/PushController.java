package org.openphc.demo.sehati.web;

import jakarta.validation.Valid;
import org.openphc.demo.sehati.push.PushGateway;
import org.openphc.demo.sehati.push.PushSubscriptionService;
import org.openphc.demo.sehati.push.VapidProperties;
import org.openphc.demo.sehati.web.ApiDtos.EndpointInput;
import org.openphc.demo.sehati.web.ApiDtos.PublicKey;
import org.openphc.demo.sehati.web.ApiDtos.SubscriptionInput;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Web Push sign-up from the PWA: the VAPID public key, and the browser's subscription. */
@RestController
@RequestMapping("/api/push")
public class PushController {

    private final VapidProperties vapid;
    private final PushGateway gateway;
    private final PushSubscriptionService subscriptions;

    public PushController(VapidProperties vapid, PushGateway gateway, PushSubscriptionService subscriptions) {
        this.vapid = vapid;
        this.gateway = gateway;
        this.subscriptions = subscriptions;
    }

    @GetMapping("/public-key")
    public PublicKey publicKey() {
        return new PublicKey(vapid.configured() ? vapid.publicKey().strip() : null, gateway.enabled());
    }

    @PostMapping("/subscription")
    public ResponseEntity<Void> subscribe(CurrentPatient patient, @Valid @RequestBody SubscriptionInput in,
                                          @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        // Every patient on the account: a family sharing a phone gets everyone's pushes, whoever is being viewed
        subscriptions.subscribe(patient.profiles(), in.endpoint(), in.keys().p256dh(), in.keys().auth(), userAgent);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/subscription")
    public ResponseEntity<Void> unsubscribe(CurrentPatient patient, @Valid @RequestBody EndpointInput in) {
        subscriptions.unsubscribe(patient.profiles(), in.endpoint());
        return ResponseEntity.noContent().build();
    }
}
