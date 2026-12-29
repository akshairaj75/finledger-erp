package com.backend.finledger.security.service.impl;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.common.PageResponse;
import com.backend.finledger.company.dto.CompanyDto;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.company.mapper.CompanyMapper;
import com.backend.finledger.company.repository.CompanyRepository;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.security.JwtService;
import com.backend.finledger.security.UserPrincipal;
import com.backend.finledger.security.dto.AuthResponse;
import com.backend.finledger.security.entity.RefreshToken;
import com.backend.finledger.security.repository.RefreshTokenRepository;
import com.backend.finledger.security.service.SuperAdminService;
import com.backend.finledger.user.dto.UserDto;
import com.backend.finledger.user.entity.Permission;
import com.backend.finledger.user.entity.User;
import com.backend.finledger.user.mapper.UserMapper;
import com.backend.finledger.user.repository.PermissionRepository;
import com.backend.finledger.user.repository.UserRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class SuperAdminServiceImpl implements SuperAdminService {

    private final CompanyRepository companyRepository;
    private final UserRepository userRepository;
    private final PermissionRepository permissionRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtService jwtService;
    private final CompanyMapper companyMapper;
    private final UserMapper userMapper;

    public SuperAdminServiceImpl(
            CompanyRepository companyRepository,
            UserRepository userRepository,
            PermissionRepository permissionRepository,
            RefreshTokenRepository refreshTokenRepository,
            JwtService jwtService,
            CompanyMapper companyMapper,
            UserMapper userMapper) {
        this.companyRepository = companyRepository;
        this.userRepository = userRepository;
        this.permissionRepository = permissionRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.jwtService = jwtService;
        this.companyMapper = companyMapper;
        this.userMapper = userMapper;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CompanyDto> listAllCompanies() {
        requireSuperAdmin();
        return companyRepository.findAll().stream()
                .map(companyMapper::toDto)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<UserDto> listCompanyUsers(Long companyId, Pageable pageable) {
        requireSuperAdmin();
        if (!companyRepository.existsById(companyId)) {
            throw new BusinessException("COMPANY_NOT_FOUND", "Company not found with id: " + companyId);
        }
        return PageResponse.from(userRepository.findByCompanyId(companyId, pageable).map(userMapper::toDto));
    }

    @Override
    @Transactional
    public AuthResponse switchCompany(Long targetCompanyId) {
        requireSuperAdmin();
        UserPrincipal current = CurrentUser.getRequiredPrincipal();
        User superAdmin = userRepository.findById(current.getId())
                .filter(User::isSuperAdmin)
                .orElseThrow(() -> new BusinessException("FORBIDDEN", "Super Admin privileges required"));

        Company targetCompany = companyRepository.findById(targetCompanyId)
                .orElseThrow(() -> new BusinessException("COMPANY_NOT_FOUND", "Company not found with id: " + targetCompanyId));

        Set<String> allPermissions = loadAllSuperAdminPermissions();
        UserPrincipal switchedPrincipal = new UserPrincipal(
                superAdmin.getId(),
                targetCompany.getId(),
                superAdmin.getEmail(),
                superAdmin.getPasswordHash(),
                superAdmin.getFullName(),
                true,
                true,
                null,
                allPermissions
        );

        String accessToken = jwtService.generateAccessToken(switchedPrincipal);
        String rawRefreshToken = jwtService.generateRefreshTokenValue();
        refreshTokenRepository.save(new RefreshToken(
                superAdmin.getId(),
                JwtService.hashToken(rawRefreshToken),
                jwtService.calculateRefreshTokenExpiry()
        ));

        UserDto dto = new UserDto(
                superAdmin.getId(),
                targetCompany.getId(),
                superAdmin.getEmail(),
                superAdmin.getFullName(),
                superAdmin.getStatus(),
                true,
                userMapper.rolesToNames(superAdmin.getRoles()),
                superAdmin.getLastLoginAt(),
                superAdmin.getCreatedAt()
        );

        return new AuthResponse(accessToken, rawRefreshToken, dto, allPermissions, null);
    }

    @Override
    @Transactional
    public AuthResponse impersonateUser(Long targetUserId) {
        requireSuperAdmin();
        Long superAdminId = CurrentUser.getUserId();

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new BusinessException("USER_NOT_FOUND", "Target user not found with id: " + targetUserId));

        Set<String> targetPermissions = extractUserPermissions(target);
        UserPrincipal impersonatedPrincipal = new UserPrincipal(
                target.getId(),
                target.getCompanyId(),
                target.getEmail(),
                target.getPasswordHash(),
                target.getFullName(),
                true,
                target.isSuperAdmin(),
                superAdminId,
                targetPermissions
        );

        String accessToken = jwtService.generateAccessToken(impersonatedPrincipal);
        String rawRefreshToken = jwtService.generateRefreshTokenValue();
        refreshTokenRepository.save(new RefreshToken(
                target.getId(),
                JwtService.hashToken(rawRefreshToken),
                jwtService.calculateRefreshTokenExpiry()
        ));

        return new AuthResponse(accessToken, rawRefreshToken, userMapper.toDto(target), targetPermissions, superAdminId);
    }

    @Override
    @Transactional
    public AuthResponse exitImpersonation() {
        UserPrincipal current = CurrentUser.getRequiredPrincipal();
        Long superAdminId = current.getImpersonatedByUserId();
        if (superAdminId == null) {
            throw new BusinessException("NOT_IMPERSONATING", "Current session is not an impersonation session");
        }

        User superAdmin = userRepository.findById(superAdminId)
                .filter(User::isSuperAdmin)
                .orElseThrow(() -> new BusinessException("FORBIDDEN", "Original user does not have Super Admin privileges"));

        Set<String> allPermissions = loadAllSuperAdminPermissions();
        UserPrincipal restoredPrincipal = new UserPrincipal(
                superAdmin.getId(),
                superAdmin.getCompanyId(),
                superAdmin.getEmail(),
                superAdmin.getPasswordHash(),
                superAdmin.getFullName(),
                true,
                true,
                null,
                allPermissions
        );

        String accessToken = jwtService.generateAccessToken(restoredPrincipal);
        String rawRefreshToken = jwtService.generateRefreshTokenValue();
        refreshTokenRepository.save(new RefreshToken(
                superAdmin.getId(),
                JwtService.hashToken(rawRefreshToken),
                jwtService.calculateRefreshTokenExpiry()
        ));

        return new AuthResponse(accessToken, rawRefreshToken, userMapper.toDto(superAdmin), allPermissions, null);
    }

    private void requireSuperAdmin() {
        if (!CurrentUser.isSuperAdmin()) {
            throw new BusinessException("FORBIDDEN", "Super Admin privileges required");
        }
    }

    private Set<String> loadAllSuperAdminPermissions() {
        Set<String> perms = permissionRepository.findAll().stream()
                .map(Permission::getCode)
                .collect(Collectors.toSet());
        perms.add("SUPER_ADMIN");
        return perms;
    }

    private Set<String> extractUserPermissions(User user) {
        if (user.isSuperAdmin()) {
            return loadAllSuperAdminPermissions();
        }
        if (user.getRoles() == null) {
            return Set.of();
        }
        Set<String> perms = new HashSet<>();
        user.getRoles().forEach(role -> {
            if (role.getPermissions() != null) {
                perms.addAll(role.getPermissions().stream()
                        .map(Permission::getCode)
                        .collect(Collectors.toSet()));
            }
        });
        return perms;
    }
}
