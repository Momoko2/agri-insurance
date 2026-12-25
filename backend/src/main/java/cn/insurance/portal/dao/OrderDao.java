package cn.insurance.portal.dao;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.jdbc.support.GeneratedKeyHolder;

/** 订单主表及子表（order_customer / order_plan / order_invoice）的统一查询与更新入口。 */
@Repository
public class OrderDao {
    private final JdbcTemplate db;

    public OrderDao(JdbcTemplate db) { this.db = db; }

    public List<Map<String,Object>> findAccess(String id) {
        return db.queryForList("SELECT id,order_uuid,entry_mode,status,contract_no FROM insurance_order WHERE id=?", id);
    }

    public List<Map<String,Object>> findByUuid(String uuid) {
        return db.queryForList("SELECT id FROM insurance_order WHERE order_uuid=?", uuid);
    }

    public List<Map<String,Object>> lockActiveContract(String contractNo) {
        return db.queryForList("SELECT o.id,o.status,o.product_id,o.product_type_id,o.entry_mode,c.customer_type,c.detail FROM insurance_order o JOIN order_customer c ON c.order_id=o.id WHERE o.active_contract=? FOR UPDATE", contractNo);
    }

    public int cancelDraft(String id) {
        return db.update("UPDATE insurance_order SET status='CANCELLED',active_contract=NULL,updated_at=? WHERE id=? AND status='DRAFT'", now(), id);
    }

    public List<Map<String,Object>> findIssuedForLink(String product, String type, String contract, String name) {
        return db.queryForList("SELECT o.id,c.detail FROM insurance_order o JOIN order_customer c ON c.order_id=o.id JOIN policy p ON p.order_id=o.id WHERE o.product_id=? AND o.product_type_id=? AND o.contract_no=? AND o.entry_mode='authorized' AND o.status='COMPLETED' AND p.status='ISSUED' AND c.customer_name=? ORDER BY o.id DESC", product, type, contract, name);
    }

    /** 录入页回显：订单与客户、方案、发票子表联查（仅 DRAFT 状态）。 */
    public List<Map<String,Object>> findApplicationById(String orderId) {
        return db.queryForList(
            "SELECT o.product_id,o.product_type_id,o.entry_mode,c.detail AS CUSTOMER_DETAIL,c.source_snapshot,pl.plan_id,pl.detail AS PLAN_DETAIL,i.detail AS INVOICE_DETAIL "
            + "FROM insurance_order o INNER JOIN order_customer c ON c.order_id=o.id INNER JOIN order_plan pl ON pl.order_id=o.id INNER JOIN order_invoice i ON i.order_id=o.id "
            + "WHERE o.id=? AND o.status='DRAFT'",
            orderId);
    }

    /** 行锁读取订单的方案校验字段（须在事务内调用）。 */
    public Map<String,Object> lockOrderForPlanCheck(String orderId) {
        return db.queryForMap("SELECT status,product_type_id,entry_mode,contract_no FROM insurance_order WHERE id=? FOR UPDATE", orderId);
    }

    /** 行锁读取订单状态与上游响应缓存（须在事务内调用）。 */
    public Map<String,Object> lockStatusAndExtra(String orderId) {
        return db.queryForMap("SELECT status,extra FROM insurance_order WHERE id=? FOR UPDATE", orderId);
    }

    /** 读取授权模式的客户信息原始快照。 */
    public String findSourceSnapshot(String orderId) {
        return db.queryForObject("SELECT source_snapshot FROM order_customer WHERE order_id=?", String.class, orderId);
    }

    public void updateCustomerDetail(String orderId, String customerName, String detail) {
        db.update("UPDATE order_customer SET customer_name=?,detail=? WHERE order_id=?", customerName, detail, orderId);
    }

    public void deleteOrderPlans(String orderId) {
        db.update("DELETE FROM order_plan WHERE order_id=?", orderId);
    }

    public void insertOrderPlan(String orderId, String planId, String planName, BigDecimal totalPremium, String detail) {
        db.update("INSERT INTO order_plan(order_id,plan_id,plan_name,total_premium,detail) VALUES(?,?,?,?,?)", orderId, planId, planName, totalPremium, detail);
    }

    public void updateOrderPlan(String orderId, String planId, String planName, BigDecimal totalPremium, String detail) {
        if (db.update("UPDATE order_plan SET plan_id=?,plan_name=?,total_premium=?,detail=? WHERE order_id=?", planId, planName, totalPremium, detail, orderId) != 1) throw new IllegalStateException("Missing order plan");
    }

    public void deleteOrderInvoice(String orderId) {
        db.update("DELETE FROM order_invoice WHERE order_id=?", orderId);
    }

