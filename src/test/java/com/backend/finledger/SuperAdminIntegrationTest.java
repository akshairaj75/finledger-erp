package com.backend.finledger;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.security.JwtService;
import com.backend.finledger.security.UserPrincipal;
import com.backend.finledger.security.dto.AuthResponse;
import com.backend.finledger.security.dto.LoginRequest;
import com.backend.finledger.security.service.AuthService;
import com.backend.finledger.security.service.SuperAdminService;
import com.backend.finledger.user.dto.RoleRequest;
import com.backend.finledger.user.dto.UpdateUserRequest;
import com.backend.finledger.user.entity.User;
import com.backend.finledger.user.entity.UserStatus;
import com.backend.finledger.user.repository.UserRepository;
import com.backend.finledger.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class SuperAdminIntegrationTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private SuperAdminService superAdminService;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(UserPrincipal principal) {
        var auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    @Transactional
    @DisplayName("Developer Super Admin is seeded and authenticates with SUPER_ADMIN authority")
    void testSuperAdminSeededAndLogin() {
        AuthResponse response = authService.login(new LoginRequest("superadmin@finledger.dev", "SuperAdmin@123"));
        assertNotNull(response.accessToken());
        assertTrue(response.user().isSuperAdmin());
        assertTrue(response.permissions().contains("SUPER_ADMIN"));

        UserPrincipal principal = jwtService.extractPrincipal(response.accessToken()).orElseThrow();
        assertTrue(principal.isSuperAdmin());
    }

    @Test
    @Transactional
    @DisplayName("Company ADMIN cannot view, modify, or lock Developer Super Admin or create SUPER_ADMIN role")
    void testCompanyAdminCannotModifySuperAdmin() {
        User superAdmin = userRepository.findByEmail("superadmin@finledger.dev").orElseThrow();
        AuthResponse adminAuth = authService.login(new LoginRequest("admin@finledger.com", "password"));
        UserPrincipal adminPrincipal = jwtService.extractPrincipal(adminAuth.accessToken()).orElseThrow();
        authenticateAs(adminPrincipal);

        var usersPage = userService.getUsers(PageRequest.of(0, 50));
        assertFalse(usersPage.content().stream().anyMatch(u -> u.email().equals("superadmin@finledger.dev")));

        assertThrows(BusinessException.class, () -> userService.getUserById(superAdmin.getId()));

        UpdateUserRequest updateReq = new UpdateUserRequest("Hacked", UserStatus.DISABLED, Set.of());
        assertThrows(BusinessException.class, () -> userService.updateUser(superAdmin.getId(), updateReq));

        RoleRequest roleReq = new RoleRequest("SUPER_ADMIN", "Attempted escalation", Set.of("USER_VIEW"));
        assertThrows(BusinessException.class, () -> userService.createRole(roleReq));
    }

    @Test
    @Transactional
    @DisplayName("Super Admin can switch companies and impersonate/exit any user across companies")
    void testSuperAdminSwitchCompanyAndImpersonate() {
        Company secondCompany = new Company();
        secondCompany.setCode("TENANT2");
        secondCompany.setLegalName("Tenant Two LLC");
        secondCompany.setCountryCode("AE");
        secondCompany.setBaseCurrency("AED");
        secondCompany.setFiscalYearStartMonth((byte) 1);
        secondCompany.setIsActive(true);
        secondCompany = companyRepository.save(secondCompany);

        User tenantUser = new User();
        tenantUser.setCompanyId(secondCompany.getId());
        tenantUser.setEmail("staff@tenant2.com");
        tenantUser.setPasswordHash(passwordEncoder.encode("secret123"));
        tenantUser.setFullName("Tenant Two Staff");
        tenantUser.setStatus(UserStatus.ACTIVE);
        tenantUser = userRepository.save(tenantUser);

        AuthResponse saAuth = authService.login(new LoginRequest("superadmin@finledger.dev", "SuperAdmin@123"));
        UserPrincipal saPrincipal = jwtService.extractPrincipal(saAuth.accessToken()).orElseThrow();
        authenticateAs(saPrincipal);

        // Switch company context
        AuthResponse switched = superAdminService.switchCompany(secondCompany.getId());
        UserPrincipal switchedPrincipal = jwtService.extractPrincipal(switched.accessToken()).orElseThrow();
        assertEquals(secondCompany.getId(), switchedPrincipal.getCompanyId());
        assertTrue(switchedPrincipal.isSuperAdmin());

        // Impersonate tenant user
        AuthResponse impersonated = superAdminService.impersonateUser(tenantUser.getId());
        UserPrincipal impPrincipal = jwtService.extractPrincipal(impersonated.accessToken()).orElseThrow();
        assertEquals(tenantUser.getId(), impPrincipal.getId());
        assertEquals(secondCompany.getId(), impPrincipal.getCompanyId());
        assertEquals(saPrincipal.getId(), impPrincipal.getImpersonatedByUserId());
        assertFalse(impPrincipal.isSuperAdmin());

        // Exit impersonation
        authenticateAs(impPrincipal);
        assertFalse(CurrentUser.isSuperAdmin());
        AuthResponse restored = superAdminService.exitImpersonation();
        UserPrincipal restoredPrincipal = jwtService.extractPrincipal(restored.accessToken()).orElseThrow();
        assertEquals(saPrincipal.getId(), restoredPrincipal.getId());
        assertTrue(restoredPrincipal.isSuperAdmin());
        assertNull(restoredPrincipal.getImpersonatedByUserId());
    }
}
