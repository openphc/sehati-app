package org.openphc.demo.sehati.raqeem;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Raqeem, the PHC system and the source of truth for patients: Sehati reads patients from its FHIR API and sends
 * appointment bookings to it. Everything about the calls is configuration (paths, headers, time zone), so a change
 * on Raqeem's side needs no Sehati release unless the FHIR shapes themselves change.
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
     * @param path       the lookup, relative to the base URL, with {@code {upid}} where the UPID goes. A search
     *                   ({@code /Patient?identifier={upid}}, answered with a Bundle) or a read ({@code /Patient/{upid}},
     *                   answered with a Patient) both work
     * @param phonePath  the sign-in by mobile number, with {@code {phone}} where the number goes (digits only).
     *                   Answered with a Bundle of every patient on that number (a family may share one)
     * @param upidType   the identifier type code that marks Raqeem's UPID identifier
     */
    public record Patient(@DefaultValue(Patient.DEFAULT_PATH) String path,
                          @DefaultValue(Patient.DEFAULT_PHONE_PATH) String phonePath,
                          @DefaultValue(Patient.DEFAULT_UPID_TYPE) String upidType) {

        public static final String DEFAULT_PATH = "/Patient?identifier={upid}";
        public static final String DEFAULT_PHONE_PATH = "/Patient?phone={phone}";
        public static final String DEFAULT_UPID_TYPE = "UPID";

        public static Patient defaults() {
            return new Patient(DEFAULT_PATH, DEFAULT_PHONE_PATH, DEFAULT_UPID_TYPE);
        }

        public String pathOrDefault() {
            return path == null || path.isBlank() ? DEFAULT_PATH : path.strip();
        }

        public String phonePathOrDefault() {
            return phonePath == null || phonePath.isBlank() ? DEFAULT_PHONE_PATH : phonePath.strip();
        }

        public String upidTypeOrDefault() {
            return upidType == null || upidType.isBlank() ? DEFAULT_UPID_TYPE : upidType.strip();
        }
    }

    /**
     * Booking the referral visit: a FHIR Appointment POSTed to Raqeem, which books the earliest free slot on the day
     * asked for at the facility asked for.
     *
     * @param enabled            send bookings to Raqeem; off: a booking is kept in Sehati as NOT_SENT and sent on a
     *                           retry once this is on
     * @param actionIds          the CCE action ids of the notices that get the button (the referral notice)
     * @param path               where the Appointment is POSTed, relative to the base URL
     * @param sourceEventHeader  header carrying the booking's event id (a resend is the same event); blank: not sent
     * @param correlationHeader  header carrying the CCE delivery id of the notice; blank: not sent
     * @param zone               the site's time zone: the booking window (tomorrow to 14 days ahead) and how the
     *                           booked time is shown
     * @param time               the time of day put on the requested day, sent as {@code <day>T<time>:00Z} in
     *                           {@code requestedPeriod.start} as in Raqeem's examples; Raqeem books the earliest free
     *                           slot that day whatever it is
     * @param facilitiesPath     the facility list ({@code Location} search), relative to the base URL
     * @param appointmentsPath   the read-back of what was booked, with {@code {referral}} where the referral id goes
     */
    public record Booking(@DefaultValue("false") boolean enabled,
                          @DefaultValue("phc-referral-sehati") List<String> actionIds,
                          @DefaultValue(Booking.DEFAULT_PATH) String path,
                          @DefaultValue(Booking.DEFAULT_SOURCE_EVENT_HEADER) String sourceEventHeader,
                          @DefaultValue(Booking.DEFAULT_CORRELATION_HEADER) String correlationHeader,
                          @DefaultValue(Booking.DEFAULT_ZONE) String zone,
                          @DefaultValue(Booking.DEFAULT_TIME) String time,
                          @DefaultValue(Booking.DEFAULT_FACILITIES_PATH) String facilitiesPath,
                          @DefaultValue(Booking.DEFAULT_APPOINTMENTS_PATH) String appointmentsPath) {

        public static final String DEFAULT_PATH = "/Appointment";
        public static final String DEFAULT_SOURCE_EVENT_HEADER = "X-Source-Event-Id";
        public static final String DEFAULT_CORRELATION_HEADER = "X-Correlation-Id";
        /** IST for now (the Raqeem dev site runs on it); Saudi sites will be Asia/Riyadh. */
        public static final String DEFAULT_ZONE = "Asia/Kolkata";
        public static final String DEFAULT_TIME = "10:30";
        public static final String DEFAULT_FACILITIES_PATH = "/Location?_count=50";
        public static final String DEFAULT_APPOINTMENTS_PATH = "/Appointment?based-on=ServiceRequest/{referral}";

        /** The defaults for everything but whether booking is on and the bookable actions. */
        public static Booking defaults(boolean enabled, List<String> actionIds) {
            return new Booking(enabled, actionIds, DEFAULT_PATH, DEFAULT_SOURCE_EVENT_HEADER, DEFAULT_CORRELATION_HEADER,
                    DEFAULT_ZONE, DEFAULT_TIME, DEFAULT_FACILITIES_PATH, DEFAULT_APPOINTMENTS_PATH);
        }

        public boolean bookable(String actionId) {
            return actionId != null && actionIds != null && actionIds.contains(actionId);
        }

        public String pathOrDefault() {
            return orDefault(path, DEFAULT_PATH);
        }

        public String facilitiesPathOrDefault() {
            return orDefault(facilitiesPath, DEFAULT_FACILITIES_PATH);
        }

        public String appointmentsPathOrDefault() {
            return orDefault(appointmentsPath, DEFAULT_APPOINTMENTS_PATH);
        }

        public ZoneId zoneId() {
            return ZoneId.of(orDefault(zone, DEFAULT_ZONE));
        }

        public LocalTime localTime() {
            return LocalTime.parse(orDefault(time, DEFAULT_TIME));
        }

        private static String orDefault(String value, String fallback) {
            return value == null || value.isBlank() ? fallback : value.strip();
        }
    }
}
