package org.openphc.demo.sehati.push;

/** Sends one encrypted Web Push message to a browser's push service (stubbed in tests). */
public interface PushGateway {

    /** False when no VAPID keys are configured: nothing can be pushed. */
    boolean enabled();

    /**
     * @return the push service's HTTP status (201 accepted; 404/410 the subscription is gone)
     * @throws Exception when the push service cannot be reached or the message cannot be built
     */
    int send(String endpoint, String p256dh, String auth, byte[] payload) throws Exception;
}
