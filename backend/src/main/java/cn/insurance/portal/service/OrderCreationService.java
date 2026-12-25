package cn.insurance.portal.service;

import cn.insurance.portal.dao.OrderDao;
import cn.insurance.portal.dao.ProductDao;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;

/** 建单落库：创建 DRAFT 订单并写入客户、方案、发票子表。 */
@Service
public class OrderCreationService {
    private final ObjectMapper json;
    private final ProductDao productDao;
    private final OrderDao orderDao;

    public OrderCreationService(ObjectMapper json, ProductDao productDao, OrderDao orderDao) {
        this.json = json;
        this.productDao = productDao;
        this.orderDao = orderDao;
    }

    private String serialize(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("订单数据序列化失败", e);
        }
    }

    @Transactional
    public String create(String product, String type, String planId, String mode, String customerType, Map<String,Object> lookup) {
        var plans = productDao.findPlanByIdAndType(planId, type);
        if (plans.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "方案不属于当前产品类别或已停用");
        }
        var selected = new ArrayList<Map<String,Object>>();
        for (var c : productDao.findRequiredCoverages(planId)) {
            CoverageConfig.normalize(c, json);
            if (Boolean.TRUE.equals(c.get("REQUIRED"))) selected.add(c);
        }
        for (var c : selected) { c.put("ID", c.get("ID").toString()); c.remove("DETAIL"); }
        BigDecimal total = BigDecimal.ZERO;
        for (var c : selected) {
            total = total.add(new BigDecimal(c.get("PREMIUM").toString()));
        }
        @SuppressWarnings("unchecked")
        var customer = (Map<String,Object>) lookup.get("customer");
        @SuppressWarnings("unchecked")
        var applicant = (Map<String,Object>) customer.get("applicant");
        @SuppressWarnings("unchecked")
        var subject = (Map<String,Object>) lookup.get("subject");
        String contractNo = Objects.toString(subject.get("contractNo"), "").trim();
        if (!contractNo.isEmpty()) {
            String existing = existingDraft(contractNo, product, type, mode, customerType, applicant);
            if (existing != null) return existing;
        }
        String id;
        try { id = orderDao.insertInsuranceOrder(product, type, mode, contractNo, total); }
        catch (org.springframework.dao.DuplicateKeyException e) {
            String existing = existingDraft(contractNo, product, type, mode, customerType, applicant);
            if (existing != null) return existing;
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该融资合同已有有效订单");
        }
        Map<String,Object> customerDetail = new LinkedHashMap<>(customer);
        Map<String,Object> insured = new LinkedHashMap<>();
        for (String key : List.of("name", "certificateNo", "address")) insured.put(key, Objects.toString(applicant.get(key), ""));
        customerDetail.put("insuredPersons", List.of(insured));
        customerDetail.put("subject", subject);
        orderDao.insertOrderCustomer(id, customerType, (String) applicant.get("name"), serialize(customerDetail), mode.equals("authorized") ? serialize(lookup) : null);
        orderDao.insertOrderPlan(id, planId, (String) plans.get(0).get("NAME"), total, serialize(Map.of("schemaVersion", 1, "coverages", selected)));
        Object invoiceSource = lookup.get("invoice");
        String email = invoiceSource instanceof Map<?,?> details ? Objects.toString(details.get("email"), "") : "";
        orderDao.insertOrderInvoice(id, serialize(InvoiceData.fromApplicant(applicant, "NORMAL", email)));
        return id;
    }

    private String existingDraft(String contract, String product, String type, String mode, String customerType, Map<String,Object> applicant) {
        var rows = orderDao.lockActiveContract(contract);
        if (rows.isEmpty()) return null;
        var row = rows.get(0);
        if (!"DRAFT".equals(row.get("STATUS"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "该融资合同已有订单，当前状态不支持修改订单");
        try {
            var stored = json.readTree(Objects.toString(row.get("DETAIL"), "{}"));
            var existing = stored.path("applicant");
            if (!product.equals(Objects.toString(row.get("PRODUCT_ID"))) || !type.equals(Objects.toString(row.get("PRODUCT_TYPE_ID")))
                || !mode.equals(row.get("ENTRY_MODE")) || !customerType.equals(row.get("CUSTOMER_TYPE"))
                || !Objects.toString(applicant.get("name"), "").equals(existing.path("name").asText())
                || !Objects.toString(applicant.get("certificateNo"), "").equals(existing.path("certificateNo").asText()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "该融资合同已有有效订单，请联系工作人员");
            return Objects.toString(row.get("ID"));
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "订单数据读取失败"); }
    }
}
