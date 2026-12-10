package com.backend.finledger.zatca.config;

import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "finledger.zatca")
public class ZatcaProperties {

    private ZatcaEnvironment environment = ZatcaEnvironment.SANDBOX;
    private String sandboxUrl = "https://gw-fatoora.zatca.gov.sa/e-invoicing/developer-portal";
    private String simulationUrl = "https://gw-fatoora.zatca.gov.sa/e-invoicing/simulation";
    private String productionUrl = "https://gw-fatoora.zatca.gov.sa/e-invoicing/core";
    private String encryptionKey = "dev-32-byte-placeholder-key-1234";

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
