package org.openphc.demo.sehati.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShBookingRepository extends JpaRepository<ShBooking, UUID> {
    Optional<ShBooking> findByNotificationId(UUID notificationId);

    List<ShBooking> findByPatientNationalId(String nationalId);
}
