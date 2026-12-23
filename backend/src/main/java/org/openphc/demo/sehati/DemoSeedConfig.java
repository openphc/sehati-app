package org.openphc.demo.sehati;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** With {@code SEHATI_DEMO_SEED=true}, Flyway also runs db/demo: the five demo patients, PIN 1234. */
@Configuration
public class DemoSeedConfig {

    static final String SCHEMA = "classpath:db/migration";
    static final String DEMO_SEED = "classpath:db/demo";

    @Bean
    FlywayConfigurationCustomizer demoSeedLocation(@Value("${sehati.demo-seed:false}") boolean demoSeed) {
        // With the seed (V1000) already applied, a later schema migration (V2, V3, …) has a lower version: let Flyway
        // apply it out of order instead of failing validation. The seed only inserts rows, so the order does not matter.
        return config -> config.locations(demoSeed ? new String[] {SCHEMA, DEMO_SEED} : new String[] {SCHEMA})
                .outOfOrder(demoSeed);
    }
}
