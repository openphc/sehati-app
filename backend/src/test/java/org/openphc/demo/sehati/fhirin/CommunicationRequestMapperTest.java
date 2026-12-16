package org.openphc.demo.sehati.fhirin;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.CommunicationRequest;
import org.junit.jupiter.api.Test;
import org.openphc.demo.sehati.domain.Notice;
import org.openphc.demo.sehati.domain.NoticeTitles;

import static org.assertj.core.api.Assertions.assertThat;

/** The real delivery shape (cce-mock-target requests.jsonl, Stage 3 upward-referral-sehati). */
class CommunicationRequestMapperTest {

    static final FhirContext FHIR = FhirContext.forR4();
    final CommunicationRequestMapper mapper = new CommunicationRequestMapper();

    static final String REAL = """
            {"resourceType":"CommunicationRequest","status":"active","priority":"urgent","identifier":[{"system":"http://openphc.org/fhir/intelligence-delivery-id","value":"360aa469-64ed-4569-ba6f-46c9a7d25ecf"}],"category":[{"coding":[{"system":"http://terminology.hl7.org/CodeSystem/communication-category","code":"notification","display":"Notification"}]}],"subject":{"type":"Patient","identifier":{"system":"http://openphc.org/fhir/patient-upid","value":"NID-SA-E2E-12"}},"about":[{"type":"PlanDefinition","identifier":{"system":"http://openphc.org/fhir/protocol-canonical","value":"http://openphc.org/PlanDefinition/saudi-diabetes-cluster-hospital|1.0.0"}}],"payload":[{"contentString":"Sehati: hospital appointment"}],"reasonCode":[{"coding":[{"system":"http://openphc.org/fhir/CodeSystem/cce-trigger-reason","code":"completion","display":"Completion"}]}],"recipient":[{"type":"Patient","identifier":{"system":"http://openphc.org/fhir/patient-upid","value":"NID-SA-E2E-12"}}],"authoredOn":"2026-11-11T17:30:04.749Z","extension":[{"url":"http://openphc.org/fhir/StructureDefinition/cce-severity","valueCode":"medium"},{"url":"http://openphc.org/fhir/StructureDefinition/cce-intelligence-event-id","valueId":"dd693bc0-6e82-4db8-8444-bef7572f521f"},{"url":"http://openphc.org/fhir/StructureDefinition/cce-step-status","valueCode":"completed"},{"url":"http://openphc.org/fhir/StructureDefinition/cce-protocol-step-id","valueString":"upward-referral"},{"url":"http://openphc.org/fhir/StructureDefinition/cce-intelligence-action-id","valueString":"upward-referral-sehati"},{"url":"http://openphc.org/fhir/StructureDefinition/cce-destination","valueString":"PATIENT_APP"}]}""";

    @Test
    void readsTheRealDelivery() {
        CommunicationRequest cr = FHIR.newJsonParser().parseResource(CommunicationRequest.class, REAL);
        assertThat(mapper.nationalId(cr)).contains("NID-SA-E2E-12");
        Notice n = mapper.notice(cr, "NID-SA-E2E-12");
        assertThat(n.title()).isEqualTo("Your hospital appointment");
        assertThat(n.body()).isEqualTo("Sehati: hospital appointment");
        assertThat(n.category()).isEqualTo("notification");
        assertThat(n.severity()).isEqualTo("medium");
        assertThat(n.priority()).isEqualTo("urgent");
        assertThat(n.actionId()).isEqualTo("upward-referral-sehati");
        assertThat(n.stepId()).isEqualTo("upward-referral");
        assertThat(n.slaStatus()).isNull();
        assertThat(n.authoredOn()).hasToString("2026-11-11T17:30:04.749Z");
    }

    @Test
    void recipientWinsOverSubject_otherSystemsIgnored() {
        CommunicationRequest cr = new CommunicationRequest();
        cr.getSubject().getIdentifier().setSystem("http://openphc.org/fhir/patient-upid").setValue("FROM-SUBJECT");
        cr.addRecipient().getIdentifier().setSystem("http://example.org/other").setValue("OTHER");
        assertThat(mapper.nationalId(cr)).contains("FROM-SUBJECT");
        cr.addRecipient().getIdentifier().setSystem("http://openphc.org/fhir/patient-upid").setValue("FROM-RECIPIENT");
        assertThat(mapper.nationalId(cr)).contains("FROM-RECIPIENT");
        assertThat(mapper.nationalId(new CommunicationRequest())).isEmpty();
    }

    @Test
    void everyKnownActionHasAFriendlyTitle_unknownFallsBackToTheText() {
        for (String action : new String[] {
                // Stage 3
                "upward-referral-sehati", "check-in-overdue-sehati", "lab-result-sehati", "medication-dispensed-sehati",
                "downward-referral-sehati",
                // journey event contract
                "phc-referral-sehati", "phc-lab-result-sehati", "phc-dispensed-sehati", "phc-follow-up-sehati",
                "phc-checkin-overdue-sehati", "phc-follow-up-overdue-sehati"}) {
            assertThat(NoticeTitles.title(action, "text")).as(action).isNotEqualTo("text").isNotBlank();
        }
        assertThat(NoticeTitles.title("something-new", " Payload text ")).isEqualTo("Payload text");
        assertThat(NoticeTitles.title(null, null)).isEqualTo("New notice from your care team");
        assertThat(NoticeTitles.title(null, "x".repeat(300))).hasSize(200);
    }
}
