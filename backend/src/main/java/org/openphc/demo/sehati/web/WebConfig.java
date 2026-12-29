package org.openphc.demo.sehati.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/** Lets controllers take the selected patient as a {@link CurrentPatient} parameter. */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final PatientSession patientSession;

    public WebConfig(PatientSession patientSession) {
        this.patientSession = patientSession;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(patientSession);
    }
}
