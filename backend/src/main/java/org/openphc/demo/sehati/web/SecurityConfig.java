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
 * Demo sign-in only (AD-10): the patient's mobile number or UPID (the {@code login} field) + the one PIN every patient
 * shares ({@code sehati.pin}, 1234 in the demo). The PIN is checked first; then {@link PatientRegistry} re-reads the
 * patient (or, for a mobile number, every patient on it) from Raqeem, which creates, refreshes or refuses the account.
 * The session's principal is a {@link PatientAccount}; which of its patients is viewed is kept by
 * {@link PatientSession}. Session cookie, JSON answers for the SPA instead of redirects. CSRF is off: there is no real
 * security in this demo (anyone who knows a UPID or a mobile number can sign in as those patients).
 * <p>
 * Open without sign-in: {@code fhir-in} (guarded by CCE's bearer token when {@code sehati.inbound-token} is set, see
 * {@link InboundTokenFilter}), the VAPID public key,
 * and the demo timeline (presenter and check-e04.sh telemetry, OKR-3).
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, PatientSession patientSession,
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
                        .usernameParameter(LOGIN)
                        .passwordParameter("pin")
                        .successHandler((req, res, auth) -> {
                            patientSession.reset(req);
                            res.setStatus(HttpServletResponse.SC_NO_CONTENT);
                        })
                        .failureHandler((req, res, ex) -> {
                            if (ex instanceof AuthenticationServiceException) {
                                problem(res, HttpStatus.SERVICE_UNAVAILABLE,
                                        "Raqeem cannot be reached right now, so Sehati cannot check your details. Try again in a moment");
                            } else if (ex instanceof UnknownPhone) {
                                problem(res, HttpStatus.UNAUTHORIZED, "No patient with this mobile number");
                            } else {
                                problem(res, HttpStatus.UNAUTHORIZED, "Wrong mobile number, patient ID or PIN");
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
     * The shared PIN first (a wrong PIN never reaches Raqeem), then the patients: the principal is a
     * {@link PatientAccount} with the national IDs Sehati stores (UPIDs).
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
                    List<String> nationalIds = registry.signIn(auth.getName());
                    return UsernamePasswordAuthenticationToken.authenticated(
                            new PatientAccount(auth.getName().strip(), nationalIds), null,
                            List.of(new SimpleGrantedAuthority("ROLE_PATIENT")));
                } catch (PatientRegistry.UnknownPhoneException e) {
                    throw new UnknownPhone(e.getMessage());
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

    /** The sign-in form field: a mobile number or a patient ID. */
    static final String LOGIN = "login";
    /** Patient ID (UPID or national ID) as typed (trimmed): letters, digits and '-', at most 50. */
    static final Pattern NATIONAL_ID = Pattern.compile("[A-Za-z0-9-]{1,50}");

    /** Well formed, right PIN, but no patient on the mobile number: said plainly, unlike a wrong patient ID. */
    static final class UnknownPhone extends BadCredentialsException {
        UnknownPhone(String message) { super(message); }
    }
    /** The demo PIN: exactly 4 digits. */
    static final Pattern PIN = Pattern.compile("\\d{4}");

    /**
     * 400 problem+json, with one entry per rejected field in {@code errors}, for a sign-in whose login (a mobile number
     * or a patient ID) or PIN is not even well formed; a well-formed but wrong pair is still the plain 401 from the
     * form login.
     */
    static final class SignInFormatFilter extends OncePerRequestFilter {
        @Override
        protected boolean shouldNotFilter(HttpServletRequest req) {
            return !("POST".equals(req.getMethod()) && (req.getContextPath() + "/api/login").equals(req.getRequestURI()));
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            String login = req.getParameter(LOGIN);
            String pin = req.getParameter("pin");
            List<String> errors = new ArrayList<>();
            if (login == null || login.length() > 50
                    || (PatientRegistry.phoneDigits(login) == null && !NATIONAL_ID.matcher(login.strip()).matches())) {
                errors.add("{\"field\":\"login\",\"message\":\"is required: a mobile number, or a patient ID "
                        + "(letters, digits and '-' only, at most 50)\"}");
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
                    + "\"detail\":\"Enter your mobile number or patient ID, and your 4-digit PIN\",\"errors\":[" + String.join(",", errors) + "]}");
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
