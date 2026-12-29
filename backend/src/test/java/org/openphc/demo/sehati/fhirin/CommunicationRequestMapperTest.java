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
        assertThat(n.title()).isEqualTo("Sehati: hospital appointment");   // the text CCE sends, whatever it says
        assertThat(n.body()).isEqualTo("Sehati: hospital appointment");
        assertThat(n.category()).isEqualTo("notification");
        assertThat(n.severity()).isEqualTo("medium");
        assertThat(n.priority()).isEqualTo("urgent");
        assertThat(n.actionId()).isEqualTo("upward-referral-sehati");
        assertThat(n.stepId()).isEqualTo("upward-referral");
        assertThat(n.slaStatus()).isNull();
        assertThat(n.authoredOn()).hasToString("2026-11-11T17:30:04.749Z");
        assertThat(n.referralId()).isNull();   // about names only the PlanDefinition (identifier only)
    }

    @Test
    void theReferralIsTheFirstAboutReferenceToAServiceRequest() {
        String withReferral = REAL.replace(
                "\"about\":[{\"type\":\"PlanDefinition\"",
                "\"about\":[{\"reference\":\"Patient/NID-SA-E2E-12\"},{\"reference\":\"ServiceRequest/REF-2026-00031\"},"
                        + "{\"reference\":\"ServiceRequest/REF-LATER\"},{\"type\":\"PlanDefinition\"");
        CommunicationRequest cr = FHIR.newJsonParser().parseResource(CommunicationRequest.class, withReferral);
        assertThat(mapper.notice(cr, "NID-SA-E2E-12").referralId()).isEqualTo("REF-2026-00031");

        CommunicationRequest absolute = new CommunicationRequest();
        absolute.addAbout().setReference("https://raqeem.example/fhir/ServiceRequest/REF-9");
        assertThat(mapper.referralId(absolute)).contains("REF-9");

        CommunicationRequest typed = new CommunicationRequest();
        typed.addAbout().setType("ServiceRequest").getIdentifier().setValue("REF-ID-ONLY");   // identifier only: skipped
        typed.addAbout().setReference("REF-10").setType("ServiceRequest");
        assertThat(mapper.referralId(typed)).contains("REF-10");

        CommunicationRequest none = new CommunicationRequest();
        none.addAbout().setReference("Encounter/E-1");
        assertThat(mapper.referralId(none)).isEmpty();
        assertThat(mapper.referralId(new CommunicationRequest())).isEmpty();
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
    void theTitleIsTheTextCceSends_anyAction_longTextCut_noTextFallsBack() {
        assertThat(NoticeTitles.title(" You have been referred to your PHC. Please book your appointment. "))
                .isEqualTo("You have been referred to your PHC. Please book your appointment.");
        assertThat(NoticeTitles.title(null)).isEqualTo("New notice from your care team");
        assertThat(NoticeTitles.title("  ")).isEqualTo("New notice from your care team");
        assertThat(NoticeTitles.title("x".repeat(300))).hasSize(200).endsWith("…");
    }
}
