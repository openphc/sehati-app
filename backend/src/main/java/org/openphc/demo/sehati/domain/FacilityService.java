package org.openphc.demo.sehati.domain;

import org.openphc.demo.sehati.raqeem.RaqeemClient.Facility;
import org.openphc.demo.sehati.raqeem.RaqeemClient.RaqeemUnavailableException;
import org.openphc.demo.sehati.raqeem.RaqeemGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The facilities a patient can book the referral visit at: only Raqeem's {@code Location}s, kept for 5 minutes (every
 * booking form asks, and the list hardly changes). When Raqeem cannot answer, the last list is used; with none yet,
 * {@link RaqeemUnavailableException}.
 */
@Service
public class FacilityService {

    private static final Logger log = LoggerFactory.getLogger(FacilityService.class);
    static final Duration KEEP = Duration.ofMinutes(5);

    private final RaqeemGateway raqeem;
    private final Clock clock;

    private record Cached(List<Facility> facilities, Instant at) {
    }

    private volatile Cached cached;

    public FacilityService(RaqeemGateway raqeem, Clock clock) {
        this.raqeem = raqeem;
        this.clock = clock;
    }

    /** A facility to show, {@code preselected} when it is the only one. */
    public record Choice(String id, String name, boolean preselected) {
    }

    public List<Choice> facilities() {
        List<Facility> list = load();
        boolean only = list.size() == 1;
        return list.stream().map(f -> new Choice(f.id(), f.name(), only)).toList();
    }

    /** Whether Raqeem lists this facility (a booking may only name one it lists). */
    public boolean listed(String facilityId) {
        return facilityId != null && load().stream().anyMatch(f -> f.id().equals(facilityId));
    }

    private List<Facility> load() {
        Cached c = cached;
        Instant now = clock.instant();
        if (c != null && c.at().plus(KEEP).isAfter(now)) {
            return c.facilities();
        }
        try {
            List<Facility> fresh = raqeem.facilities();
            if (raqeem.configured()) {
                cached = new Cached(List.copyOf(fresh), now);
            }
            return fresh;
        } catch (RaqeemUnavailableException e) {
            if (c != null) {
                log.atWarn().addKeyValue("reason", e.getMessage()).log("Raqeem facility list unavailable: using the last one");
                return c.facilities();
            }
            throw e;
        }
    }

    /** Tests: forget the cached list. */
    public void forget() {
        cached = null;
    }
}
