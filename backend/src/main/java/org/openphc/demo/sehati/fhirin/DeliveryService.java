package org.openphc.demo.sehati.fhirin;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.DataFormatException;
import ca.uhn.fhir.parser.IParser;
import ca.uhn.fhir.parser.LenientErrorHandler;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.CommunicationRequest;
import org.hl7.fhir.r4.model.Identifier;
import org.openphc.demo.sehati.domain.InboundDelivery;
import org.openphc.demo.sehati.domain.InboundDeliveryRepository;
import org.openphc.demo.sehati.domain.NotificationStored;
import org.openphc.demo.sehati.domain.ShNotification;
import org.openphc.demo.sehati.domain.ShNotificationRepository;
import org.openphc.demo.sehati.domain.ShPatient;
import org.openphc.demo.sehati.domain.ShPatientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores a delivery from the sehati receiver adaptor once (AD-6, INV-6): the delivery, the notice and, for an unknown
 * national ID, a placeholder patient (INV-8) in one transaction. {@link NotificationStored} is published inside the
 * transaction; the push sender acts on it after the commit.
 */
@Service
public class DeliveryService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryService.class);

    private final FhirContext fhir;
    private final CommunicationRequestMapper mapper;
    private final InboundDeliveryRepository deliveries;
    private final ShNotificationRepository notifications;
    private final ShPatientRepository patients;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public DeliveryService(FhirContext fhir, CommunicationRequestMapper mapper, InboundDeliveryRepository deliveries,
                           ShNotificationRepository notifications, ShPatientRepository patients,
                           ApplicationEventPublisher events, Clock clock) {
        this.fhir = fhir;
        this.mapper = mapper;
        this.deliveries = deliveries;
        this.notifications = notifications;
        this.patients = patients;
        this.events = events;
        this.clock = clock;
    }

    /** A parsed delivery: the resource, its delivery id and the raw body as received. */
    public record Parsed(IBaseResource resource, String deliveryId, String body) {
        public String resourceType() { return resource.fhirType(); }
    }

    /** {@code created} is false for a known delivery id (nothing was stored, no push follows). */
    public record Stored(InboundDelivery delivery, boolean created, UUID notificationId) {
    }

    /** Parses FHIR R4 JSON and resolves the delivery id; throws {@link NotFhirException} for anything else. */
    public Parsed parse(String body, String headerDeliveryId) {
        if (body == null || body.isBlank()) {
            throw new NotFhirException("The request has no body", null);
        }
        IBaseResource resource;
        try {
            IParser parser = fhir.newJsonParser().setParserErrorHandler(new LenientErrorHandler(false));
            resource = parser.parseResource(body);
        } catch (DataFormatException | ClassCastException | IllegalArgumentException e) {
            throw new NotFhirException("Not a FHIR R4 JSON resource: " + e.getMessage(), e);
        }
        return new Parsed(resource, deliveryId(resource, body, headerDeliveryId), body);
    }

    /** Header first, then the intelligence-delivery-id identifier, then a hash of the body. */
    String deliveryId(IBaseResource resource, String body, String headerDeliveryId) {
        if (headerDeliveryId != null && !headerDeliveryId.isBlank()) {
            return headerDeliveryId.strip();
        }
        return identifiers(resource).stream()
                .filter(i -> FhirCodes.DELIVERY_ID_SYSTEM.equals(i.getSystem()) && i.hasValue() && !i.getValue().isBlank())
                .map(i -> i.getValue().strip())
                .findFirst()
                .orElseGet(() -> "sha256:" + sha256(body));
    }

    @Transactional
    public Stored store(Parsed parsed) {
        Optional<InboundDelivery> known = deliveries.findByDeliveryId(parsed.deliveryId());
        if (known.isPresent()) {
            InboundDelivery d = known.get();
            log.atInfo().addKeyValue("deliveryId", d.getDeliveryId()).addKeyValue("resourceType", d.getResourceType())
                    .addKeyValue("nationalId", d.getNationalId()).log("Duplicate delivery: already stored, no push");
            return new Stored(d, false, notifications.findByDelivery(d).map(ShNotification::getId).orElse(null));
        }

        Instant now = clock.instant();
        CommunicationRequest cr = parsed.resource() instanceof CommunicationRequest c ? c : null;
        String nationalId = cr == null ? null : mapper.nationalId(cr).orElse(null);
        InboundDelivery delivery = deliveries.saveAndFlush(
                new InboundDelivery(parsed.deliveryId(), parsed.resourceType(), nationalId, parsed.body(), now));

        if (cr == null) {
            log.atInfo().addKeyValue("deliveryId", delivery.getDeliveryId()).addKeyValue("resourceType", parsed.resourceType())
                    .log("Delivery stored; not a CommunicationRequest, so no notice");
            return new Stored(delivery, true, null);
        }
        if (nationalId == null) {
            log.atWarn().addKeyValue("deliveryId", delivery.getDeliveryId()).addKeyValue("resourceType", parsed.resourceType())
                    .log("Delivery stored without a notice: no patient-upid identifier on recipient or subject");
            return new Stored(delivery, true, null);
        }

        ShPatient patient = patients.findByNationalId(nationalId).orElseGet(() -> {
            log.atInfo().addKeyValue("nationalId", nationalId).addKeyValue("deliveryId", delivery.getDeliveryId())
                    .log("Unknown national ID: placeholder patient created (source cce), notice kept");
            return patients.saveAndFlush(ShPatient.placeholder(nationalId, now));
        });
        ShNotification n = notifications.save(new ShNotification(patient, delivery, mapper.notice(cr, nationalId), now));
        events.publishEvent(new NotificationStored(n.getId()));
        log.atInfo().addKeyValue("deliveryId", delivery.getDeliveryId()).addKeyValue("nationalId", nationalId)
                .addKeyValue("resourceType", parsed.resourceType()).addKeyValue("notificationId", n.getId())
                .addKeyValue("actionId", n.getActionId()).addKeyValue("referralId", n.getReferralId()).log("Notice stored");
        return new Stored(delivery, true, n.getId());
    }

    /** For a delivery id that lost an insert race: the row the other request committed. */
    @Transactional(readOnly = true)
    public Optional<Stored> find(String deliveryId) {
        return deliveries.findByDeliveryId(deliveryId).map(d ->
                new Stored(d, false, notifications.findByDelivery(d).map(ShNotification::getId).orElse(null)));
    }

    private List<Identifier> identifiers(IBaseResource resource) {
        try {
            return fhir.newTerser().getValues(resource, resource.fhirType() + ".identifier", Identifier.class);
        } catch (RuntimeException e) {
            return List.of();   // a type without an identifier element
        }
    }

    private static String sha256(String body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
