package com.backend.finledger.security.service;

import com.backend.finledger.common.PageResponse;
import com.backend.finledger.company.dto.CompanyDto;
import com.backend.finledger.security.dto.AuthResponse;
import com.backend.finledger.user.dto.UserDto;
import org.springframework.data.domain.Pageable;

import java.util.List;

/**
 * Platform-level operations restricted to the developer Super Admin:
 * cross-company discovery, company context switching, and user impersonation.
 */
public interface SuperAdminService {

    List<CompanyDto> listAllCompanies();

    PageResponse<UserDto> listCompanyUsers(Long companyId, Pageable pageable);

    AuthResponse switchCompany(Long targetCompanyId);

    AuthResponse impersonateUser(Long targetUserId);

    AuthResponse exitImpersonation();
}
