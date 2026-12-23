package org.openphc.demo.sehati.fhirin;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Guards {@code fhir-in} when {@code sehati.inbound-token} is set: a delivery must carry
 * {@code Authorization: Bearer <token>} (the token in CCE's receiver-adaptor entry for {@code PATIENT_APP}), else
 * 401 with an OperationOutcome. Unset (the local harness, where only OpenHIM reaches Sehati), {@code fhir-in} stays open.
 */
public class InboundTokenFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(InboundTokenFilter.class);

    private final byte[] expected;

    public InboundTokenFilter(String token) {
        this.expected = token == null || token.isBlank() ? null : ("Bearer " + token.strip()).getBytes(StandardCharsets.UTF_8);
    }

    public boolean enabled() {
        return expected != null;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        if (expected == null) {
            return true;
        }
        String path = req.getRequestURI().substring(req.getContextPath().length());
        return !(path.equals("/fhir") || path.startsWith("/fhir/") || path.equals("/sehati/fhir") || path.startsWith("/sehati/fhir/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && MessageDigest.isEqual(expected, header.strip().getBytes(StandardCharsets.UTF_8))) {
            chain.doFilter(req, res);
            return;
        }
        log.atWarn().addKeyValue("path", req.getRequestURI()).addKeyValue("hasAuthorization", header != null)
                .log("Delivery refused (401): missing or wrong bearer token");
        res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        res.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        res.setContentType("application/fhir+json");
        res.getWriter().write("{\"resourceType\":\"OperationOutcome\",\"issue\":[{\"severity\":\"error\",\"code\":\"login\","
                + "\"diagnostics\":\"Missing or wrong bearer token\"}]}");
    }
}
