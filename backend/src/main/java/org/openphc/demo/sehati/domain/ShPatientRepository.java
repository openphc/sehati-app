package org.openphc.demo.sehati.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShPatientRepository extends JpaRepository<ShPatient, UUID> {
    Optional<ShPatient> findByNationalId(String nationalId);

    List<ShPatient> findByNationalIdIn(List<String> nationalIds);

    /**
     * Patients not withdrawn whose stored phone ends in these 9 digits, ignoring '+', spaces and dashes (so
     * 0550100101 and +966550100101 match, as on Raqeem): the sign-in by mobile number while Raqeem cannot answer.
     */
    @Query(value = """
            select * from sh_patient
            where withdrawn_at is null and phone is not null
              and right(regexp_replace(phone, '[^0-9]', '', 'g'), 9) = :suffix
            order by created_at, national_id""", nativeQuery = true)
    List<ShPatient> findActiveByPhoneSuffix(String suffix);
}
