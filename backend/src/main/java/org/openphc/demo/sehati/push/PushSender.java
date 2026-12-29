package org.openphc.demo.sehati.push;

import org.openphc.demo.sehati.domain.NotificationStored;
import org.openphc.demo.sehati.domain.ShNotification;
import org.openphc.demo.sehati.domain.ShNotificationRepository;
import org.openphc.demo.sehati.domain.ShPushSubscription;
import org.openphc.demo.sehati.domain.ShPushSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sends the Web Push for a stored notice (AD-9): after the delivery commit, on another thread, so a 201 always means
 * the notice is stored and a slow push service never delays the adaptor. A push failure is logged and never fails the
 * delivery; a 404/410 deletes that subscription. {@code push_sent_at} is set after the first accepted push.
 */
@Component
public class PushSender {

    private static final Logger log = LoggerFactory.getLogger(PushSender.class);

    private final PushGateway gateway;
    private final ShNotificationRepository notifications;
    private final ShPushSubscriptionRepository subscriptions;
    private final JsonMapper json;
    private final Clock clock;

    /** Where Sehati is served ("" or e.g. "/sehati"): the notice link in a push is under it. */
    private final String basePath;

    public PushSender(PushGateway gateway, ShNotificationRepository notifications,
                      ShPushSubscriptionRepository subscriptions, JsonMapper json, Clock clock,
                      @org.springframework.beans.factory.annotation.Value("${server.servlet.context-path:}") String basePath) {
        this.basePath = basePath == null ? "" : basePath.replaceAll("/+$", "");
        this.gateway = gateway;
        this.notifications = notifications;
        this.subscriptions = subscriptions;
        this.json = json;
        this.clock = clock;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStored(NotificationStored event) {
        try {
            push(event.notificationId());
        } catch (RuntimeException e) {
            log.atError().setCause(e).addKeyValue("notificationId", event.notificationId()).log("Push failed");
        }
    }

    /** @return the number of subscriptions the push service accepted the message for */
    public int push(UUID notificationId) {
        ShNotification n = notifications.findById(notificationId).orElse(null);
        if (n == null) {
            log.atWarn().addKeyValue("notificationId", notificationId).log("No such notice to push");
            return 0;
        }
        String nationalId = n.getPatient().getNationalId();
        List<ShPushSubscription> subs = subscriptions.findByPatientId(n.getPatient().getId());
        if (subs.isEmpty()) {
            log.atInfo().addKeyValue("notificationId", notificationId).addKeyValue("nationalId", nationalId)
                    .log("No push subscription: the inbox shows the notice on its next poll");
            return 0;
        }
        if (!gateway.enabled()) {
            log.atInfo().addKeyValue("notificationId", notificationId).addKeyValue("nationalId", nationalId)
                    .log("Web Push is off (no VAPID keys): the inbox shows the notice on its next poll");
            return 0;
        }
        byte[] payload = payload(n, false);
        byte[] named = null;
        int accepted = 0;
        for (ShPushSubscription s : subs) {
            try {
                // A browser that gets a whole family's pushes: say whom this one is for
                boolean shared = subscriptions.countByEndpoint(s.getEndpoint()) > 1;
                if (shared && named == null) {
                    named = payload(n, true);
                }
                int status = gateway.send(s.getEndpoint(), s.getP256dh(), s.getAuth(), shared ? named : payload);
                if (status >= 200 && status < 300) {
                    accepted++;
                } else if (status == 404 || status == 410) {
                    subscriptions.deleteByEndpoint(s.getEndpoint());
                    log.atInfo().addKeyValue("notificationId", notificationId).addKeyValue("nationalId", nationalId)
                            .addKeyValue("status", status).log("Push subscription gone: deleted");
                } else {
                    log.atWarn().addKeyValue("notificationId", notificationId).addKeyValue("nationalId", nationalId)
                            .addKeyValue("status", status).log("Push service refused the message");
                }
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.atWarn().setCause(e).addKeyValue("notificationId", notificationId).addKeyValue("nationalId", nationalId)
                        .log("Push failed for one subscription");
            }
        }
        if (accepted > 0) {
            notifications.markPushSent(notificationId, clock.instant());
            log.atInfo().addKeyValue("notificationId", notificationId).addKeyValue("nationalId", nationalId)
                    .addKeyValue("subscriptions", accepted).log("Push sent");
        }
        return accepted;
    }

    /**
     * The service worker shows {@code title}/{@code body} and opens {@code url} on click. {@code forWhom}: the browser
     * gets several patients' pushes (one mobile number, a family), so the body starts with "For <name>".
     */
    byte[] payload(ShNotification n, boolean forWhom) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("title", n.getTitle());
        // The title is usually the whole CCE text: no second line repeating it
        String body = n.getBody() == null || n.getBody().equals(n.getTitle()) ? "" : n.getBody();
        if (forWhom) {
            String who = "For " + n.getPatient().displayName();
            body = body.isEmpty() ? who : who + "\n" + body;
        }
        p.put("body", body);
        p.put("notificationId", n.getId().toString());
        p.put("url", basePath + "/notices/" + n.getId());   // under the base path (SEHATI_BASE_PATH)
        return json.writeValueAsString(p).getBytes(StandardCharsets.UTF_8);
    }
}
