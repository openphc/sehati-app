package org.openphc.demo.sehati.raqeem;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Raqeem, the PHC system and the source of truth for patients: Sehati reads patients from its FHIR API and sends
 * appointment bookings to it. Everything about the two calls is configuration (paths, headers, coded values), so a
 * change on Raqeem's side needs no Sehati release unless the FHIR shapes themselves change.
 *
 * @param baseUrl      Raqeem's FHIR base, e.g. {@code https://raqeem.example/fhir}; blank: no Raqeem, sign-in uses
 *                     Sehati's own registry only
 * @param apiKey       with {@code apiSecret}: {@code token <key>:<secret>} (a Frappe API key)
 * @param apiSecret    see {@code apiKey}
 * @param bearerToken  used when no API key is set: {@code Bearer <token>}
 * @param authHeader   the header carrying the credentials (default {@code Authorization})
 * @param timeout      connect and read timeout of every call
 * @param patient      the patient lookup at sign-in
 * @param booking      the "Book appointment" button of referral notices
 */
@ConfigurationProperties(prefix = "sehati.raqeem")
public record RaqeemProperties(String baseUrl, String apiKey, String apiSecret, String bearerToken,
                               @DefaultValue("Authorization") String authHeader,
                               @DefaultValue("10s") Duration timeout,
                               @DefaultValue Patient patient,
                               @DefaultValue Booking booking) {

    public static final String DEFAULT_AUTH_HEADER = "Authorization";

    public boolean configured() {
        return baseUrl != null && !baseUrl.isBlank();
    }

    /** The header carrying the credentials. */
    public String authHeaderName() {
        return authHeader == null || authHeader.isBlank() ? DEFAULT_AUTH_HEADER : authHeader.strip();
    }

    /** The credentials header value, or null for none. */
    public String authorization() {
        if (apiKey != null && !apiKey.isBlank()) {
            return "token " + apiKey.strip() + ":" + (apiSecret == null ? "" : apiSecret.strip());
        }
        if (bearerToken != null && !bearerToken.isBlank()) {
            return "Bearer " + bearerToken.strip();
        }
        return null;
    }

    /**
     * @param path      the lookup, relative to the base URL, with {@code {upid}} where the UPID goes. A search
     *                  ({@code /Patient?identifier={upid}}, answered with a Bundle) or a read ({@code /Patient/{upid}},
     *                  answered with a Patient) both work
     * @param upidType  the identifier type code that marks Raqeem's UPID identifier (also used on bookings)
     */
    public record Patient(@DefaultValue(Patient.DEFAULT_PATH) String path,
                          @DefaultValue(Patient.DEFAULT_UPID_TYPE) String upidType) {

        public static final String DEFAULT_PATH = "/Patient?identifier={upid}";
        public static final String DEFAULT_UPID_TYPE = "UPID";

        public static Patient defaults() {
            return new Patient(DEFAULT_PATH, DEFAULT_UPID_TYPE);
        }

        public String pathOrDefault() {
            return path == null || path.isBlank() ? DEFAULT_PATH : path.strip();
        }

        public String upidTypeOrDefault() {
            return upidType == null || upidType.isBlank() ? DEFAULT_UPID_TYPE : upidType.strip();
        }
    }

    /**
     * @param enabled            send bookings to Raqeem; off: a booking is kept in Sehati as NOT_SENT and sent on a
     *                           retry once this is on
     * @param actionIds          the CCE action ids of the notices that get the button (the referral notice)
     * @param performer          Raqeem's code for the PHC the booking is for ({@code performer.identifier.value});
     *                           blank: none
     * @param requester          {@code requester.display} of the booking
     * @param path               where the booking is POSTed, relative to the base URL
     * @param sourceEventHeader  header carrying the booking's event id (a resend is the same event); blank: not sent
     * @param correlationHeader  header carrying the CCE delivery id of the notice; blank: not sent
     * @param category           the booking's {@code category}, as {@code system|code|display}
     * @param reason             {@code reasonCode.text}; blank: none
     */
    public record Booking(@DefaultValue("false") boolean enabled,
                          @DefaultValue("phc-referral-sehati") List<String> actionIds,
                          String performer,
                          @DefaultValue("Patient via Sehati") String requester,
                          @DefaultValue(Booking.DEFAULT_PATH) String path,
                          @DefaultValue(Booking.DEFAULT_SOURCE_EVENT_HEADER) String sourceEventHeader,
                          @DefaultValue(Booking.DEFAULT_CORRELATION_HEADER) String correlationHeader,
                          @DefaultValue(Booking.DEFAULT_CATEGORY) String category,
                          @DefaultValue(Booking.DEFAULT_REASON) String reason) {

        public static final String DEFAULT_PATH = "/ServiceRequest";
        public static final String DEFAULT_SOURCE_EVENT_HEADER = "X-Source-Event-Id";
        public static final String DEFAULT_CORRELATION_HEADER = "X-Correlation-Id";
        public static final String DEFAULT_CATEGORY = "http://snomed.info/sct|3457005|Patient referral";
        public static final String DEFAULT_REASON = "Appointment booked by the patient in Sehati";

        /** The defaults for everything but the four everyday settings. */
        public static Booking defaults(boolean enabled, List<String> actionIds, String performer, String requester) {
            return new Booking(enabled, actionIds, performer, requester, DEFAULT_PATH, DEFAULT_SOURCE_EVENT_HEADER,
                    DEFAULT_CORRELATION_HEADER, DEFAULT_CATEGORY, DEFAULT_REASON);
        }

        public boolean bookable(String actionId) {
            return actionId != null && actionIds != null && actionIds.contains(actionId);
        }

        public String pathOrDefault() {
            return path == null || path.isBlank() ? DEFAULT_PATH : path.strip();
        }

        /** {@code category} split into system, code and display (missing parts are null). */
        public String[] categoryParts() {
            String c = category == null || category.isBlank() ? DEFAULT_CATEGORY : category.strip();
            String[] parts = c.split("\\|", -1);
            return new String[] {part(parts, 0), part(parts, 1), part(parts, 2)};
        }

        private static String part(String[] parts, int i) {
            return i < parts.length && !parts[i].isBlank() ? parts[i].strip() : null;
        }
    }
}
