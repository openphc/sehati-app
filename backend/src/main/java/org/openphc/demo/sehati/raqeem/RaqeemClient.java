package org.openphc.demo.sehati.raqeem;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.LenientErrorHandler;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.ContactPoint;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.PrimitiveType;
import org.hl7.fhir.r4.model.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Raqeem's FHIR API as Sehati uses it: find a patient by UPID (by default {@code GET /Patient?identifier=}, which both
 * the real Raqeem and the local stand-in serve) or every patient on a mobile number ({@code GET /Patient?phone=}),
 * list the facilities ({@code GET /Location}), book the referral visit ({@code POST /Appointment}) and read back what
 * was booked ({@code GET /Appointment?based-on=}). Paths, headers and the UPID identifier type come from
 * {@link RaqeemProperties}.
 */
public class RaqeemClient {

    private static final Logger log = LoggerFactory.getLogger(RaqeemClient.class);
    static final String FHIR_JSON = "application/fhir+json";
    private static final MediaType[] ACCEPT = {MediaType.parseMediaType(FHIR_JSON), MediaType.APPLICATION_JSON};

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

    /** The answer to a lookup by UPID: found, not known to Raqeem (or no longer shared), or Raqeem could not answer. */
    public sealed interface Lookup permits Found, NotFound, Unavailable {
    }

    /** The answer to a lookup by mobile number: the patients on it, nobody, or Raqeem could not answer. */
    public sealed interface PhoneLookup permits Matches, NotFound, Unavailable {
    }

    public record Found(RaqeemPatient patient) implements Lookup {
    }

    /** Every patient on the number, in Raqeem's order (never empty: nobody is {@link NotFound}). */
    public record Matches(List<RaqeemPatient> patients) implements PhoneLookup {
    }

    public record NotFound() implements Lookup, PhoneLookup {
    }

    public record Unavailable(String reason) implements Lookup, PhoneLookup {
    }

    /** Raqeem answered something Sehati cannot use, or nothing at all. */
    public static class RaqeemUnavailableException extends RuntimeException {
        public RaqeemUnavailableException(String message) { super(message); }
    }

    public Lookup patient(String upid) {
        try {
            List<Patient> found = patients(patientCall.pathOrDefault(), Map.of("upid", upid));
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
        } catch (RaqeemUnavailableException e) {
            return new Unavailable(e.getMessage());
        } catch (RuntimeException e) {
            log.atWarn().addKeyValue("error", e.getMessage()).log("Raqeem patient lookup failed");
            return new Unavailable("Raqeem could not be reached");
        }
    }

