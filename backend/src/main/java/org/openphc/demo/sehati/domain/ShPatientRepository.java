package org.openphc.demo.sehati.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ShPatientRepository extends JpaRepository<ShPatient, UUID> {
    Optional<ShPatient> findByNationalId(String nationalId);
}
