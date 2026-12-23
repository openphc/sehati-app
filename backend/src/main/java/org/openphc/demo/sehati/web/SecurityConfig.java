package org.openphc.demo.sehati.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.openphc.demo.sehati.domain.PatientRegistry;
import org.openphc.demo.sehati.fhirin.InboundTokenFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Demo sign-in only (AD-10): the patient's UPID (the {@code nationalId} field) + the one PIN every patient shares
 * ({@code sehati.pin}, 1234 in the demo). The PIN is checked first; then {@link PatientRegistry} re-reads the patient
 * from Raqeem, which creates, refreshes or refuses the account. Session cookie, JSON answers for the SPA instead of
 * redirects. CSRF is off: there is no real security in this demo (anyone who knows a UPID can sign in as that patient).
 * <p>
 * Open without sign-in: {@code fhir-in} (guarded by CCE's bearer token when {@code sehati.inbound-token} is set, see
 * {@link InboundTokenFilter}), the VAPID public key,
 * and the demo timeline (presenter and check-e04.sh telemetry, OKR-3).
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            @Value("${sehati.inbound-token:}") String inboundToken) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .addFilterBefore(new InboundTokenFilter(inboundToken), UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new SignInFormatFilter(), UsernamePasswordAuthenticationFilter.class)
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
                        .failureHandler((req, res, ex) -> {
                            if (ex instanceof AuthenticationServiceException) {
                                problem(res, HttpStatus.SERVICE_UNAVAILABLE,
                                        "Raqeem cannot be reached right now, so Sehati cannot check your patient ID. Try again in a moment");
                            } else {
                                problem(res, HttpStatus.UNAUTHORIZED, "Wrong patient ID or PIN");
                            }
                        }))
                .logout(l -> l
                        .logoutUrl("/api/logout")
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problem(res, HttpStatus.UNAUTHORIZED, "Sign in first")));
        return http.build();
    }

    /**
     * The shared PIN first (a wrong PIN never reaches Raqeem), then the patient: the principal name is the national ID
     * Sehati stores (the UPID).
     */
    @Bean
    AuthenticationProvider patientSignIn(PatientRegistry registry, @Value("${sehati.pin:1234}") String sharedPin) {
        byte[] expected = sharedPin.strip().getBytes(StandardCharsets.UTF_8);
        return new AuthenticationProvider() {
            @Override
            public Authentication authenticate(Authentication auth) {
                String pin = auth.getCredentials() == null ? "" : auth.getCredentials().toString();
                if (!MessageDigest.isEqual(expected, pin.getBytes(StandardCharsets.UTF_8))) {
                    throw new BadCredentialsException("Wrong PIN");
                }
                try {
                    String nationalId = registry.signIn(auth.getName());
                    return UsernamePasswordAuthenticationToken.authenticated(nationalId, null,
                            List.of(new SimpleGrantedAuthority("ROLE_PATIENT")));
                } catch (PatientRegistry.UnknownPatientException e) {
                    throw new BadCredentialsException(e.getMessage());
                } catch (PatientRegistry.RaqeemUnavailableException e) {
                    throw new AuthenticationServiceException(e.getMessage());
                }
            }

            @Override
            public boolean supports(Class<?> type) {
                return UsernamePasswordAuthenticationToken.class.isAssignableFrom(type);
            }
        };
    }

    /** Patient ID (UPID or national ID) as typed (trimmed): letters, digits and '-', at most 50. */
    static final Pattern NATIONAL_ID = Pattern.compile("[A-Za-z0-9-]{1,50}");
    /** The demo PIN: exactly 4 digits. */
    static final Pattern PIN = Pattern.compile("\\d{4}");

    /**
     * 400 problem+json, with one entry per rejected field in {@code errors}, for a sign-in whose patient ID or PIN is
     * not even well formed; a well-formed but wrong pair is still the plain 401 from the form login.
     */
    static final class SignInFormatFilter extends OncePerRequestFilter {
        @Override
        protected boolean shouldNotFilter(HttpServletRequest req) {
            return !("POST".equals(req.getMethod()) && (req.getContextPath() + "/api/login").equals(req.getRequestURI()));
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            String nationalId = req.getParameter("nationalId");
            String pin = req.getParameter("pin");
            List<String> errors = new ArrayList<>();
            if (nationalId == null || !NATIONAL_ID.matcher(nationalId.strip()).matches()) {
                errors.add("{\"field\":\"nationalId\",\"message\":\"is required: letters, digits and '-' only, at most 50\"}");
            }
            if (pin == null || !PIN.matcher(pin).matches()) {
                errors.add("{\"field\":\"pin\",\"message\":\"must be exactly 4 digits\"}");
            }
            if (errors.isEmpty()) {
                chain.doFilter(req, res);
                return;
            }
            res.setStatus(HttpStatus.BAD_REQUEST.value());
            res.setContentType("application/problem+json");
            res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Bad Request\",\"status\":400,"
                    + "\"detail\":\"Enter your patient ID and your 4-digit PIN\",\"errors\":[" + String.join(",", errors) + "]}");
        }
    }

    /** problem+json written by hand: these answers come from the filter chain, before Spring MVC. */
    private static void problem(HttpServletResponse res, HttpStatus status, String detail) throws IOException {
        res.setStatus(status.value());
        res.setContentType("application/problem+json");
        res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase()
                + "\",\"status\":" + status.value() + ",\"detail\":\"" + detail + "\"}");
    }
}