    /**
     * Every patient whose mobile is {@code digits} (Raqeem compares the last 9 digits). A patient without a UPID
     * identifier is known by its {@code Patient.id}, which is the UPID on Raqeem; one with neither is left out.
     */
    public PhoneLookup patientsByPhone(String digits) {
        try {
            Map<String, RaqeemPatient> byUpid = new LinkedHashMap<>();
            for (Patient p : patients(patientCall.phonePathOrDefault(), Map.of("phone", digits))) {
                String id = p.getIdElement().getIdPart();
                RaqeemPatient r = toPatient(p, id, patientCall.upidTypeOrDefault());
                if (r.upid() != null && !r.upid().isBlank()) {
                    byUpid.putIfAbsent(r.upid(), r);
                }
            }
            return byUpid.isEmpty() ? new NotFound() : new Matches(List.copyOf(byUpid.values()));
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                return new NotFound();
            }
            log.atWarn().addKeyValue("status", e.getStatusCode().value()).log("Raqeem phone lookup refused");
            return new Unavailable("Raqeem answered " + e.getStatusCode().value());
        } catch (RaqeemUnavailableException e) {
            return new Unavailable(e.getMessage());
        } catch (RuntimeException e) {
            log.atWarn().addKeyValue("error", e.getMessage()).log("Raqeem phone lookup failed");
            return new Unavailable("Raqeem could not be reached");
        }
    }

    /** A search (Bundle) or a read (the Patient itself); an empty answer is nobody. */
    private List<Patient> patients(String path, Map<String, String> vars) {
        IBaseResource resource = get(path, vars);
        if (resource == null) {
            return List.of();
        }
        if (resource instanceof Patient one) {
            return List.of(one);
        }
        return entries(resource, Patient.class, "patient lookup");
    }

    private IBaseResource get(String path, Map<String, String> vars) {
        String body = rest.get().uri(path, vars).accept(ACCEPT).retrieve().body(String.class);
        return body == null || body.isBlank() ? null : parse(body);
    }

    private IBaseResource parse(String body) {
        return fhir.newJsonParser().setParserErrorHandler(new LenientErrorHandler(false)).parseResource(body);
    }

    private static <T extends IBaseResource> List<T> entries(IBaseResource resource, Class<T> type, String what) {
        if (!(resource instanceof Bundle bundle)) {
            log.atWarn().addKeyValue("resourceType", resource.fhirType()).log("Raqeem " + what + ": not a Bundle");
            throw new RaqeemUnavailableException("Raqeem answered a " + resource.fhirType());
        }
        return bundle.getEntry().stream().map(Bundle.BundleEntryComponent::getResource)
                .filter(type::isInstance).map(type::cast).toList();
    }

    /** A health facility: {@code id} is what an Appointment names ({@code Location/<id>}), {@code name} is shown. */
    public record Facility(String id, String name) {
    }

    /** The facilities; throws {@link RaqeemUnavailableException} when Raqeem cannot answer. */
    public List<Facility> facilities() {
        try {
            IBaseResource resource = get(bookingCall.facilitiesPathOrDefault(), Map.of());
            if (resource == null) {
                return List.of();
            }
            return entries(resource, Location.class, "facility list").stream()
                    .filter(l -> l.getIdElement().hasIdPart())
                    .map(l -> new Facility(l.getIdElement().getIdPart(),
                            l.hasName() ? l.getName() : l.getIdElement().getIdPart()))
                    .toList();
        } catch (RaqeemUnavailableException e) {
            throw e;
        } catch (RestClientResponseException e) {
            log.atWarn().addKeyValue("status", e.getStatusCode().value()).log("Raqeem facility list refused");
            throw new RaqeemUnavailableException("Raqeem answered " + e.getStatusCode().value());
        } catch (RuntimeException e) {
            log.atWarn().addKeyValue("error", e.getMessage()).log("Raqeem facility list failed");
            throw new RaqeemUnavailableException("Raqeem could not be reached");
        }
    }

    /**
     * What Raqeem answered a booking: its HTTP status (0: no answer) and the {@code diagnostics} of its
     * OperationOutcome (else the start of the body, or why there was no answer).
     */
    public record Sent(int status, String diagnostics) {
        public boolean accepted() {
            return status >= 200 && status < 300;
        }
    }

    /**
     * POSTs the Appointment. {@code sourceEventId} makes a resend a read of the earlier outcome on Raqeem's side (never
     * applied twice); {@code correlationId} ties it to the CCE delivery it answers.
     */
    public Sent book(Appointment booking, String sourceEventId, String correlationId) {
        String json = fhir.newJsonParser().encodeResourceToString(booking);
        try {
            ResponseEntity<String> answer = rest.post()
                    .uri(bookingCall.pathOrDefault())
                    .header(HttpHeaders.CONTENT_TYPE, FHIR_JSON)
                    .accept(ACCEPT)
                    .headers(h -> {
                        addIfNamed(h, bookingCall.sourceEventHeader(), sourceEventId);
                        addIfNamed(h, bookingCall.correlationHeader(), correlationId);
                    })
                    .body(json)
                    .retrieve()
                    .toEntity(String.class);
            return new Sent(answer.getStatusCode().value(), diagnostics(answer.getBody()));
        } catch (RestClientResponseException e) {
            return new Sent(e.getStatusCode().value(), diagnostics(e.getResponseBodyAsString()));
        } catch (RuntimeException e) {
            return new Sent(0, "Raqeem could not be reached: " + e.getMessage());
        }
    }

    /** The OperationOutcome's diagnostics (all issues, joined); not an OperationOutcome: the body, cut at 500. */
    String diagnostics(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            if (parse(body) instanceof OperationOutcome oo) {
                String text = oo.getIssue().stream()
                        .map(i -> i.hasDiagnostics() ? i.getDiagnostics() : i.getDetails().getText())
                        .filter(s -> s != null && !s.isBlank())
                        .collect(Collectors.joining("; "));
                if (!text.isBlank()) {
                    return cut(text);
                }
            }
        } catch (RuntimeException e) {
            // not FHIR: keep the raw text
        }
        return cut(body);
    }

    private static String cut(String s) {
        return s.length() > 500 ? s.substring(0, 500) : s;
    }

    /** What Raqeem booked for a referral (times in UTC; displays as Raqeem sends them). */
    public record RaqeemAppointment(String id, String status, Instant start, Instant end, String practitioner,
                                    String locationId, String location) {
    }

    /**
     * The appointment booked for the referral, if Raqeem has one yet (after a 202 it may not). Several (an old one was
     * cancelled): a live one first, then the latest. Raqeem not answering is empty too: the read-back is retried later.
     */
    public Optional<RaqeemAppointment> appointment(String referralId) {
        try {
            IBaseResource resource = get(bookingCall.appointmentsPathOrDefault(), Map.of("referral", referralId));
            if (resource == null) {
                return Optional.empty();
            }
            List<Appointment> found = new ArrayList<>(entries(resource, Appointment.class, "appointment read-back"));
            found.sort(Comparator.comparing((Appointment a) -> a.getStatus() == Appointment.AppointmentStatus.CANCELLED
                            || a.getStatus() == Appointment.AppointmentStatus.NOSHOW)
                    .thenComparing(a -> a.hasStart() ? a.getStart() : new java.util.Date(0), Comparator.reverseOrder()));
            return found.stream().findFirst().map(RaqeemClient::toAppointment);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() != 404) {
                log.atWarn().addKeyValue("status", e.getStatusCode().value()).addKeyValue("referralId", referralId)
                        .log("Raqeem appointment read-back refused");
            }
            return Optional.empty();
        } catch (RuntimeException e) {
            log.atWarn().addKeyValue("error", e.getMessage()).addKeyValue("referralId", referralId)
                    .log("Raqeem appointment read-back failed");
            return Optional.empty();
        }
    }

    static RaqeemAppointment toAppointment(Appointment a) {
        String practitioner = null;
        String locationId = null;
        String location = null;
        for (Appointment.AppointmentParticipantComponent p : a.getParticipant()) {
            Reference actor = p.getActor();
            String type = actor.getReferenceElement().getResourceType();
            if (type == null && actor.hasType()) {
                type = actor.getType();
            }
            if ("Practitioner".equals(type) && practitioner == null) {
                practitioner = actor.hasDisplay() ? actor.getDisplay() : null;
            } else if ("Location".equals(type) && locationId == null) {
                locationId = actor.getReferenceElement().getIdPart();
                location = actor.hasDisplay() ? actor.getDisplay() : locationId;
            }
        }
        return new RaqeemAppointment(a.getIdElement().getIdPart(),
                a.hasStatus() ? a.getStatus().toCode() : null,
                a.hasStart() ? a.getStart().toInstant() : null,
                a.hasEnd() ? a.getEnd().toInstant() : null,
                practitioner, locationId, location);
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
