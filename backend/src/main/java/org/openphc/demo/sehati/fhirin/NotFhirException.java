package org.openphc.demo.sehati.fhirin;

/** The body is not FHIR R4 JSON: the only delivery Sehati refuses (400), so the adaptor does not retry it. */
public class NotFhirException extends RuntimeException {
    public NotFhirException(String message, Throwable cause) {
        super(message, cause);
    }
}
