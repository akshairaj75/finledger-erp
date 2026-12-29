package com.backend.finledger.user.repository;

import com.backend.finledger.user.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    Page<User> findByCompanyId(Long companyId, Pageable pageable);
    Page<User> findByCompanyIdAndIsSuperAdminFalse(Long companyId, Pageable pageable);
    boolean existsByEmail(String email);
}

