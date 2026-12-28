package com.backend.finledger.audit;

import com.backend.finledger.audit.entity.AuditAction;
import com.backend.finledger.audit.entity.AuditLog;
import com.backend.finledger.audit.repository.AuditLogRepository;
import com.backend.finledger.common.ApplicationContextProvider;
import com.backend.finledger.company.entity.Company;
import com.backend.finledger.security.CurrentUser;
import com.backend.finledger.security.UserPrincipal;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Persistence;
import jakarta.persistence.PersistenceUtil;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PostUpdate;
import jakarta.persistence.PreRemove;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * JPA entity listener to automatically capture actions
 * (CREATE, UPDATE, DELETE, POST, VOID, APPROVE, REJECT, CONVERT)
 * with before/after JSON snapshots.
 */
public class AuditEntityListener {

    private static final Logger log = LoggerFactory.getLogger(AuditEntityListener.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private static final int MAX_PRE_IMAGE_CACHE = 512;
    private static final ThreadLocal<Map<Object, String>> PRE_IMAGE_CACHE =
            ThreadLocal.withInitial(IdentityHashMap::new);
    private static final Set<String> SENSITIVE_FIELDS = Set.of(
            "passwordhash", "password", "tokenhash", "secret", "accesstoken", "refreshtoken"
    );
    private static final Set<String> IGNORED_FIELDS = Set.of(
            "id", "version", "createdat", "updatedat", "createdby", "updatedby", "companyid",
            "zatcasignedxml", "zatcaqrcode"
    );
    private static final Set<String> EXCLUDED_ENTITIES = Set.of(
            "AuditLog", "NumberSeries", "RefreshToken", "UserSession",
            "InvoiceLine", "BillLine", "QuotationLine", "DeliveryNoteLine",
            "JournalLine", "ExpenseLine", "ReceiptAllocation", "PaymentAllocation",
            "StockAdjustmentLine", "StockTransferLine", "StockBalance",
            "StockReservation", "StockMovement", "BankStatementLine",
            "BankReconciliationMatch"
    );
    private static final ThreadLocal<AuditAction> ACTION_OVERRIDE = new ThreadLocal<>();

    private static boolean isExcluded(Object entity) {
        if (entity == null || entity instanceof AuditLog) {
            return true;
        }
        String simpleName = entity.getClass().getSimpleName();
        int proxyIdx = simpleName.indexOf("$HibernateProxy");
        if (proxyIdx > 0) {
            simpleName = simpleName.substring(0, proxyIdx);
        }
        return EXCLUDED_ENTITIES.contains(simpleName);
    }

    public static void setActionOverride(AuditAction action) {
        ACTION_OVERRIDE.set(action);
    }

    public static void clearActionOverride() {
        ACTION_OVERRIDE.remove();
    }

    /**
     * Clears all ThreadLocal audit state for the current thread.
     * Must be invoked at request boundaries to prevent pooled worker-thread leaks.
     */
    public static void clear() {
        PRE_IMAGE_CACHE.remove();
        ACTION_OVERRIDE.remove();
    }

    private static void cachePreImage(Object entity) {
        Map<Object, String> cache = PRE_IMAGE_CACHE.get();
        if (cache.size() >= MAX_PRE_IMAGE_CACHE) {
            cache.clear();
        }
        cache.put(entity, toJson(entity));
    }

    @PostLoad
    public void onPostLoad(Object entity) {
        if (isExcluded(entity)) {
            return;
        }
        try {
            cachePreImage(entity);
        } catch (Exception e) {
            log.trace("Could not capture pre-image for audit: {}", e.getMessage());
        }
    }

    @PostPersist
    public void onPostPersist(Object entity) {
        if (isExcluded(entity)) {
            return;
        }
        try {
            AuditAction action = ACTION_OVERRIDE.get() != null ? ACTION_OVERRIDE.get() : AuditAction.CREATE;
            recordAudit(entity, action, null, toJson(entity));
        } catch (Exception e) {
            log.error("Failed to capture audit log on CREATE for {}: {}", entity.getClass().getSimpleName(),
                    e.getMessage());
        } finally {
            ACTION_OVERRIDE.remove();
        }
    }

    @PostUpdate
    public void onPostUpdate(Object entity) {
        if (isExcluded(entity)) {
            return;
        }
        try {
            Map<Object, String> cache = PRE_IMAGE_CACHE.get();
            String oldJson = cache.remove(entity);
            if (cache.isEmpty()) {
                PRE_IMAGE_CACHE.remove();
            }
            Map<String, Object> newSnapshot = extractEntityScalarSnapshot(entity);
            String newJson = OBJECT_MAPPER.writeValueAsString(newSnapshot);

            Map<String, Object> oldSnapshot = parseSnapshotMap(oldJson);
            if (oldSnapshot != null && oldSnapshot.equals(newSnapshot)) {
                // Skip no-op updates where only ignored technical fields changed
                return;
            }

            AuditAction action = ACTION_OVERRIDE.get();
            if (action == null) {
                action = detectActionFromState(oldSnapshot, newSnapshot);
            }

            recordAudit(entity, action, oldJson, newJson);
        } catch (Exception e) {
            log.error("Failed to capture audit log on UPDATE for {}: {}", entity.getClass().getSimpleName(),
                    e.getMessage());
        } finally {
            ACTION_OVERRIDE.remove();
        }
    }

    @PreRemove
    public void onPreRemove(Object entity) {
        if (isExcluded(entity)) {
            return;
        }
        try {
            cachePreImage(entity);
        } catch (Exception e) {
            log.trace("Could not capture pre-remove image for audit: {}", e.getMessage());
        }
    }

    @PostRemove
    public void onPostRemove(Object entity) {
        if (isExcluded(entity)) {
            return;
        }
        try {
            Map<Object, String> cache = PRE_IMAGE_CACHE.get();
            String oldJson = cache.remove(entity);
            if (cache.isEmpty()) {
                PRE_IMAGE_CACHE.remove();
            }
            AuditAction action = ACTION_OVERRIDE.get() != null ? ACTION_OVERRIDE.get() : AuditAction.DELETE;
            recordAudit(entity, action, oldJson, null);
        } catch (Exception e) {
            log.error("Failed to capture audit log on DELETE for {}: {}", entity.getClass().getSimpleName(),
                    e.getMessage());
        } finally {
            ACTION_OVERRIDE.remove();
        }
    }

    private AuditAction detectActionFromState(Map<String, Object> oldSnapshot, Map<String, Object> newSnapshot) {
        Object oldStatusObj = oldSnapshot != null ? oldSnapshot.get("status") : null;
        Object newStatusObj = newSnapshot != null ? newSnapshot.get("status") : null;
        String oldStatus = oldStatusObj != null ? oldStatusObj.toString().trim().toUpperCase(Locale.ROOT) : null;
        String newStatus = newStatusObj != null ? newStatusObj.toString().trim().toUpperCase(Locale.ROOT) : null;

        if (newStatus != null && !Objects.equals(oldStatus, newStatus)) {
            return switch (newStatus) {
                case "POSTED", "SENT", "DISPATCHED" -> AuditAction.POST;
                case "VOID", "VOIDED" -> AuditAction.VOID;
                case "APPROVED", "ACCEPTED" -> AuditAction.APPROVE;
                case "REJECTED" -> AuditAction.REJECT;
                case "CONVERTED", "INVOICED" -> AuditAction.CONVERT;
                default -> AuditAction.UPDATE;
            };
        }
        Object oldZatcaObj = oldSnapshot != null ? oldSnapshot.get("zatcaStatus") : null;
        Object newZatcaObj = newSnapshot != null ? newSnapshot.get("zatcaStatus") : null;
        String oldZatca = oldZatcaObj != null ? oldZatcaObj.toString().trim().toUpperCase(Locale.ROOT) : null;
        String newZatca = newZatcaObj != null ? newZatcaObj.toString().trim().toUpperCase(Locale.ROOT) : null;
        if ("REJECTED".equals(newZatca) && !Objects.equals(oldZatca, newZatca)) {
            return AuditAction.REJECT;
        }
        return AuditAction.UPDATE;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseSnapshotMap(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            Map<String, Object> raw = OBJECT_MAPPER.readValue(json, Map.class);
            Map<String, Object> filtered = new LinkedHashMap<>();
            raw.forEach((k, v) -> {
                String lower = k.toLowerCase(Locale.ROOT);
                if (!SENSITIVE_FIELDS.contains(lower) && !IGNORED_FIELDS.contains(lower) && v != null) {
                    filtered.put(k, v);
                }
            });
            return filtered;
        } catch (Exception e) {
            return null;
        }
    }

    private void recordAudit(Object entity, AuditAction action, String oldJson, String newJson) {
        Long entityId = extractId(entity);
        if (entityId == null) {
            entityId = 0L;
        }

        String entityName = entity.getClass().getSimpleName();
        Long companyId = extractCompanyId(entity);
        if (companyId == null) {
            log.warn("Skipping audit log for {} (id={}): unable to determine tenant companyId", entityName, entityId);
            return;
        }

        Long userId = resolveCurrentUserId();
        String ipAddress = resolveClientIp();

        saveAuditLog(companyId, userId, entityName, entityId, action, oldJson, newJson, ipAddress);
    }

    public static void logExplicitAction(Long companyId, Long userId, String entityName, Long entityId,
            AuditAction action, Object oldState, Object newState, String ipAddress) {
        String oldJson = oldState instanceof String ? (String) oldState : toJson(oldState);
        String newJson = newState instanceof String ? (String) newState : toJson(newState);
        saveAuditLog(companyId, userId, entityName, entityId, action, oldJson, newJson, ipAddress);
    }

    private static void saveAuditLog(Long companyId, Long userId, String entityName, Long entityId,
            AuditAction action, String oldJson, String newJson, String ipAddress) {
        JdbcTemplate jdbcTemplate = ApplicationContextProvider.getBean(JdbcTemplate.class);
        if (jdbcTemplate != null) {
            try {
                String sql = "INSERT INTO audit_logs (company_id, user_id, entity_name, entity_id, action, old_values, new_values, ip_address, created_at) "
                        +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
                jdbcTemplate.update(sql,
                        companyId,
                        userId,
                        entityName,
                        entityId,
                        action.name(),
                        oldJson,
                        newJson,
                        ipAddress,
                        new Timestamp(System.currentTimeMillis()));
                return;
            } catch (Exception e) {
                log.warn("JdbcTemplate insert for audit_log failed, attempting repository fallback: {}",
                        e.getMessage());
            }
        }

        AuditLogRepository repository = ApplicationContextProvider.getBean(AuditLogRepository.class);
        if (repository != null) {
            try {
                AuditLog logEntry = new AuditLog(companyId, userId, entityName, entityId, action, oldJson, newJson,
                        ipAddress);
                repository.save(logEntry);
            } catch (Exception e) {
                log.error("Failed to persist audit log: {}", e.getMessage());
            }
        }
    }

    private static String toJson(Object obj) {
        if (obj == null) {
            return null;
        }
        try {
            if (obj.getClass().isAnnotationPresent(Entity.class)) {
                return OBJECT_MAPPER.writeValueAsString(extractEntityScalarSnapshot(obj));
            }
            return OBJECT_MAPPER.writeValueAsString(obj);
        } catch (Exception e) {
            log.trace("JSON serialization error: {}", e.getMessage());
            String msg = e.getMessage() != null ? e.getMessage().replace("\"", "'") : "unknown";
            return "{\"error\":\"Serialization failed: " + msg + "\"}";
        }
    }

    private static Map<String, Object> extractEntityScalarSnapshot(Object entity) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        Class<?> current = entity.getClass();
        while (current != null && current != Object.class && !current.getName().contains("$HibernateProxy")) {
            for (Field field : current.getDeclaredFields()) {
                int mod = field.getModifiers();
                if (Modifier.isStatic(mod) || Modifier.isTransient(mod) || field.isSynthetic()) {
                    continue;
                }
                String fieldKey = field.getName().toLowerCase(Locale.ROOT);
                if (SENSITIVE_FIELDS.contains(fieldKey) || IGNORED_FIELDS.contains(fieldKey)) {
                    continue;
                }
                if (field.isAnnotationPresent(OneToMany.class)
                        || field.isAnnotationPresent(ManyToMany.class)
                        || field.isAnnotationPresent(ManyToOne.class)
                        || field.isAnnotationPresent(OneToOne.class)) {
                    continue;
                }
                if (Collection.class.isAssignableFrom(field.getType()) || Map.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object val = field.get(entity);
                    if (val != null) {
                        snapshot.putIfAbsent(field.getName(), val);
                    }
                } catch (Exception ignored) {
                }
            }
            current = current.getSuperclass();
        }
        return snapshot;
    }

