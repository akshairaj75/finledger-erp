package com.backend.finledger.zatca.config;

import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;

@Component
@ConfigurationProperties(prefix = "finledger.zatca")
public class ZatcaProperties {

    public static final String DEFAULT_PLACEHOLDER_KEY = "dev-32-byte-placeholder-key-1234";
    private static final Set<String> SAFE_DEV_PROFILES = Set.of("dev", "local", "test");

    private ZatcaEnvironment environment = ZatcaEnvironment.SANDBOX;
    private String sandboxUrl = "https://gw-fatoora.zatca.gov.sa/e-invoicing/developer-portal";
    private String simulationUrl = "https://gw-fatoora.zatca.gov.sa/e-invoicing/simulation";
    private String productionUrl = "https://gw-fatoora.zatca.gov.sa/e-invoicing/core";
    private String encryptionKey = DEFAULT_PLACEHOLDER_KEY;

    @Autowired(required = false)
    private Environment springEnvironment;

    @PostConstruct
    public void validateEncryptionKey() {
        boolean isPlaceholder = encryptionKey == null || encryptionKey.isBlank()
                || DEFAULT_PLACEHOLDER_KEY.equals(encryptionKey.trim());
        if (!isPlaceholder) {
            return;
        }
        if (environment == ZatcaEnvironment.PRODUCTION) {
            throw new IllegalStateException(
                    "finledger.zatca.encryption-key must be set to a strong non-default secret in PRODUCTION environment");
        }
        if (springEnvironment != null) {
            String[] activeProfiles = springEnvironment.getActiveProfiles();
            if (activeProfiles.length > 0 && Arrays.stream(activeProfiles)
                    .map(String::toLowerCase)
                    .noneMatch(SAFE_DEV_PROFILES::contains)) {
                throw new IllegalStateException(
                        "finledger.zatca.encryption-key must be set to a strong non-default secret for active profiles: "
                                + Arrays.toString(activeProfiles));
            }
        }
    }

    public ZatcaEnvironment getEnvironment() {
        return environment;
    }

    public void setEnvironment(ZatcaEnvironment environment) {
        this.environment = environment;
    }

    public String getSandboxUrl() {
        return sandboxUrl;
    }

    public void setSandboxUrl(String sandboxUrl) {
        this.sandboxUrl = sandboxUrl;
    }

    public String getSimulationUrl() {
        return simulationUrl;
    }

    public void setSimulationUrl(String simulationUrl) {
        this.simulationUrl = simulationUrl;
    }

    public String getProductionUrl() {
        return productionUrl;
    }

    public void setProductionUrl(String productionUrl) {
        this.productionUrl = productionUrl;
    }

    public String getEncryptionKey() {
        return encryptionKey;
    }

    public void setEncryptionKey(String encryptionKey) {
        this.encryptionKey = encryptionKey;
    }

    public String resolveBaseUrl(ZatcaEnvironment targetEnv) {
        ZatcaEnvironment env = targetEnv != null ? targetEnv : this.environment;
        return switch (env) {
            case SIMULATION -> simulationUrl;
            case PRODUCTION -> productionUrl;
            case SANDBOX -> sandboxUrl;
        };
    }
}
