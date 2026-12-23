package org.openphc.demo.sehati.fhirin;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.OperationOutcome.IssueSeverity;
import org.hl7.fhir.r4.model.OperationOutcome.IssueType;
import org.openphc.demo.sehati.fhirin.DeliveryService.Parsed;
import org.openphc.demo.sehati.fhirin.DeliveryService.Stored;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/**
 * {@code fhir-in}: CCE's deliveries for the patient app. Two ways in:
 * <ul>
 *   <li><b>direct</b> from CCE intelligence: {@code POST /sehati/fhir} (or {@code /fhir}), the resource type read from
 *       the body. CCE's receiver-adaptor entry for {@code PATIENT_APP} points here; it sends its
 *       {@code Authorization: Bearer} token, which {@link InboundTokenFilter} checks when {@code sehati.inbound-token}
 *       is set;</li>
 *   <li>through the sehati receiver adaptor and OpenHIM (the local harness): {@code /fhir/{type}} and
 *       {@code /sehati/fhir/{type}}, as the OpenHIM route keeps the incoming path.</li>
 * </ul>
 * A new delivery is 201 after the commit; a known delivery id is 200 with the same Location; only a body that is not
 * FHIR R4 JSON is 400.
 */
@RestController
public class FhirInController {

    private static final Logger log = LoggerFactory.getLogger(FhirInController.class);
    static final MediaType FHIR_JSON = MediaType.parseMediaType("application/fhir+json");

    private final DeliveryService deliveries;
    private final FhirContext fhir;

    public FhirInController(DeliveryService deliveries, FhirContext fhir) {
        this.deliveries = deliveries;
        this.fhir = fhir;
    }

    /** Direct from CCE: the resource type comes from the body. */
    @PostMapping({"/fhir", "/sehati/fhir"})
    public ResponseEntity<String> receiveDirect(@RequestBody(required = false) String body,
                                                @RequestHeader(value = FhirCodes.DELIVERY_ID_HEADER, required = false) String deliveryId) {
        return receive(null, body, deliveryId);
    }

    @PostMapping({"/fhir/{type}", "/sehati/fhir/{type}"})
    public ResponseEntity<String> receive(@PathVariable String type,
                                          @RequestBody(required = false) String body,
                                          @RequestHeader(value = FhirCodes.DELIVERY_ID_HEADER, required = false) String deliveryId) {
        Parsed parsed = deliveries.parse(body, deliveryId);
        if (type != null && !type.equals(parsed.resourceType())) {
            log.atWarn().addKeyValue("deliveryId", parsed.deliveryId()).addKeyValue("resourceType", parsed.resourceType())
                    .log("Delivery path names " + type + "; the body's resourceType is used");
        }
        Stored stored;
        try {
            stored = deliveries.store(parsed);   // commits here
        } catch (DataIntegrityViolationException race) {
            // The same delivery id (or a new national ID) committed by a concurrent request: answer as a duplicate.
            stored = deliveries.find(parsed.deliveryId()).orElseGet(() -> deliveries.store(parsed));
        }
        URI location = URI.create("/fhir/" + stored.delivery().getResourceType() + "/" + stored.delivery().getId());
        String text = stored.created()
                ? (stored.notificationId() != null ? "Stored as notice " + stored.notificationId() : "Stored, no notice")
                : "Already received: delivery " + stored.delivery().getDeliveryId();
        return ResponseEntity.status(stored.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .location(location)
                .contentType(FHIR_JSON)
                .body(outcome(IssueSeverity.INFORMATION, IssueType.INFORMATIONAL, text));
    }

    @ExceptionHandler(NotFhirException.class)
    ResponseEntity<String> notFhir(NotFhirException e) {
        log.atWarn().log("Delivery refused (400): " + e.getMessage());
        return ResponseEntity.badRequest().contentType(FHIR_JSON)
                .body(outcome(IssueSeverity.ERROR, IssueType.STRUCTURE, e.getMessage()));
    }

    private String outcome(IssueSeverity severity, IssueType type, String text) {
        OperationOutcome oo = new OperationOutcome();
        oo.addIssue().setSeverity(severity).setCode(type).setDiagnostics(text);
        return fhir.newJsonParser().encodeResourceToString(oo);
    }
}