    private Long extractId(Object entity) {
        return extractLongProperty(entity, "id", "getId");
    }

    private Long extractCompanyId(Object entity) {
        if (entity == null) {
            return null;
        }

        Long directCompanyId = extractLongProperty(entity, "companyId", "getCompanyId");
        if (directCompanyId != null) {
            return directCompanyId;
        }

        if (entity instanceof Company) {
            return extractId(entity);
        }

        // Resolve tenant via parent entity associations for child entities
        String[] parentGetters = {
                "getInvoice",
                "getBill",
                "getJournalEntry",
                "getReceipt",
                "getPayment",
                "getQuotation",
                "getExpense",
                "getAdjustment",
                "getTransfer",
                "getFiscalYear",
                "getBankStatement",
                "getBankAccount",
                "getItem",
                "getWarehouse"
        };

        PersistenceUtil persistenceUtil = Persistence.getPersistenceUtil();
        for (String getter : parentGetters) {
            Object parent = invokeGetterSafely(entity, getter, persistenceUtil);
            if (parent != null) {
                Long parentCompanyId = extractCompanyId(parent);
                if (parentCompanyId != null) {
                    return parentCompanyId;
                }
            }
        }

        // Resolve via parent FK column when lazy parent association is not loaded or not mapped
        Long fiscalYearId = extractLongProperty(entity, "fiscalYearId", "getFiscalYearId");
        if (fiscalYearId != null) {
            Long cid = resolveCompanyIdViaJdbc("SELECT company_id FROM fiscal_years WHERE id = ?", fiscalYearId);
            if (cid != null) {
                return cid;
            }
        }

        Long bankAccountId = extractLongProperty(entity, "bankAccountId", "getBankAccountId");
        if (bankAccountId != null) {
            Long cid = resolveCompanyIdViaJdbc("SELECT company_id FROM bank_accounts WHERE id = ?", bankAccountId);
            if (cid != null) {
                return cid;
            }
        }

        Long itemId = extractLongProperty(entity, "itemId", "getItemId");
        if (itemId != null) {
            Long cid = resolveCompanyIdViaJdbc("SELECT company_id FROM items WHERE id = ?", itemId);
            if (cid != null) {
                return cid;
            }
        }

        Long warehouseId = extractLongProperty(entity, "warehouseId", "getWarehouseId");
        if (warehouseId != null) {
            Long cid = resolveCompanyIdViaJdbc("SELECT company_id FROM warehouses WHERE id = ?", warehouseId);
            if (cid != null) {
                return cid;
            }
        }

        return CurrentUser.getPrincipal().map(UserPrincipal::getCompanyId).orElse(null);
    }

