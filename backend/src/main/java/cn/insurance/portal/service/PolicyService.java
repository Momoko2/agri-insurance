package cn.insurance.portal.service;

import cn.insurance.portal.UnderwritingGateway;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/** Local mock issuance and session-scoped policy reads. No real insurer callback is exposed here. */
@Service
public class PolicyService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final UnderwritingGateway gateway;
    private final OrderAccess access;

    public PolicyService(JdbcTemplate db, ObjectMapper json, UnderwritingGateway gateway, OrderAccess access) {
        this.db = db; this.json = json; this.gateway = gateway; this.access = access;
    }

    private Map<String,Object> parse(Object value) {
        try { return json.readValue(Objects.toString(value, "{}"), new TypeReference<Map<String,Object>>() {}); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "订单或保单数据读取失败"); }
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "保单数据保存失败"); }
    }

    private Map<String,Object> orderData(String id) {
        var rows = db.queryForList("SELECT o.status,o.total_premium,o.contract_no,o.extra,p.name AS product_name,c.detail AS customer_detail,pl.plan_name,pl.detail AS plan_detail,i.detail AS invoice_detail FROM insurance_order o JOIN product p ON p.id=o.product_id JOIN order_customer c ON c.order_id=o.id JOIN order_plan pl ON pl.order_id=o.id JOIN order_invoice i ON i.order_id=o.id WHERE o.id=?", id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
        Map<String,Object> row = rows.get(0);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("orderId", access.publicId(id)); result.put("status", row.get("STATUS")); result.put("premium", row.get("TOTAL_PREMIUM"));
        result.put("contractNo", Objects.toString(row.get("CONTRACT_NO"), ""));
        result.put("productName", row.get("PRODUCT_NAME")); result.put("planName", row.get("PLAN_NAME"));
        result.put("customer", parse(row.get("CUSTOMER_DETAIL"))); result.put("plan", parse(row.get("PLAN_DETAIL")));
        result.put("invoice", parse(row.get("INVOICE_DETAIL")));
        return result;
    }

    public Map<String,Object> completion(String id, String contractNo) {
        access.require(id, contractNo, false);
        Map<String,Object> result = orderData(id);
        if (!List.of("WAITING_PAYMENT", "COMPLETED").contains(result.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "订单尚未提交核保");
        var policies = db.queryForList("SELECT id,policy_no,detail FROM policy WHERE order_id=?", id);
        if (!policies.isEmpty()) {
            Map<String,Object> row = policies.get(0);
            var endorsements = db.queryForList("SELECT latest_policy_detail FROM policy_endorsement WHERE policy_id=? ORDER BY version_no DESC, received_at DESC, id DESC", row.get("ID"));
            Map<String,Object> policy;
            if (!endorsements.isEmpty()) {
                policy = parse(endorsements.get(0).get("LATEST_POLICY_DETAIL"));
            } else {
                policy = new LinkedHashMap<>(result);
                Map<String,Object> stored = parse(row.get("DETAIL"));
                for (String key : List.of("documents", "insurer", "coinsured", "mock")) {
                    if (stored.containsKey(key)) policy.put(key, stored.get(key));
                }
                policy.put("policyNo", row.get("POLICY_NO"));
            }
            // 历史模拟文件地址曾使用内部数字 ID；仅改写本站模拟接口，不改写外部文件链接。
            if (policy.get("documents") instanceof Map<?,?> original) {
                Map<String,Object> documents = new LinkedHashMap<>();
                for (var entry : original.entrySet()) {
                    String kind = Objects.toString(entry.getKey());
                    Object value = entry.getValue();
                    if (List.of("policy", "invoice").contains(kind) && value instanceof Map<?,?> doc) {
                        Map<String,Object> copy = new LinkedHashMap<>();
                        doc.forEach((k, v) -> copy.put(Objects.toString(k), v));
                        String key = kind + "Url";
                        if (Objects.equals(copy.get(key), "/api/v1/orders/" + id + "/documents/" + kind))
                            copy.put(key, "/api/v1/orders/" + access.publicId(id) + "/documents/" + kind);
                        value = copy;
                    }
                    documents.put(kind, value);
                }
                policy.put("documents", documents);
            }
            result.put("policy", policy);
        }
        var extra = db.queryForObject("SELECT extra FROM insurance_order WHERE id=?", String.class, id);
        result.put("mockEnabled", gateway.isMockEnabled() && Boolean.TRUE.equals(parse(extra).get("mock")));
        return result;
    }

    @Transactional
    public Map<String,Object> simulateIssuance(String id, String contractNo) {
        access.require(id, contractNo, false);
        if (!gateway.isMockEnabled()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "接口不存在");
        var locked = db.queryForList("SELECT status,extra FROM insurance_order WHERE id=? FOR UPDATE", id);
        if (locked.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
        Map<String,Object> row = locked.get(0);
        if (!Boolean.TRUE.equals(parse(row.get("EXTRA")).get("mock"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅模拟订单可模拟出单");
        if ("COMPLETED".equals(row.get("STATUS"))) return completion(id, contractNo);
        if (!"WAITING_PAYMENT".equals(row.get("STATUS"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "当前订单不能模拟出单");
        Map<String,Object> snapshot = orderData(id);
        snapshot.put("status", "COMPLETED");
        String policyNo = "MOCK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
        snapshot.put("policyNo", policyNo);
        snapshot.put("insurer", "华泰财产保险有限公司（模拟）");
        snapshot.put("coinsured", "江苏法巴农科设备金融租赁有限公司（演示）");
        snapshot.put("mock", true);
        String label = "【本地模拟文件，仅供测试，不是真实保单或发票】\r\n";
        String policyDocument = label + encode(snapshot);
        String invoiceDocument = label + encode(Map.of("policyNo", policyNo, "premium", snapshot.get("premium"), "invoice", snapshot.get("invoice")));
        Map<String,Object> policyDetail = new LinkedHashMap<>();
        policyDetail.put("insurer", snapshot.get("insurer"));
        policyDetail.put("coinsured", snapshot.get("coinsured"));
        policyDetail.put("mock", true);
        policyDetail.put("documents", Map.of(
            "policy", Map.of("policyUrl", "/api/v1/orders/" + access.publicId(id) + "/documents/policy", "content", policyDocument),
            "invoice", Map.of("invoiceUrl", "/api/v1/orders/" + access.publicId(id) + "/documents/invoice", "content", invoiceDocument)));
        db.update("INSERT INTO policy(order_id,policy_no,status,detail,current_version) VALUES(?,?,?,?,?)", id, policyNo, "ISSUED", encode(policyDetail), 1);
        if (db.update("UPDATE insurance_order SET status='COMPLETED',updated_at=? WHERE id=? AND status='WAITING_PAYMENT'", java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), id) != 1) throw new IllegalStateException("order state changed");
        return completion(id, contractNo);
    }

    public String document(String id, String kind, String contractNo) {
        Map<String,Object> completion = completion(id, contractNo);
        if (!(completion.get("policy") instanceof Map<?,?> policy)) throw new ResponseStatusException(HttpStatus.CONFLICT, "保单尚未生成");
        if (!List.of("policy", "invoice").contains(kind)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文件不存在");
        if (!(policy.get("documents") instanceof Map<?,?> documents))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found");
        Object document = documents.get(kind);
        if (document instanceof String content) return content;
        if (document instanceof Map<?,?> item && item.get("content") instanceof String content) return content;
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found");
    }
}
