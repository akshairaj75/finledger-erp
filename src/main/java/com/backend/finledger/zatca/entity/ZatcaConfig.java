package com.backend.finledger.zatca.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "zatca_configs", uniqueConstraints = {
    @UniqueConstraint(name = "uk_zatca_configs_company", columnNames = {"company_id"})
})
public class ZatcaConfig {

    public static final String INITIAL_PIH =
            "NWZlY2ViNjZmZmM4NmYzOGQ5NTI3ODZjNmQ2OTZjNzljMmRiYzIzOWRkNGU5MWI0NjcyOWQ3M2EyN2ZiNTdlOQ==";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "environment", length = 20, nullable = false)
    private ZatcaEnvironment environment = ZatcaEnvironment.SANDBOX;

    @Column(name = "csr", columnDefinition = "TEXT")
    private String csr;

    @Column(name = "private_key_encrypted", columnDefinition = "TEXT")
    private String privateKeyEncrypted;

    @Column(name = "compliance_csid", columnDefinition = "TEXT")
    private String complianceCsid;

    @Column(name = "compliance_secret", columnDefinition = "TEXT")
    private String complianceSecret;

    @Column(name = "production_csid", columnDefinition = "TEXT")
    private String productionCsid;

    @Column(name = "production_secret", columnDefinition = "TEXT")
    private String productionSecret;

    @Column(name = "icv_counter", nullable = false)
    private Long icvCounter = 0L;

    @Column(name = "last_invoice_hash", length = 512, nullable = false)
    private String lastInvoiceHash = INITIAL_PIH;

    @Column(name = "onboarded_at")
    private Instant onboardedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getCompanyId() {
        return companyId;
    }

    public void setCompanyId(Long companyId) {
        this.companyId = companyId;
    }

    public ZatcaEnvironment getEnvironment() {
        return environment;
    }

    public void setEnvironment(ZatcaEnvironment environment) {
        this.environment = environment;
    }

    public String getCsr() {
        return csr;
    }

    public void setCsr(String csr) {
        this.csr = csr;
    }

    public String getPrivateKeyEncrypted() {
        return privateKeyEncrypted;
    }

    public void setPrivateKeyEncrypted(String privateKeyEncrypted) {
        this.privateKeyEncrypted = privateKeyEncrypted;
    }

    public String getComplianceCsid() {
        return complianceCsid;
    }

    public void setComplianceCsid(String complianceCsid) {
        this.complianceCsid = complianceCsid;
    }

    public String getComplianceSecret() {
        return complianceSecret;
    }

    public void setComplianceSecret(String complianceSecret) {
        this.complianceSecret = complianceSecret;
    }

    public String getProductionCsid() {
        return productionCsid;
    }

    public void setProductionCsid(String productionCsid) {
        this.productionCsid = productionCsid;
    }

    public String getProductionSecret() {
        return productionSecret;
    }

    public void setProductionSecret(String productionSecret) {
        this.productionSecret = productionSecret;
    }

    public Long getIcvCounter() {
        return icvCounter;
    }

    public void setIcvCounter(Long icvCounter) {
        this.icvCounter = icvCounter;
    }

    public String getLastInvoiceHash() {
        return lastInvoiceHash;
    }

    public void setLastInvoiceHash(String lastInvoiceHash) {
        this.lastInvoiceHash = lastInvoiceHash;
    }

    public Instant getOnboardedAt() {
        return onboardedAt;
    }

    public void setOnboardedAt(Instant onboardedAt) {
        this.onboardedAt = onboardedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
