package org.openphc.demo.sehati.web;

import jakarta.servlet.http.HttpServletResponse;
import org.openphc.demo.sehati.domain.ShPatientRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

import java.io.IOException;
import java.util.Locale;

/**
 * Demo sign-in only (AD-10): national ID + 4-digit PIN against {@code sh_patient}, session cookie, JSON answers for
 * the SPA instead of redirects. Placeholder patients (created by a CCE delivery, no PIN) cannot sign in. CSRF is off:
 * there is no real security in this demo.
 * <p>
 * Open without sign-in: {@code fhir-in} (OpenHIM routes deliveries without credentials, INV-9), the VAPID public key,
 * and the demo timeline (presenter and check-e04.sh telemetry, OKR-3).
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/login", "/api/logout", "/api/push/public-key", "/api/demo/**").permitAll()
                        .requestMatchers("/fhir/**", "/sehati/fhir/**").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .formLogin(f -> f
                        .loginPage("/login")
                        .loginProcessingUrl("/api/login")
                        .usernameParameter("nationalId")
                        .passwordParameter("pin")
                        .successHandler((req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT))
                        .failureHandler((req, res, ex) ->
                                problem(res, HttpStatus.UNAUTHORIZED, "Wrong national ID or PIN")))
                .logout(l -> l
                        .logoutUrl("/api/logout")
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problem(res, HttpStatus.UNAUTHORIZED, "Sign in first")));
        return http.build();
    }

    /** The principal name is the stored national ID; input is trimmed and matched as typed, then upper-cased. */
    @Bean
    UserDetailsService userDetailsService(ShPatientRepository patients) {
        return input -> {
            String raw = input == null ? "" : input.strip();
            return patients.findByNationalId(raw)
                    .or(() -> patients.findByNationalId(raw.toUpperCase(Locale.ROOT)))
                    .filter(p -> p.getPin() != null && !p.getPin().isBlank())
                    .map(p -> User.withUsername(p.getNationalId()).password(p.getPin()).roles("PATIENT").build())
                    .orElseThrow(() -> new UsernameNotFoundException("No patient with a PIN for " + raw));
        };
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** problem+json written by hand: these answers come from the filter chain, before Spring MVC. */
    private static void problem(HttpServletResponse res, HttpStatus status, String detail) throws IOException {
        res.setStatus(status.value());
        res.setContentType("application/problem+json");
        res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase()
                + "\",\"status\":" + status.value() + ",\"detail\":\"" + detail + "\"}");
    }
}
