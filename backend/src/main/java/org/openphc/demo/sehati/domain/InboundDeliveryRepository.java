package org.openphc.demo.sehati.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface InboundDeliveryRepository extends JpaRepository<InboundDelivery, UUID> {
    Optional<InboundDelivery> findByDeliveryId(String deliveryId);

    long countByDeliveryId(String deliveryId);
}
