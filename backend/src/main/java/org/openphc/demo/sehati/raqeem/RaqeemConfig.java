package org.openphc.demo.sehati.raqeem;

import ca.uhn.fhir.context.FhirContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/** The {@link RaqeemClient}, present only when {@code sehati.raqeem.base-url} is set. */
@Configuration
@EnableConfigurationProperties(RaqeemProperties.class)
public class RaqeemConfig {

    private static final Logger log = LoggerFactory.getLogger(RaqeemConfig.class);

    @Bean
    RaqeemGateway raqeemGateway(RaqeemProperties props, FhirContext fhir) {
        props.booking().localTime();   // fail at startup, not at the first booking, on a bad SEHATI_BOOKING_TIME
        props.booking().zoneId();      // ... or SEHATI_BOOKING_ZONE (the booking window is checked even without Raqeem)
        if (!props.configured()) {
            log.atInfo().log("Raqeem not configured (sehati.raqeem.base-url): sign-in uses Sehati's own registry only, "
                    + "bookings are kept as NOT_SENT");
            return new RaqeemGateway(null, props);
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(props.timeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(props.timeout());
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(props.baseUrl().strip().replaceAll("/+$", ""))
                .requestFactory(factory);
        String authorization = props.authorization();
        if (authorization != null) {
            builder.defaultHeader(props.authHeaderName(), authorization);
        }
        log.atInfo().addKeyValue("baseUrl", props.baseUrl()).addKeyValue("auth", authorization == null ? "none"
                        : authorization.substring(0, authorization.indexOf(' ')))
                .addKeyValue("authHeader", props.authHeaderName())
                .addKeyValue("patientPath", props.patient().pathOrDefault())
                .addKeyValue("phonePath", props.patient().phonePathOrDefault())
                .addKeyValue("booking", props.booking().enabled())
                .addKeyValue("bookingPath", props.booking().pathOrDefault())
                .addKeyValue("bookingZone", props.booking().zoneId())
                .log("Raqeem configured");
        if (!props.patient().pathOrDefault().contains("{upid}")) {
            log.atWarn().addKeyValue("patientPath", props.patient().pathOrDefault())
                    .log("The Raqeem patient path has no {upid}: every sign-in asks Raqeem for the same thing");
        }
        if (!props.patient().phonePathOrDefault().contains("{phone}")) {
            log.atWarn().addKeyValue("phonePath", props.patient().phonePathOrDefault())
                    .log("The Raqeem phone path has no {phone}: every sign-in by mobile number asks Raqeem for the same thing");
        }
        return new RaqeemGateway(new RaqeemClient(builder.build(), fhir, props), props);
    }
}
