package org.openphc.demo.sehati.web;

import org.openphc.demo.sehati.domain.InboxService;
import org.openphc.demo.sehati.web.ApiDtos.TimelineEntry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Demo support: a patient's notices with received, pushed and read times (OKR-3 telemetry), oldest first. */
@RestController
@RequestMapping("/api/demo")
public class DemoController {

    private final InboxService inbox;

    public DemoController(InboxService inbox) {
        this.inbox = inbox;
    }

    @GetMapping("/timeline")
    public List<TimelineEntry> timeline(@RequestParam String nationalId) {
        return inbox.timeline(nationalId.strip()).stream().map(TimelineEntry::of).toList();
    }
}
