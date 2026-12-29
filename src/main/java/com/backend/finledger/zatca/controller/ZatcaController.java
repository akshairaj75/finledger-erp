package com.backend.finledger.zatca.controller;

import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import com.backend.finledger.zatca.service.ZatcaOnboardingService;
import com.backend.finledger.zatca.service.ZatcaOnboardingService.ZatcaStatusResponse;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * REST endpoints for ZATCA Phase 2 tenant onboarding and status inspection.
 */
@RestController
@RequestMapping("/api/v1/zatca")
public class ZatcaController {

    private final ZatcaOnboardingService onboardingService;

    public record OnboardRequest(String otp, ZatcaEnvironment environment) {}

    public ZatcaController(ZatcaOnboardingService onboardingService) {
        this.onboardingService = onboardingService;
    }

    @PostMapping("/onboard")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT') or hasAuthority('COMPANY_EDIT')")
    public ResponseEntity<ZatcaStatusResponse> onboard(@RequestBody OnboardRequest request) {
        Long companyId = CurrentUser.getCompanyId();
        String otp = request != null ? request.otp() : null;
        ZatcaEnvironment env = request != null ? request.environment() : null;
        if (env != null && !CurrentUser.isSuperAdmin()) {
            throw new AccessDeniedException("Only Super Admin can select or change the ZATCA environment");
        }
        return ResponseEntity.ok(onboardingService.onboard(companyId, otp, env));
    }

    @PostMapping("/renew")
    @PreAuthorize("hasAuthority('SETTINGS_EDIT') or hasAuthority('COMPANY_EDIT')")
    public ResponseEntity<ZatcaStatusResponse> renew(@RequestBody OnboardRequest request) {
        Long companyId = CurrentUser.getCompanyId();
        String otp = request != null ? request.otp() : null;
        return ResponseEntity.ok(onboardingService.renewCsid(companyId, otp));
    }

    @GetMapping("/status")
    @PreAuthorize("hasAnyAuthority('SETTINGS_EDIT','SETTINGS_VIEW','COMPANY_VIEW')")
    public ResponseEntity<ZatcaStatusResponse> status() {
        Long companyId = CurrentUser.getCompanyId();
        return ResponseEntity.ok(onboardingService.getStatus(companyId));
    }
}
