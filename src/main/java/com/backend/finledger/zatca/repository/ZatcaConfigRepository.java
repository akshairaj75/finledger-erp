package com.backend.finledger.zatca.repository;

import com.backend.finledger.zatca.entity.ZatcaConfig;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ZatcaConfigRepository extends JpaRepository<ZatcaConfig, Long> {

    Optional<ZatcaConfig> findByCompanyId(Long companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT z FROM ZatcaConfig z WHERE z.companyId = :companyId")
    Optional<ZatcaConfig> findByCompanyIdForUpdate(@Param("companyId") Long companyId);
}
