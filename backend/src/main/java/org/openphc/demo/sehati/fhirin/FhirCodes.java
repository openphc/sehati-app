package org.openphc.demo.sehati.fhirin;

/** The systems and extension URLs of a CCE delivery (journey event contract, "Sehati receives"). */
public final class FhirCodes {

    public static final String DELIVERY_ID_HEADER = "x-cce-intelligence-delivery-id";
    public static final String DELIVERY_ID_SYSTEM = "http://openphc.org/fhir/intelligence-delivery-id";
    public static final String PATIENT_UPID_SYSTEM = "http://openphc.org/fhir/patient-upid";

    private static final String EXT = "http://openphc.org/fhir/StructureDefinition/";
    public static final String EXT_SEVERITY = EXT + "cce-severity";
    public static final String EXT_ACTION_ID = EXT + "cce-intelligence-action-id";
    public static final String EXT_STEP_ID = EXT + "cce-protocol-step-id";
    public static final String EXT_SLA_STATUS = EXT + "cce-sla-status";

    private FhirCodes() {
    }
}
