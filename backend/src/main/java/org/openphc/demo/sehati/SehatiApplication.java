package org.openphc.demo.sehati;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableAsync;

import java.time.Clock;

/**
 * Sehati patient app (E04): receives the sehati adaptor's CommunicationRequests through OpenHIM, keeps each one
 * once, sends a Web Push and shows the patient's inbox. Receive-only (INV-10): it calls neither OpenHIM nor CCE.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableAsync
public class SehatiApplication {

    public static void main(String[] args) {
        SpringApplication.run(SehatiApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
