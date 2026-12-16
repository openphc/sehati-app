package org.openphc.demo.sehati.fhirin;

import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.CommunicationRequest;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.PrimitiveType;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.openphc.demo.sehati.domain.Notice;
import org.openphc.demo.sehati.domain.NoticeTitles;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Reads what Sehati shows from a CCE CommunicationRequest: the patient (the {@code patient-upid} identifier, recipient
 * first, then subject: INV-3), the payload text, the category, and the {@code cce-*} extensions (severity, action id,
 * step id, SLA status).
 */
@Component
public class CommunicationRequestMapper {

    /** The patient's national ID, or empty when neither recipient nor subject carries a patient-upid identifier. */
    public Optional<String> nationalId(CommunicationRequest cr) {
        return Stream.concat(cr.getRecipient().stream(), Stream.of(cr.getSubject()))
                .map(CommunicationRequestMapper::upid)
                .flatMap(Optional::stream)
                .findFirst();
    }

    public Notice notice(CommunicationRequest cr, String nationalId) {
        String text = cr.getPayload().stream()
                .filter(p -> p.getContent() instanceof StringType)
                .map(p -> ((StringType) p.getContent()).getValue())
                .filter(s -> s != null && !s.isBlank())
                .findFirst().orElse(null);
        String actionId = extension(cr, FhirCodes.EXT_ACTION_ID);
        return new Notice(nationalId,
                NoticeTitles.title(actionId, text),
                text == null ? "" : text.strip(),
                category(cr.getCategory()),
                extension(cr, FhirCodes.EXT_SEVERITY),
                cr.hasPriority() ? cr.getPriority().toCode() : null,
                actionId,
                extension(cr, FhirCodes.EXT_STEP_ID),
                extension(cr, FhirCodes.EXT_SLA_STATUS),
                cr.hasAuthoredOn() ? cr.getAuthoredOn().toInstant() : null);
    }

    private static Optional<String> upid(Reference ref) {
        if (ref == null || !ref.hasIdentifier()) {
            return Optional.empty();
        }
        Identifier id = ref.getIdentifier();
        return FhirCodes.PATIENT_UPID_SYSTEM.equals(id.getSystem()) && id.hasValue() && !id.getValue().isBlank()
                ? Optional.of(id.getValue().strip())
                : Optional.empty();
    }

    private static String category(List<CodeableConcept> categories) {
        return categories.stream()
                .flatMap(c -> c.getCoding().stream())
                .map(c -> c.getCode())
                .filter(c -> c != null && !c.isBlank())
                .findFirst().orElse(null);
    }

    private static String extension(CommunicationRequest cr, String url) {
        Extension ext = cr.getExtensionByUrl(url);
        if (ext == null || !(ext.getValue() instanceof PrimitiveType<?> value) || value.getValueAsString() == null) {
            return null;
        }
        return value.getValueAsString();
    }
}
