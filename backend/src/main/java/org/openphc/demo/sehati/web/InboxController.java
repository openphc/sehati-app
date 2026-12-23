package org.openphc.demo.sehati.web;

import jakarta.validation.Valid;
import org.openphc.demo.sehati.domain.BookingService;
import org.openphc.demo.sehati.domain.InboxService;
import org.openphc.demo.sehati.domain.ShBooking;
import org.openphc.demo.sehati.domain.ShNotification;
import org.openphc.demo.sehati.domain.ShPatient;
import org.openphc.demo.sehati.web.ApiDtos.BookingInput;
import org.openphc.demo.sehati.web.ApiDtos.Me;
import org.openphc.demo.sehati.web.ApiDtos.NoticeDto;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The signed-in patient and their inbox (the PWA polls it every 5 s, AD-9). */
@RestController
@RequestMapping("/api")
public class InboxController {

    private final InboxService inbox;
    private final BookingService bookings;

    public InboxController(InboxService inbox, BookingService bookings) {
        this.inbox = inbox;
        this.bookings = bookings;
    }

    @GetMapping("/me")
    public Me me(Authentication auth) {
        ShPatient p = inbox.patient(auth.getName());
        return new Me(p.getNationalId(), p.getGivenName(), p.getFamilyName(), p.displayName(), p.getPhone(),
                inbox.unread(p.getNationalId()));
    }

    @GetMapping("/notifications")
    public List<NoticeDto> notifications(Authentication auth) {
        Map<UUID, ShBooking> booked = bookings.byNotice(auth.getName());
        return inbox.inbox(auth.getName()).stream().map(n -> dto(n, booked)).toList();
    }

    @GetMapping("/notifications/{id}")
    public NoticeDto notice(Authentication auth, @PathVariable UUID id) {
        return dto(inbox.notice(auth.getName(), id), bookings.byNotice(auth.getName()));
    }

    /** "Mark all as read" in the inbox. */
    @PostMapping("/notifications/read-all")
    public java.util.Map<String, Integer> readAll(Authentication auth) {
        return java.util.Map.of("marked", inbox.markAllRead(auth.getName()));
    }

    @PostMapping("/notifications/{id}/read")
    public NoticeDto read(Authentication auth, @PathVariable UUID id) {
        return dto(inbox.markRead(auth.getName(), id), bookings.byNotice(auth.getName()));
    }

    /** "Book appointment": the patient's preferred date, sent straight to Raqeem (see {@link BookingService}). */
    @PostMapping("/notifications/{id}/booking")
    public NoticeDto book(Authentication auth, @PathVariable UUID id, @Valid @RequestBody BookingInput input) {
        bookings.book(auth.getName(), id, input.preferredDate());
        return dto(inbox.notice(auth.getName(), id), bookings.byNotice(auth.getName()));
    }

    private NoticeDto dto(ShNotification n, Map<UUID, ShBooking> booked) {
        return NoticeDto.of(n, bookings.bookable(n), booked.get(n.getId()));
    }
}