    private Object invokeGetterSafely(Object target, String methodName, PersistenceUtil persistenceUtil) {
        try {
            Method method = target.getClass().getMethod(methodName);
            Object res = method.invoke(target);
            if (res != null && persistenceUtil.isLoaded(res)) {
                return res;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private Long resolveCompanyIdViaJdbc(String sql, Long foreignKeyId) {
        try {
            JdbcTemplate jdbcTemplate = ApplicationContextProvider.getBean(JdbcTemplate.class);
            if (jdbcTemplate != null) {
                return jdbcTemplate.queryForObject(sql, Long.class, foreignKeyId);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private Long extractLongProperty(Object entity, String fieldName, String methodName) {
        try {
            Method method = entity.getClass().getMethod(methodName);
            Object res = method.invoke(entity);
            if (res instanceof Number num) {
                return num.longValue();
            }
        } catch (Exception ignored) {
        }

        try {
            Field field = getFieldAnywhere(entity.getClass(), fieldName);
            if (field != null) {
                field.setAccessible(true);
                Object val = field.get(entity);
                if (val instanceof Number num) {
                    return num.longValue();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String extractStatus(Object entity) {
        try {
            Method method = entity.getClass().getMethod("getStatus");
            Object res = method.invoke(entity);
            if (res != null) {
                return res.toString();
            }
        } catch (Exception ignored) {
        }

        try {
            Field field = getFieldAnywhere(entity.getClass(), "status");
            if (field != null) {
                field.setAccessible(true);
                Object val = field.get(entity);
                if (val != null) {
                    return val.toString();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private Field getFieldAnywhere(Class<?> clazz, String fieldName) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(fieldName);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private Long resolveCurrentUserId() {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof com.backend.finledger.security.UserPrincipal principal) {
                return principal.getId();
            }
            if (auth != null && auth.getPrincipal() instanceof Number num) {
                return num.longValue();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String resolveClientIp() {
        try {
            ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder
                    .getRequestAttributes();
            if (attributes != null) {
                HttpServletRequest request = attributes.getRequest();
                String xff = request.getHeader("X-Forwarded-For");
                if (xff != null && !xff.isBlank()) {
                    return xff.split(",")[0].trim();
                }
                return request.getRemoteAddr();
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
