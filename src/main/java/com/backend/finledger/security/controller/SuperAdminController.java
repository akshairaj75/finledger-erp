package com.backend.finledger.security.controller;

import com.backend.finledger.common.PageResponse;
import com.backend.finledger.company.dto.CompanyDto;
import com.backend.finledger.security.dto.AuthResponse;
import com.backend.finledger.security.service.SuperAdminService;
import com.backend.finledger.user.dto.UserDto;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/super-admin")
public class SuperAdminController {

    private final SuperAdminService superAdminService;

    public SuperAdminController(SuperAdminService superAdminService) {
        this.superAdminService = superAdminService;
    }

    @GetMapping("/companies")
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<List<CompanyDto>> listAllCompanies() {
        return ResponseEntity.ok(superAdminService.listAllCompanies());
    }

    @GetMapping("/companies/{companyId}/users")
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<PageResponse<UserDto>> listCompanyUsers(
            @PathVariable Long companyId,
            @PageableDefault(size = 50) Pageable pageable) {
        return ResponseEntity.ok(superAdminService.listCompanyUsers(companyId, pageable));
    }

    @PostMapping("/switch-company/{companyId}")
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<AuthResponse> switchCompany(@PathVariable Long companyId) {
        return ResponseEntity.ok(superAdminService.switchCompany(companyId));
    }

    @PostMapping("/impersonate/{userId}")
    @PreAuthorize("hasAuthority('SUPER_ADMIN')")
    public ResponseEntity<AuthResponse> impersonateUser(@PathVariable Long userId) {
        return ResponseEntity.ok(superAdminService.impersonateUser(userId));
    }

    @PostMapping("/exit-impersonation")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<AuthResponse> exitImpersonation() {
        return ResponseEntity.ok(superAdminService.exitImpersonation());
    }
}
