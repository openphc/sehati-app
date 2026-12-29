package org.openphc.demo.sehati.push;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.IntegrationTest;
import org.openphc.demo.sehati.fhirin.DeliveryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.openphc.demo.sehati.Deliveries.communicationRequest;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Web Push after the commit, off the request thread, never failing the delivery (AD-9), with a stubbed push service. */
class PushSenderTest extends IntegrationTest {

    @Autowired DeliveryService deliveries;
    @Autowired TransactionTemplate tx;
    @Autowired JsonMapper json;

    @BeforeEach
    void pushOn() {
        when(gateway.enabled()).thenReturn(true);
    }

    @Test
    void pushIsSentAfterTheCommit_withTheNoticePayload() throws Exception {
        String nid = newNid();
        String endpoint = "https://push.example/" + nid;
        subscription(patient(nid), endpoint);
        List<Long> committedRowsSeenByPush = new CopyOnWriteArrayList<>();
        List<byte[]> payloads = new CopyOnWriteArrayList<>();
        when(gateway.send(eq(endpoint), anyString(), anyString(), any())).thenAnswer(inv -> {
            // another connection: sees the notice only if the delivery transaction has committed
            committedRowsSeenByPush.add(notices(nid));
            payloads.add(inv.getArgument(3));
            return 201;
        });

        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "downward-referral-sehati", "Go to your PHC"), id)
                .andExpect(status().isCreated());

        verify(gateway, timeout(3000)).send(eq(endpoint), eq("p256dh-key"), eq("auth-secret"), any());
        // verify() can return while the answer above is still running: wait for it before reading what it saw
        await().atMost(Duration.ofSeconds(3)).until(() -> !committedRowsSeenByPush.isEmpty());
        assertThat(committedRowsSeenByPush).containsExactly(1L);
        JsonNode p = json.readTree(payloads.get(0));
        String noticeId = jdbc.queryForObject("select n.id::text from sh_notification n join sh_patient s on s.id = n.patient_id where s.national_id = ?",
                String.class, nid);
        assertThat(p.get("title").asString()).isEqualTo("Go to your PHC");   // CCE's text
        assertThat(p.get("body").asString()).isEmpty();                      // not repeated
        assertThat(p.get("notificationId").asString()).isEqualTo(noticeId);
        assertThat(p.get("url").asString()).isEqualTo("/notices/" + noticeId);
        await().atMost(Duration.ofSeconds(3)).until(() -> pushSentAt(nid) != null);
    }

    @Test
    void rolledBackDelivery_sendsNoPush() throws Exception {
        String nid = newNid();
        subscription(patient(nid), "https://push.example/" + nid);
        String id = UUID.randomUUID().toString();
        var parsed = deliveries.parse(communicationRequest(id, nid, "x", "never committed"), id);

        tx.executeWithoutResult(status -> {
            deliveries.store(parsed);
            status.setRollbackOnly();
        });

        verify(gateway, after(1000).never()).send(anyString(), anyString(), anyString(), any());
        assertThat(notices(nid)).isZero();
    }

    @Test
    void goneSubscription_410or404_isDeleted_othersStillPushed() throws Exception {
        String nid = newNid();
        UUID patientId = patient(nid);
        subscription(patientId, "https://push.example/gone-410-" + nid);
        subscription(patientId, "https://push.example/gone-404-" + nid);
        subscription(patientId, "https://push.example/ok-" + nid);
        when(gateway.send(startsWith("https://push.example/gone-410-"), anyString(), anyString(), any())).thenReturn(410);
        when(gateway.send(startsWith("https://push.example/gone-404-"), anyString(), anyString(), any())).thenReturn(404);
        when(gateway.send(startsWith("https://push.example/ok-"), anyString(), anyString(), any())).thenReturn(201);

        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "x", "hello"), id).andExpect(status().isCreated());

        await().atMost(Duration.ofSeconds(3)).until(() -> subscriptions(patientId).size() == 1);
        assertThat(subscriptions(patientId)).containsExactly("https://push.example/ok-" + nid);
        await().atMost(Duration.ofSeconds(3)).until(() -> pushSentAt(nid) != null);
    }

    @Test
    void pushFailure_neverFailsTheDelivery_otherSubscriptionsStillPushed() throws Exception {
        String nid = newNid();
        UUID patientId = patient(nid);
        subscription(patientId, "https://push.example/down-" + nid);
        subscription(patientId, "https://push.example/ok-" + nid);
        when(gateway.send(startsWith("https://push.example/down-"), anyString(), anyString(), any()))
                .thenThrow(new java.io.IOException("push service unreachable"));
        when(gateway.send(startsWith("https://push.example/ok-"), anyString(), anyString(), any())).thenReturn(201);

        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "x", "hello"), id).andExpect(status().isCreated());

        verify(gateway, timeout(3000)).send(eq("https://push.example/ok-" + nid), anyString(), anyString(), any());
        await().atMost(Duration.ofSeconds(3)).until(() -> pushSentAt(nid) != null);
        assertThat(subscriptions(patientId)).hasSize(2);   // a failure is not "gone"
    }

    @Test
    void everyPushFails_noticeStoredWithoutPushSentAt() throws Exception {
        String nid = newNid();
        subscription(patient(nid), "https://push.example/" + nid);
        when(gateway.send(anyString(), anyString(), anyString(), any())).thenReturn(500);

        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "x", "hello"), id).andExpect(status().isCreated());

        verify(gateway, timeout(3000)).send(anyString(), anyString(), anyString(), any());
        Thread.sleep(300);
        assertThat(notices(nid)).isEqualTo(1);
        assertThat(pushSentAt(nid)).isNull();
    }

    @Test
    void noSubscription_orPushOff_noticeStored_nothingSent() throws Exception {
        String nid = newNid();
        patient(nid);
        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id, nid, "x", "hello"), id).andExpect(status().isCreated());

        String nid2 = newNid();
        subscription(patient(nid2), "https://push.example/" + nid2);
        when(gateway.enabled()).thenReturn(false);
        String id2 = UUID.randomUUID().toString();
        deliver("/sehati/fhir/CommunicationRequest", communicationRequest(id2, nid2, "x", "hello"), id2).andExpect(status().isCreated());

        verify(gateway, after(1000).never()).send(anyString(), anyString(), anyString(), any());
        assertThat(notices(nid)).isEqualTo(1);
        assertThat(notices(nid2)).isEqualTo(1);
        assertThat(pushSentAt(nid)).isNull();
        assertThat(pushSentAt(nid2)).isNull();
    }

    @Test
    void aBrowserWithAFamilysPushes_namesThePatient_aBrowserWithOneDoesNot() throws Exception {
        String mother = newNid();
        String son = newNid();
        UUID motherId = patient(mother);
        UUID sonId = patient(son);
        jdbc.update("update sh_patient set given_name = 'Noura', family_name = 'Sample' where id = ?", motherId);
        String shared = "https://push.example/family-" + mother;
        String own = "https://push.example/own-" + mother;
        subscription(motherId, shared);
        subscription(sonId, shared);
        subscription(motherId, own);
        List<byte[]> toShared = new CopyOnWriteArrayList<>();
        List<byte[]> toOwn = new CopyOnWriteArrayList<>();
        when(gateway.send(eq(shared), anyString(), anyString(), any())).thenAnswer(inv -> {
            toShared.add(inv.getArgument(3));
            return 201;
        });
        when(gateway.send(eq(own), anyString(), anyString(), any())).thenAnswer(inv -> {
            toOwn.add(inv.getArgument(3));
            return 201;
        });

        String id = UUID.randomUUID().toString();
        deliver("/sehati/fhir", communicationRequest(id, mother, "lab-result-sehati", "Your lab results are ready"), id)
                .andExpect(status().isCreated());

        await().atMost(Duration.ofSeconds(3)).until(() -> toShared.size() == 1 && toOwn.size() == 1);
        JsonNode named = json.readTree(toShared.get(0));
        assertThat(named.get("title").asString()).isEqualTo("Your lab results are ready");
        assertThat(named.get("body").asString()).isEqualTo("For Noura Sample");
        assertThat(json.readTree(toOwn.get(0)).get("body").asString()).isEmpty();
    }

    private List<String> subscriptions(UUID patientId) {
        return jdbc.queryForList("select endpoint from sh_push_subscription where patient_id = ?", String.class, patientId);
    }

    private Object pushSentAt(String nid) {
        return jdbc.queryForObject("select n.push_sent_at from sh_notification n join sh_patient p on p.id = n.patient_id where p.national_id = ?",
                Object.class, nid);
    }

    private long notices(String nid) {
        return jdbc.queryForObject("select count(*) from sh_notification n join sh_patient p on p.id = n.patient_id where p.national_id = ?",
                Long.class, nid);
    }
}
