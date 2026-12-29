package org.openphc.demo.sehati.web;

import jakarta.validation.Valid;
import org.openphc.demo.sehati.domain.BookingService;
import org.openphc.demo.sehati.domain.FacilityService;
import org.openphc.demo.sehati.domain.InboxService;
import org.openphc.demo.sehati.domain.ShBooking;
import org.openphc.demo.sehati.domain.ShNotification;
import org.openphc.demo.sehati.web.ApiDtos.BookingDto;
import org.openphc.demo.sehati.web.ApiDtos.BookingInput;
import org.openphc.demo.sehati.web.ApiDtos.FacilityDto;
import org.openphc.demo.sehati.web.ApiDtos.NoticeDto;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The selected patient's inbox (the PWA polls it every 5 s, AD-9) and the booking of a referral visit. */
@RestController
@RequestMapping("/api")
public class InboxController {

    private final InboxService inbox;
    private final BookingService bookings;
    private final FacilityService facilities;

    public InboxController(InboxService inbox, BookingService bookings, FacilityService facilities) {
        this.inbox = inbox;
        this.bookings = bookings;
        this.facilities = facilities;
    }

    @GetMapping("/notifications")
    public List<NoticeDto> notifications(CurrentPatient patient) {
        Map<UUID, ShBooking> booked = bookings.byNotice(patient.nationalId());
        return inbox.inbox(patient.nationalId()).stream().map(n -> dto(n, booked)).toList();
    }

    @GetMapping("/notifications/{id}")
    public NoticeDto notice(CurrentPatient patient, @PathVariable UUID id) {
        return dto(inbox.notice(patient.nationalId(), id), bookings.byNotice(patient.nationalId()));
    }

    /** "Mark all as read" in the inbox. */
    @PostMapping("/notifications/read-all")
    public Map<String, Integer> readAll(CurrentPatient patient) {
        return Map.of("marked", inbox.markAllRead(patient.nationalId()));
    }

    @PostMapping("/notifications/{id}/read")
    public NoticeDto read(CurrentPatient patient, @PathVariable UUID id) {
        return dto(inbox.markRead(patient.nationalId(), id), bookings.byNotice(patient.nationalId()));
    }

    /** "Book appointment": a day and a facility, sent straight to Raqeem (see {@link BookingService}). */
    @PostMapping("/notifications/{id}/booking")
    public NoticeDto book(CurrentPatient patient, @PathVariable UUID id, @Valid @RequestBody BookingInput input) {
        bookings.book(patient.nationalId(), id, input.preferredDate(), input.facilityId());
        return dto(inbox.notice(patient.nationalId(), id), bookings.byNotice(patient.nationalId()));
    }

    /** The facilities the referral visit can be booked at (Raqeem's Locations, kept for a few minutes). */
    @GetMapping("/facilities")
    public List<FacilityDto> facilities() {
        return facilities.facilities().stream().map(f -> new FacilityDto(f.id(), f.name(), f.preselected())).toList();
    }

    private NoticeDto dto(ShNotification n, Map<UUID, ShBooking> booked) {
        boolean bookable = bookings.bookable(n);
        BookingService.Window window = bookable ? bookings.window() : null;
        ShBooking b = booked.get(n.getId());
        return new NoticeDto(n.getId(), n.getTitle(), n.getBody(), n.getCategory(), n.getSeverity(), n.getPriority(),
                n.getActionId(), n.getStepId(), n.getSlaStatus(), n.getAuthoredOn(), n.getReceivedAt(), n.getReadAt(),
                n.getReferralId(), bookable, bookings.notBookableReason(n),
                window == null ? null : window.from(), window == null ? null : window.to(),
                b == null ? null : BookingDto.of(b, bookings.zone().getId()));
    }
}
