package org.openphc.demo.sehati;

/** CommunicationRequests in the shape the sehati receiver adaptor delivers (cce-mock-target requests.jsonl). */
public final class Deliveries {

    private Deliveries() {
    }

    public static String communicationRequest(String deliveryId, String nid, String actionId, String text) {
        return communicationRequest(deliveryId, nid, actionId, text, null);
    }

    /**
     * With {@code referralId}: {@code about} names the PlanDefinition (identifier only) and the referral that completed
     * the step ({@code ServiceRequest/<id>}), as CCE sends it.
     */
    public static String communicationRequest(String deliveryId, String nid, String actionId, String text, String referralId) {
        String about = referralId == null ? "" : """
                "about":[{"type":"PlanDefinition","identifier":{"system":"http://openphc.org/fhir/protocol-canonical","value":"http://openphc.org/PlanDefinition/saudi-diabetes-journey|1.0.0"}},
                         {"reference":"ServiceRequest/%s"}],
                """.formatted(referralId);
        String patient = nid == null ? "" : """
                "subject":{"type":"Patient","identifier":{"system":"http://openphc.org/fhir/patient-upid","value":"%s"}},
                "recipient":[{"type":"Patient","identifier":{"system":"http://openphc.org/fhir/patient-upid","value":"%s"}}],
                """.formatted(nid, nid);
        String identifier = deliveryId == null ? "" : """
                "identifier":[{"system":"http://openphc.org/fhir/intelligence-delivery-id","value":"%s"}],
                """.formatted(deliveryId);
        return """
                {"resourceType":"CommunicationRequest","status":"active","priority":"urgent",
                %s
                "category":[{"coding":[{"system":"http://terminology.hl7.org/CodeSystem/communication-category","code":"reminder","display":"Reminder"}]}],
                %s
                %s
                "payload":[{"contentString":"%s"}],
                "authoredOn":"2026-11-11T17:40:06.427Z",
                "extension":[
                  {"url":"http://openphc.org/fhir/StructureDefinition/cce-severity","valueCode":"high"},
                  {"url":"http://openphc.org/fhir/StructureDefinition/cce-step-status","valueCode":"not-started"},
                  {"url":"http://openphc.org/fhir/StructureDefinition/cce-sla-status","valueCode":"overdue"},
                  {"url":"http://openphc.org/fhir/StructureDefinition/cce-protocol-step-id","valueString":"check-in"},
                  {"url":"http://openphc.org/fhir/StructureDefinition/cce-intelligence-action-id","valueString":"%s"},
                  {"url":"http://openphc.org/fhir/StructureDefinition/cce-destination","valueString":"PATIENT_APP"}]}
                """.formatted(identifier, patient, about, text, actionId);
    }
}
