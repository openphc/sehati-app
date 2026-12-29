package org.openphc.demo.sehati.web;

import jakarta.servlet.http.HttpServletRequest;
import org.openphc.demo.sehati.domain.InboxService;
import org.openphc.demo.sehati.domain.NotFoundException;
import org.openphc.demo.sehati.domain.ShPatient;
import org.openphc.demo.sehati.web.ApiDtos.Me;
import org.openphc.demo.sehati.web.ApiDtos.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

/**
 * The signed-in account and the patient being viewed. A mobile number can be a whole family's: the account lists every
 * patient on it, and the patient picks whom to view (every other {@code /api} call is about that patient).
 */
@RestController
@RequestMapping("/api")
public class ProfileController {

    private final InboxService inbox;
    private final PatientSession session;

    public ProfileController(InboxService inbox, PatientSession session) {
        this.inbox = inbox;
        this.session = session;
    }

    @GetMapping("/me")
    public Me me(CurrentPatient current) {
        ShPatient p = inbox.patient(current.nationalId());
        return new Me(p.getNationalId(), p.getGivenName(), p.getFamilyName(), p.displayName(), p.getPhone(),
                inbox.unread(p.getNationalId()), profiles(current), current.chosen());
    }

    @GetMapping("/profiles")
    public List<Profile> profiles(CurrentPatient current) {
        return current.profiles().stream().map(this::profile).flatMap(Optional::stream).toList();
    }

    /** View another patient of the account: 403 when the patient is not on it. Answers as {@code /api/me}. */
    @PostMapping("/profiles/{nationalId}/select")
    public Me select(HttpServletRequest request, @PathVariable String nationalId) {
        if (!session.select(request, nationalId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not one of the patients on this account");
        }
        return me(session.current(request));
    }

    private Optional<Profile> profile(String nationalId) {
        try {
            ShPatient p = inbox.patient(nationalId);
            return Optional.of(new Profile(p.getNationalId(), p.displayName(), inbox.unread(nationalId)));
        } catch (NotFoundException e) {
            return Optional.empty();
        }
    }
}
