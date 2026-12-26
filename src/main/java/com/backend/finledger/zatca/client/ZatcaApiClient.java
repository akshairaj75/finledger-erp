package com.backend.finledger.zatca.client;

import com.backend.finledger.common.BusinessException;
import com.backend.finledger.zatca.config.ZatcaProperties;
import com.backend.finledger.zatca.entity.ZatcaEnvironment;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * REST client for ZATCA Fatoora Phase 2 APIs (/compliance, /compliance/invoices,
 * /production/csids, /invoices/clearance/single, /invoices/reporting/single).
 */
@Service
public class ZatcaApiClient {

    private static final Logger log = LoggerFactory.getLogger(ZatcaApiClient.class);

    private final ZatcaProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public record CsidResponse(
            String requestId,
            String binarySecurityToken,
            String secret,
            String dispositionMessage
    ) {}

    public ZatcaApiClient(ZatcaProperties properties) {
        this.properties = properties;
        this.objectMapper = new ObjectMapper();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) Duration.ofSeconds(10).toMillis());
        requestFactory.setReadTimeout((int) Duration.ofSeconds(30).toMillis());
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader("Accept", MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader("Accept-Version", "V2")
                .defaultHeader("Accept-Language", "en")
                .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    public CsidResponse requestComplianceCsid(ZatcaEnvironment env, String otp, String csrBase64) {
        String url = properties.resolveBaseUrl(env) + "/compliance";
        try {
            String body = restClient.post()
                    .uri(url)
                    .header("OTP", otp)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("csr", csrBase64))
                    .retrieve()
                    .body(String.class);
            return parseCsidResponse(body);
        } catch (RestClientResponseException ex) {
            String errBody = ex.getResponseBodyAsString();
            log.warn("ZATCA API error on POST {} -> status={}, body={}", url, ex.getStatusCode(), errBody);
            throw new BusinessException("ZATCA_COMPLIANCE_ERROR",
                    "ZATCA /compliance failed (" + ex.getStatusCode() + "): "
                            + (errBody != null && !errBody.isBlank() ? errBody : ex.getMessage()));
        }
    }

    public ZatcaSubmissionResult submitComplianceInvoice(
            ZatcaEnvironment env,
            String complianceCsid,
            String complianceSecret,
            String invoiceHashBase64,
            String uuid,
            String invoiceXmlBase64
    ) {
        String url = properties.resolveBaseUrl(env) + "/compliance/invoices";
        return postInvoicePayload(url, complianceCsid, complianceSecret, null,
                invoiceHashBase64, uuid, invoiceXmlBase64);
    }

    public CsidResponse requestProductionCsid(
            ZatcaEnvironment env,
            String complianceCsid,
            String complianceSecret,
            String complianceRequestId
    ) {
        String url = properties.resolveBaseUrl(env) + "/production/csids";
        try {
            String body = restClient.post()
                    .uri(url)
                    .header("Authorization", basicAuth(complianceCsid, complianceSecret))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("compliance_request_id", complianceRequestId))
                    .retrieve()
                    .body(String.class);
            return parseCsidResponse(body);
        } catch (RestClientResponseException ex) {
            String errBody = ex.getResponseBodyAsString();
            log.warn("ZATCA API error on POST {} -> status={}, body={}", url, ex.getStatusCode(), errBody);
            throw new BusinessException("ZATCA_PRODUCTION_CSID_ERROR",
                    "ZATCA /production/csids failed (" + ex.getStatusCode() + "): "
                            + (errBody != null && !errBody.isBlank() ? errBody : ex.getMessage()));
        }
    }

    public CsidResponse renewProductionCsid(
            ZatcaEnvironment env,
            String currentProductionCsid,
            String currentProductionSecret,
            String otp,
            String newCsrBase64
    ) {
        String url = properties.resolveBaseUrl(env) + "/production/csids";
        try {
            String body = restClient.patch()
                    .uri(url)
                    .header("Authorization", basicAuth(currentProductionCsid, currentProductionSecret))
                    .header("OTP", otp)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("csr", newCsrBase64))
                    .retrieve()
                    .body(String.class);
            return parseCsidResponse(body);
        } catch (RestClientResponseException ex) {
            String errBody = ex.getResponseBodyAsString();
            log.warn("ZATCA API error on PATCH {} -> status={}, body={}", url, ex.getStatusCode(), errBody);
            throw new BusinessException("ZATCA_RENEW_CSID_ERROR",
                    "ZATCA PATCH /production/csids failed (" + ex.getStatusCode() + "): "
                            + (errBody != null && !errBody.isBlank() ? errBody : ex.getMessage()));
        }
    }

    public ZatcaSubmissionResult clearStandardInvoice(
            ZatcaEnvironment env,
            String productionCsid,
            String productionSecret,
            String invoiceHashBase64,
            String uuid,
            String invoiceXmlBase64
    ) {
        String url = properties.resolveBaseUrl(env) + "/invoices/clearance/single";
        return postInvoicePayload(url, productionCsid, productionSecret, "1",
                invoiceHashBase64, uuid, invoiceXmlBase64);
    }

    public ZatcaSubmissionResult reportSimplifiedInvoice(
            ZatcaEnvironment env,
            String productionCsid,
            String productionSecret,
            String invoiceHashBase64,
            String uuid,
            String invoiceXmlBase64
    ) {
        String url = properties.resolveBaseUrl(env) + "/invoices/reporting/single";
        return postInvoicePayload(url, productionCsid, productionSecret, null,
                invoiceHashBase64, uuid, invoiceXmlBase64);
    }

    public ZatcaSubmissionResult parseSubmissionResponse(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode vr = root.path("validationResults");
            String status = vr.path("status").asText("ERROR");

            List<String> warnings = extractMessages(vr.path("warningMessages"));
            List<String> errors = extractMessages(vr.path("errorMessages"));

            String clearanceStatus = root.path("clearanceStatus").asText(null);
            String reportingStatus = root.path("reportingStatus").asText(null);
            String clearedInvoice = root.path("clearedInvoice").asText(null);

            return new ZatcaSubmissionResult(
                    status,
                    clearanceStatus,
                    reportingStatus,
                    clearedInvoice,
                    warnings,
                    errors,
                    rawJson
            );
        } catch (Exception ex) {
            return new ZatcaSubmissionResult(
                    "ERROR",
                    null,
                    null,
                    null,
                    List.of(),
                    List.of("Failed to parse ZATCA response: " + ex.getMessage()),
                    rawJson
            );
        }
    }

    private ZatcaSubmissionResult postInvoicePayload(
            String url,
            String username,
            String secret,
            String clearanceHeader,
            String invoiceHashBase64,
            String uuid,
            String invoiceXmlBase64
    ) {
        Map<String, String> payload = Map.of(
                "invoiceHash", invoiceHashBase64,
                "uuid", uuid,
                "invoice", invoiceXmlBase64
        );
        try {
            RestClient.RequestBodySpec spec = restClient.post()
                    .uri(url)
                    .header("Authorization", basicAuth(username, secret))
                    .contentType(MediaType.APPLICATION_JSON);
            if (clearanceHeader != null) {
                spec = spec.header("Clearance-Status", clearanceHeader);
            }
            String responseBody = spec.body(payload).retrieve().body(String.class);
            return parseSubmissionResponse(responseBody);
        } catch (RestClientResponseException ex) {
            String errBody = ex.getResponseBodyAsString();
            log.warn("ZATCA API error on POST {} -> status={}, body={}", url, ex.getStatusCode(), errBody);
            if (errBody != null && !errBody.isBlank()) {
                return parseSubmissionResponse(errBody);
            }
            return new ZatcaSubmissionResult(
                    "ERROR", null, null, null, List.of(),
                    List.of("HTTP " + ex.getStatusCode() + ": " + ex.getMessage()),
                    null
            );
        }
    }

    private CsidResponse parseCsidResponse(String json) {
        try {
            JsonNode root = objectMapper.readTree(json);
            return new CsidResponse(
                    root.path("requestID").asText(null),
                    root.path("binarySecurityToken").asText(null),
                    root.path("secret").asText(null),
                    root.path("dispositionMessage").asText(null)
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse ZATCA CSID response", ex);
        }
    }

    private static List<String> extractMessages(JsonNode arrayNode) {
        List<String> msgs = new ArrayList<>();
        if (arrayNode != null && arrayNode.isArray()) {
            for (JsonNode item : arrayNode) {
                String code = item.path("code").asText("");
                String msg = item.path("message").asText("");
                msgs.add(code.isBlank() ? msg : (code + ": " + msg));
            }
        }
        return msgs;
    }

    private static String basicAuth(String username, String secret) {
        String creds = (username != null ? username : "") + ":" + (secret != null ? secret : "");
        return "Basic " + Base64.getEncoder().encodeToString(creds.getBytes(StandardCharsets.UTF_8));
    }
}
