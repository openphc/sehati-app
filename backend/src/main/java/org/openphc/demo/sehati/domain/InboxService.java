package org.openphc.demo.sehati.domain;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** The signed-in patient's inbox. Read status is kept only here (no read receipts upstream, INV-10). */
@Service
public class InboxService {

    private final ShNotificationRepository notifications;
    private final ShPatientRepository patients;
    private final Clock clock;

    public InboxService(ShNotificationRepository notifications, ShPatientRepository patients, Clock clock) {
        this.notifications = notifications;
        this.patients = patients;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ShPatient patient(String nationalId) {
        return patients.findByNationalId(nationalId).orElseThrow(() -> new NotFoundException("No patient " + nationalId));
    }

    @Transactional(readOnly = true)
    public long unread(String nationalId) {
        return notifications.countByPatientNationalIdAndReadAtIsNull(nationalId);
    }

    /** Unread first, then newest first. */
    @Transactional(readOnly = true)
    public List<ShNotification> inbox(String nationalId) {
        return notifications.inbox(nationalId);
    }

    @Transactional(readOnly = true)
    public ShNotification notice(String nationalId, UUID id) {
        return notifications.findByIdAndPatientNationalId(id, nationalId)
                .orElseThrow(() -> new NotFoundException("No notice " + id));
    }

    /** Opening a notice marks it read (the first time only). */
    @Transactional
    public ShNotification markRead(String nationalId, UUID id) {
        ShNotification n = notifications.findByIdAndPatientNationalId(id, nationalId)
                .orElseThrow(() -> new NotFoundException("No notice " + id));
        n.markRead(clock.instant());
        return n;
    }

    /** Marks every unread notice of the patient read; the number marked. */
    @Transactional
    public int markAllRead(String nationalId) {
        return notifications.markAllRead(nationalId, clock.instant());
    }

    @Transactional(readOnly = true)
    public List<ShNotification> timeline(String nationalId) {
        return notifications.timeline(nationalId);
    }
}
