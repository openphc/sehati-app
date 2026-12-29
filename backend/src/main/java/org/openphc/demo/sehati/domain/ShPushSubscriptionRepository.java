package org.openphc.demo.sehati.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ShPushSubscriptionRepository extends JpaRepository<ShPushSubscription, UUID> {
    /** One row per patient the browser gets pushes for (a family's account: several). */
    List<ShPushSubscription> findByEndpoint(String endpoint);

    List<ShPushSubscription> findByPatientId(UUID patientId);

    /** How many patients this browser gets pushes for (more than one: the push names the patient). */
    long countByEndpoint(String endpoint);

    @Modifying
    @Transactional
    @Query("delete from ShPushSubscription s where s.endpoint = :endpoint")
    int deleteByEndpoint(String endpoint);

    @Modifying
    @Transactional
    @Query("""
            delete from ShPushSubscription s where s.endpoint = :endpoint
            and s.patient.id in (select p.id from ShPatient p where p.nationalId in :nationalIds)""")
    int deleteByEndpointAndNationalIdIn(String endpoint, Collection<String> nationalIds);
}
