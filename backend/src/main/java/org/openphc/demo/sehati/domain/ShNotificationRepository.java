package org.openphc.demo.sehati.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShNotificationRepository extends JpaRepository<ShNotification, UUID> {

    /** The inbox: unread first, then newest first. */
    @Query("""
            select n from ShNotification n join fetch n.delivery
            where n.patient.nationalId = :nationalId
            order by case when n.readAt is null then 0 else 1 end, n.receivedAt desc""")
    List<ShNotification> inbox(String nationalId);

    @Query("select n from ShNotification n join fetch n.delivery where n.patient.nationalId = :nationalId order by n.receivedAt asc")
    List<ShNotification> timeline(String nationalId);

    Optional<ShNotification> findByIdAndPatientNationalId(UUID id, String nationalId);

    Optional<ShNotification> findByDelivery(InboundDelivery delivery);

    long countByPatientNationalIdAndReadAtIsNull(String nationalId);

    /** "Mark all as read": every unread notice of the patient, at once. */
    @Modifying
    @Query("""
            update ShNotification n set n.readAt = :at
            where n.readAt is null and n.patient in (select p from ShPatient p where p.nationalId = :nationalId)""")
    int markAllRead(String nationalId, Instant at);

    /** Set once, by the push sender after the first successful push. */
    @Modifying
    @Transactional
    @Query("update ShNotification n set n.pushSentAt = :at where n.id = :id and n.pushSentAt is null")
    int markPushSent(UUID id, Instant at);
}
