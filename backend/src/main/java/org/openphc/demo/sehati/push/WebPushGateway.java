package org.openphc.demo.sehati.push;

import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import nl.martijndwars.webpush.Urgency;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.security.GeneralSecurityException;
import java.security.Security;

/**
 * Web Push with VAPID through the web-push library (BouncyCastle for the P-256 and aes128gcm crypto). It calls only
 * the browser's push service (FCM, Mozilla autopush, Apple): never OpenHIM or CCE (INV-10).
 */
@Component
public class WebPushGateway implements PushGateway {

    private static final Logger log = LoggerFactory.getLogger(WebPushGateway.class);

    /** A notice not delivered within a day is stale for the demo. */
    static final int TTL_SECONDS = 24 * 3600;

    private final PushService pushService;

    public WebPushGateway(VapidProperties vapid) throws GeneralSecurityException {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        if (vapid.configured()) {
            this.pushService = new PushService(vapid.publicKey().strip(), vapid.privateKey().strip(), vapid.subject());
        } else {
            this.pushService = null;
            log.warn("No VAPID keys (SEHATI_VAPID_PUBLIC_KEY / SEHATI_VAPID_PRIVATE_KEY): notices are stored, Web Push is off");
        }
    }

    @Override
    public boolean enabled() {
        return pushService != null;
    }

    @Override
    public int send(String endpoint, String p256dh, String auth, byte[] payload) throws Exception {
        if (pushService == null) {
            throw new IllegalStateException("Web Push is off: no VAPID keys");
        }
        Notification notification = Notification.builder()
                .endpoint(endpoint).userPublicKey(p256dh).userAuth(auth).payload(payload)
                .ttl(TTL_SECONDS).urgency(Urgency.HIGH)
                .build();
        // aes128gcm (RFC 8291): the encoding every current push service takes, Apple's included.
        HttpResponse response = pushService.send(notification, Encoding.AES128GCM);
        return response.getStatusLine().getStatusCode();
    }
}
