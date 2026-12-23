package org.openphc.demo.sehati.raqeem;

import org.hl7.fhir.r4.model.ServiceRequest;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Lookup;
import org.openphc.demo.sehati.raqeem.RaqeemClient.Sent;

/**
 * Sehati's way to Raqeem: the client when Raqeem is configured, else nothing (lookups answer null, bookings are not
 * sent). A separate bean so the tests can stand in for Raqeem.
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

    /** Bookings are sent only when Raqeem is configured and booking is switched on. */
    public boolean bookingEnabled() {
        return client != null && props.booking().enabled();
    }

    public Sent book(ServiceRequest booking, String sourceEventId, String correlationId) {
        if (!bookingEnabled()) {
            throw new IllegalStateException("Booking to Raqeem is switched off");
        }
        return client.book(booking, sourceEventId, correlationId);
    }

    public RaqeemProperties.Booking booking() {
        return props.booking();
    }

    /** The identifier type code of Raqeem's UPID (default UPID). */
    public String upidType() {
        return props.patient() == null ? RaqeemProperties.Patient.DEFAULT_UPID_TYPE : props.patient().upidTypeOrDefault();
    }
}
