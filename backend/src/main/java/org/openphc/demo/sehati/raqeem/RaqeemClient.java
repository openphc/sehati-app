package org.openphc.demo.sehati.raqeem;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.LenientErrorHandler;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.ContactPoint;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.PrimitiveType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Raqeem's FHIR API as Sehati uses it: read a patient by UPID (by default {@code GET /Patient?identifier=}, which both
 * the real Raqeem and the local stand-in serve) and send an appointment booking (by default
 * {@code POST /ServiceRequest}). Paths, headers and the UPID identifier type come from {@link RaqeemProperties}.
 */
public class RaqeemClient {

    private static final Logger log = LoggerFactory.getLogger(RaqeemClient.class);
    static final String FHIR_JSON = "application/fhir+json";

    private final RestClient rest;
    private final FhirContext fhir;
    private final RaqeemProperties.Patient patientCall;
    private final RaqeemProperties.Booking bookingCall;

    /** {@code rest} carries the base URL, the credentials header and the timeouts (see {@link RaqeemConfig}). */
    public RaqeemClient(RestClient rest, FhirContext fhir, RaqeemProperties props) {
        this.rest = rest;
        this.fhir = fhir;
        this.patientCall = props.patient() == null ? RaqeemProperties.Patient.defaults() : props.patient();
        this.bookingCall = props.booking();
    }

    /** A patient as Raqeem holds it. {@code upid} is Raqeem's UPID identifier, else the id Sehati asked for. */
    public record RaqeemPatient(String upid, String givenName, String familyName, String gender, LocalDate birthDate,
                                String phone) {
    }

    /** The answer to a lookup: found, not known to Raqeem (or no longer shared), or Raqeem could not answer. */
    public sealed interface Lookup permits Found, NotFound, Unavailable {
    }

    public record Found(RaqeemPatient patient) implements Lookup {
    }

    public record NotFound() implements Lookup {
    }

    public record Unavailable(String reason) implements Lookup {
    }

    public Lookup patient(String upid) {
        try {
            String body = rest.get()
                    .uri(patientCall.pathOrDefault(), Map.of("upid", upid))
                    .accept(org.springframework.http.MediaType.parseMediaType(FHIR_JSON),
                            org.springframework.http.MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
            if (body == null || body.isBlank()) {
                return new NotFound();
            }
            // A search answers a Bundle; a read (a path like /Patient/{upid}) answers the Patient itself.
            IBaseResource resource = fhir.newJsonParser().setParserErrorHandler(new LenientErrorHandler(false))
                    .parseResource(body);
            List<Patient> found;
            if (resource instanceof Bundle bundle) {
                found = bundle.getEntry().stream()
                        .map(Bundle.BundleEntryComponent::getResource)
                        .filter(Patient.class::isInstance).map(Patient.class::cast)
                        .toList();
            } else if (resource instanceof Patient one) {
                found = List.of(one);
            } else {
                log.atWarn().addKeyValue("resourceType", resource.fhirType()).log("Raqeem patient lookup: not a Bundle or Patient");
                return new Unavailable("Raqeem answered a " + resource.fhirType());
            }
            if (found.isEmpty()) {
                return new NotFound();
            }
            Patient p = found.stream().filter(x -> hasIdentifier(x, upid)).findFirst().orElse(found.getFirst());
            return new Found(toPatient(p, upid, patientCall.upidTypeOrDefault()));
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404 || e.getStatusCode().value() == 410) {
                return new NotFound();
            }
            log.atWarn().addKeyValue("status", e.getStatusCode().value()).log("Raqeem patient lookup refused");
            return new Unavailable("Raqeem answered " + e.getStatusCode().value());
        } catch (RuntimeException e) {
            log.atWarn().addKeyValue("error", e.getMessage()).log("Raqeem patient lookup failed");
            return new Unavailable("Raqeem could not be reached");
        }
    }

    /** What Raqeem answered a booking: its HTTP status (0: no answer) and, unless accepted, why not. */
    public record Sent(int status, String error) {
        public boolean accepted() {
            return status >= 200 && status < 300;
        }
    }

    /**
     * POSTs the booking. {@code sourceEventId} makes a resend a no-op on Raqeem's side; {@code correlationId} ties it to
     * the CCE delivery it answers.
     */
    public Sent book(org.hl7.fhir.r4.model.ServiceRequest booking, String sourceEventId, String correlationId) {
        String json = fhir.newJsonParser().encodeResourceToString(booking);
        try {
            HttpStatusCode status = rest.post()
                    .uri(bookingCall.pathOrDefault())
                    .header(HttpHeaders.CONTENT_TYPE, FHIR_JSON)
                    .headers(h -> {
                        addIfNamed(h, bookingCall.sourceEventHeader(), sourceEventId);
                        addIfNamed(h, bookingCall.correlationHeader(), correlationId);
                    })
                    .body(json)
                    .retrieve()
                    .toBodilessEntity()
                    .getStatusCode();
            return new Sent(status.value(), null);
        } catch (RestClientResponseException e) {
            String body = e.getResponseBodyAsString();
            return new Sent(e.getStatusCode().value(), body.length() > 500 ? body.substring(0, 500) : body);
        } catch (RuntimeException e) {
            return new Sent(0, "Raqeem could not be reached: " + e.getMessage());
        }
    }

    /** A configured header with a blank name is not sent. */
    private static void addIfNamed(HttpHeaders headers, String name, String value) {
        if (name != null && !name.isBlank() && value != null) {
            headers.set(name.strip(), value);
        }
    }

    private static boolean hasIdentifier(Patient p, String value) {
        return p.getIdentifier().stream().anyMatch(i -> value.equalsIgnoreCase(i.getValue()));
    }

    static RaqeemPatient toPatient(Patient p, String askedFor, String upidType) {
        String upid = p.getIdentifier().stream().filter(i -> isUpid(i, upidType)).map(Identifier::getValue)
                .filter(Objects::nonNull).findFirst().orElse(askedFor);
        HumanName name = p.getName().stream().findFirst().orElse(new HumanName());
        String given = name.getGiven().stream().map(PrimitiveType::getValue).filter(Objects::nonNull)
                .collect(Collectors.joining(" "));
        String family = name.getFamily();
        if (given.isBlank() && (family == null || family.isBlank()) && name.hasText()) {
            given = name.getText();   // only name.text, as the real Raqeem may send it
        }
        String phone = p.getTelecom().stream()
                .filter(t -> t.getSystem() == ContactPoint.ContactPointSystem.PHONE && t.hasValue())
                .map(ContactPoint::getValue).findFirst().orElse(null);
        LocalDate birthDate = birthDate(p);
        return new RaqeemPatient(upid, blankToNull(given), blankToNull(family),
                p.hasGender() ? p.getGender().toCode() : null, birthDate, phone);
    }

    /**
     * The UPID identifier: the configured type code (default UPID: the real Raqeem, no system) or a system ending in
     * /upid (the stand-in).
     */
    private static boolean isUpid(Identifier i, String upidType) {
        boolean byType = i.hasType() && i.getType().getCoding().stream().anyMatch(c -> upidType.equalsIgnoreCase(c.getCode()));
        boolean bySystem = i.hasSystem() && i.getSystem().toLowerCase(Locale.ROOT).endsWith("/upid");
        return byType || bySystem;
    }

    /** The birth date as sent (YYYY-MM-DD, no time zone); a partial date (year or year-month) is left out. */
    private static LocalDate birthDate(Patient p) {
        String value = p.hasBirthDateElement() ? p.getBirthDateElement().getValueAsString() : null;
        if (value == null || value.length() != 10) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
