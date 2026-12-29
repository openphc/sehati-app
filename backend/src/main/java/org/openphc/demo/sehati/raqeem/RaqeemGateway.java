package org.openphc.demo.sehati.raqeem;

import org.hl7.fhir.r4.model.Appointment;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Facility;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Lookup;
import org.openphc.demo.sehati.raqeem.RaqeemClient.PhoneLookup;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemAppointment;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Sent;

import java.util.List;
import java.util.Optional;

/**
 * Sehati's way to Raqeem: the client when Raqeem is configured, else nothing (lookups answer null, bookings are not
 * sent, there are no facilities or appointments to read). A separate bean so the tests can stand in for Raqeem.
 */
public class RaqeemGateway {

    private final RaqeemClient client;
    private final RaqeemProperties props;

    public RaqeemGateway(RaqeemClient client, RaqeemProperties props) {
        this.client = client;
        this.props = props;
    }

    public boolean configured() {
        return client != null;
    }

    /** The patient as Raqeem holds it, or null when no Raqeem is configured. */
    public Lookup patient(String upid) {
        return client == null ? null : client.patient(upid);
    }

    /** Every patient on the mobile number (digits only), or null when no Raqeem is configured. */
    public PhoneLookup patientsByPhone(String digits) {
        return client == null ? null : client.patientsByPhone(digits);
    }

    /** Bookings are sent only when Raqeem is configured and booking is switched on. */
    public boolean bookingEnabled() {
        return client != null && props.booking().enabled();
    }

    public Sent book(Appointment booking, String sourceEventId, String correlationId) {
        if (!bookingEnabled()) {
            throw new IllegalStateException("Booking to Raqeem is switched off");
        }
        return client.book(booking, sourceEventId, correlationId);
    }

    /** Raqeem's facilities; none without a Raqeem. Throws {@link RaqeemClient.RaqeemUnavailableException}. */
    public List<Facility> facilities() {
        return client == null ? List.of() : client.facilities();
    }

    /** What Raqeem booked for the referral, if anything yet. */
    public Optional<RaqeemAppointment> appointment(String referralId) {
        return client == null ? Optional.empty() : client.appointment(referralId);
    }

    public RaqeemProperties.Booking booking() {
        return props.booking();
    }
}