    public void insertOrderInvoice(String orderId, String detail) {
        db.update("INSERT INTO order_invoice(order_id,detail) VALUES(?,?)", orderId, detail);
    }

    public void updateOrderInvoice(String orderId, String detail) {
        if (db.update("UPDATE order_invoice SET detail=? WHERE order_id=?", detail, orderId) != 1) throw new IllegalStateException("Missing order invoice");
    }

    public void updateContractAndPremium(String orderId, String contractNo, BigDecimal totalPremium) {
        db.update("UPDATE insurance_order SET contract_no=?,active_contract=?,total_premium=?,updated_at=? WHERE id=?", contractNo, contractNo, totalPremium, now(), orderId);
    }

    /** 订单是否处于可发送验证码的 DRAFT 状态。 */
    public int countDraftOrder(String orderId) {
        Integer count = db.queryForObject(
            "SELECT COUNT(*) FROM insurance_order WHERE id=? AND status='DRAFT'", Integer.class, orderId);
        return count == null ? 0 : count;
    }

    /** 核保提交后进入待支付前置状态。 */
    public void updateToSubmitting(String orderId) {
        db.update("UPDATE insurance_order SET status='SUBMITTING',updated_at=? WHERE id=?", now(), orderId);
    }

    /** 组装核保上报 payload 所需的订单主表字段。 */
    public Map<String,Object> findOrderForUnderwriting(String orderId) {
        return db.queryForMap("SELECT product_id,product_type_id,contract_no,total_premium FROM insurance_order WHERE id=?", orderId);
    }

    public String findCustomerDetail(String orderId) {
        return db.queryForObject("SELECT detail FROM order_customer WHERE order_id=?", String.class, orderId);
    }

    public String findInvoiceDetail(String orderId) {
        return db.queryForObject("SELECT detail FROM order_invoice WHERE order_id=?", String.class, orderId);
    }

    public Map<String,Object> findOrderPlanRow(String orderId) {
        return db.queryForMap("SELECT plan_id,plan_name,total_premium,detail FROM order_plan WHERE order_id=?", orderId);
    }

    /** 仅当订单处于 SUBMITTING 时落库上游响应并流转到 WAITING_PAYMENT，返回受影响行数。 */
    public int markWaitingPayment(String orderId, String extra) {
        return db.update(
            "UPDATE insurance_order SET status='WAITING_PAYMENT',extra=?,updated_at=? WHERE id=? AND status='SUBMITTING'",
            extra, now(), orderId);
    }

    /** 仅当订单处于 SUBMITTING 时回退状态，返回受影响行数。 */
    public int revertFromSubmitting(String orderId, String status) {
        return db.update(
            "UPDATE insurance_order SET status=?,active_contract=CASE WHEN ?='FAILED' THEN NULL ELSE active_contract END,updated_at=? WHERE id=? AND status='SUBMITTING'",
            status, status, now(), orderId);
    }

    /** 订单状态概要（前端轮询用）。 */
    public Map<String,Object> findOrderSummary(String orderId) {
        return db.queryForMap("SELECT id,status,total_premium FROM insurance_order WHERE id=?", orderId);
    }

    private String now() { return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")); }

    public String insertInsuranceOrder(String productId, String typeId, String entryMode, String contractNo, BigDecimal totalPremium) {
        var keys = new GeneratedKeyHolder();
        String createdAt = now();
        db.update(connection -> {
            var statement = connection.prepareStatement(
                "INSERT INTO insurance_order(product_id,product_type_id,entry_mode,contract_no,status,total_premium,created_at,updated_at,active_contract,order_uuid) VALUES(?,?,?,?,?,?,?,?,?,?)",
                new String[]{"id"});
            statement.setLong(1, Long.parseLong(productId));
            statement.setString(2, typeId);
            statement.setString(3, entryMode);
            statement.setString(4, contractNo);
            statement.setString(5, "DRAFT");
            statement.setBigDecimal(6, totalPremium);
            statement.setString(7, createdAt);
            statement.setString(8, createdAt);
            statement.setString(9, contractNo == null || contractNo.isBlank() ? null : contractNo);
            statement.setString(10, java.util.UUID.randomUUID().toString());
            return statement;
        }, keys);
        if (keys.getKey() == null) throw new IllegalStateException("????????");
        return keys.getKey().toString();
    }

    public void insertOrderCustomer(String orderId, String customerType, String customerName, String detail, String sourceSnapshot) {
        db.update(
            "INSERT INTO order_customer(order_id,customer_type,customer_name,detail,source_snapshot) VALUES(?,?,?,?,?)",
            orderId, customerType, customerName, detail, sourceSnapshot);
    }
}

