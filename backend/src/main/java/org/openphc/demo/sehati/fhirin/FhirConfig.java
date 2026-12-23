package org.openphc.demo.sehati.fhirin;

import ca.uhn.fhir.context.FhirContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** HAPI FHIR R4, used only as a parser (thread-safe, expensive to create: one per app). */
@Configuration
public class FhirConfig {

    @Bean
    FhirContext fhirContext() {
        return FhirContext.forR4();
    }
}
