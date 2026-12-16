package org.openphc.demo.sehati.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShPushSubscriptionRepository extends JpaRepository<ShPushSubscription, UUID> {
    Optional<ShPushSubscription> findByEndpoint(String endpoint);

    List<ShPushSubscription> findByPatientId(UUID patientId);

    @Modifying
    @Transactional
    @Query("delete from ShPushSubscription s where s.endpoint = :endpoint")
    int deleteByEndpoint(String endpoint);

    @Modifying
    @Transactional
    @Query("""
            delete from ShPushSubscription s where s.endpoint = :endpoint
            and s.patient.id in (select p.id from ShPatient p where p.nationalId = :nationalId)""")
    int deleteByEndpointAndNationalId(String endpoint, String nationalId);
}
