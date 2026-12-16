package org.openphc.demo.sehati.web;

import org.openphc.demo.sehati.domain.InboxService;
import org.openphc.demo.sehati.domain.ShPatient;
import org.openphc.demo.sehati.web.ApiDtos.Me;
import org.openphc.demo.sehati.web.ApiDtos.NoticeDto;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** The signed-in patient and their inbox (the PWA polls it every 5 s, AD-9). */
@RestController
@RequestMapping("/api")
public class InboxController {

    private final InboxService inbox;

    public InboxController(InboxService inbox) {
        this.inbox = inbox;
    }

    @GetMapping("/me")
    public Me me(Authentication auth) {
        ShPatient p = inbox.patient(auth.getName());
        return new Me(p.getNationalId(), p.getGivenName(), p.getFamilyName(), p.displayName(), inbox.unread(p.getNationalId()));
    }

    @GetMapping("/notifications")
    public List<NoticeDto> notifications(Authentication auth) {
        return inbox.inbox(auth.getName()).stream().map(NoticeDto::of).toList();
    }

    @GetMapping("/notifications/{id}")
    public NoticeDto notice(Authentication auth, @PathVariable UUID id) {
        return NoticeDto.of(inbox.notice(auth.getName(), id));
    }

    @PostMapping("/notifications/{id}/read")
    public NoticeDto read(Authentication auth, @PathVariable UUID id) {
        return NoticeDto.of(inbox.markRead(auth.getName(), id));
    }
}
