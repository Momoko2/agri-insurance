package cn.insurance.portal.service;

import cn.insurance.portal.CustomerLookupGateway;
import cn.insurance.portal.UnderwritingGateway;
import cn.insurance.portal.SessionOrders;
import cn.insurance.portal.dao.OrderDao;
import cn.insurance.portal.dao.ProductDao;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** 投保流程业务逻辑：建单、录入回显、信息暂存、验证码、核保提交与状态流转。 */
@Service
public class OrderService {
    private final ObjectMapper json;
    private final boolean demo;
    private final ProductDao productDao;
    private final OrderDao orderDao;
    private final OrderAccess access;
    private final ProductService productService;
    private final CustomerLookupGateway gateway;
    private final OrderCreationService creation;
    private final UnderwritingGateway underwritingGateway;
    private final TransactionTemplate transactions;

    public OrderService(ObjectMapper json,
                        @Value("${app.demo-enabled:false}") boolean demo,
                        ProductDao productDao,
                        OrderDao orderDao,
                        OrderAccess access,
                        ProductService productService,
                        CustomerLookupGateway gateway,
                        OrderCreationService creation,
                        UnderwritingGateway underwritingGateway,
                        org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.json = json;
        this.demo = demo;
        this.productDao = productDao;
        this.orderDao = orderDao;
        this.access = access;
        this.productService = productService;
        this.gateway = gateway;
        this.creation = creation;
        this.underwritingGateway = underwritingGateway;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    private ResponseStatusException error(HttpStatus code, String message) { return new ResponseStatusException(code, message); }
    private String str(Object v) { return v == null ? "" : v.toString().trim(); }
    private String write(Object v) {
        try {
            return json.writeValueAsString(v);
        } catch (Exception e) {
            throw error(HttpStatus.BAD_REQUEST, "数据格式错误");
        }
    }
    private String required(Map<String,Object> m, String key) {
        String v = str(m.get(key));
        if (v.isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "请填写" + key);
        }
        return v;
    }

    private void requireNumericId(String value) {
        try {
            if (!value.matches("[1-9][0-9]*") || Long.parseLong(value) <= 0) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) { throw error(HttpStatus.BAD_REQUEST, "Invalid ID"); }
    }

    /** 建立投保会话：校验产品与加密链接，标记入口类型。 */
    public Map<String,Object> link(Map<String,Object> body, HttpSession session) {
        String p = required(body, "productId"), t = required(body, "typeId");
        requireNumericId(p); requireNumericId(t);
        if (productDao.findProductWithType(p, t).isEmpty()) throw error(HttpStatus.NOT_FOUND, "产品或产品类型不存在");
        //获取加密信息，解析校验
        String token = str(body.get("token"));
        if (!token.isEmpty() && !(demo && "demo-authorized".equals(token))) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "上游加密链接验证接口尚未接入");
        }
        String contractNo = str(body.get("contractNo")), name = str(body.get("name"));
        if (contractNo.isEmpty() != name.isEmpty() || contractNo.length() > 255 || name.length() > 255) {
            throw error(HttpStatus.BAD_REQUEST, "请同时提供有效的融资合同号和客户姓名");
        }
        Map<String,String> prefill = null;
        if (!contractNo.isEmpty()) {
            if (!token.isEmpty()) throw error(HttpStatus.BAD_REQUEST, "链接参数不能混用");
            prefill = Map.of("productId", p, "typeId", t, "contractNo", contractNo, "name", name);
        } else if (Boolean.TRUE.equals(body.get("resumePrefill"))) {
            Object stored = session.getAttribute("linkPrefill");
            if (!(stored instanceof Map<?,?> saved) || !p.equals(saved.get("productId")) || !t.equals(saved.get("typeId"))) {
                throw error(HttpStatus.CONFLICT, "链接信息已失效，请重新打开原投保链接");
            }
            prefill = Map.of("productId", p, "typeId", t, "contractNo", str(saved.get("contractNo")), "name", str(saved.get("name")));
        }
        session.removeAttribute("order");
        session.removeAttribute("entryRequestId");
        session.removeAttribute("linkPrefill");
        session.removeAttribute("policyLookup");
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("mode", token.isEmpty() && prefill == null ? "manual" : "authorized");
        result.put("productId", p); result.put("typeId", t); result.put("orderStatus", "NEW");
        if (prefill != null) {
            session.setAttribute("linkPrefill", prefill);
            result.put("prefill", Map.of("name", prefill.get("name")));
            var issued = orderDao.findIssuedForLink(p, t, prefill.get("contractNo"), prefill.get("name"));
            if (issued.size() > 1) throw error(HttpStatus.CONFLICT, "该合同存在多张保单，请联系客服查询");
            if (!issued.isEmpty()) {
                try {
                    var row = issued.get(0);
                    var detail = json.readTree(str(row.get("DETAIL")));
                    String mobile = detail.path("contact").path("mobile").asText("").trim();
                    if (!mobile.matches("1[0-9]{10}")) throw new IllegalArgumentException();
                    session.setAttribute("policyLookup", new HashMap<>(Map.of("orderId", str(row.get("ID")), "mobile", mobile, "attempts", 0)));
                    result.put("issuedPolicy", Map.of("mobile", mobile.substring(0, 3) + "****" + mobile.substring(7)));
                } catch (Exception e) { throw error(HttpStatus.CONFLICT, "保单联系信息不可用，请联系客服"); }
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String,Object> policyLookup(HttpSession session) {
        Object value = session.getAttribute("policyLookup");
        if (!(value instanceof Map<?,?>)) throw error(HttpStatus.FORBIDDEN, "查询会话已失效，请重新打开链接");
        return (Map<String,Object>) value;
    }

    public Map<String,Object> sendPolicyCode(HttpSession session) {
        synchronized (session) {
            var lookup = policyLookup(session);
            long now = System.currentTimeMillis();
            if (lookup.get("sentAt") instanceof Long sent && now - sent < 60000) throw error(HttpStatus.TOO_MANY_REQUESTS, "请稍后再获取验证码");
            try { underwritingGateway.sendCode(str(lookup.get("orderId")), str(lookup.get("mobile"))); }
            catch (UnderwritingGateway.NotConfigured e) { throw error(HttpStatus.SERVICE_UNAVAILABLE, "上游短信接口尚未接入"); }
            lookup.put("sentAt", now); lookup.put("attempts", 0);
            return Map.of("message", "验证码已发送");
        }
    }

    public Map<String,Object> verifyPolicyCode(Map<String,Object> body, HttpSession session) {
        synchronized (session) {
            var lookup = policyLookup(session);
            if (!(lookup.get("sentAt") instanceof Long sent) || System.currentTimeMillis() - sent > 300000) throw error(HttpStatus.BAD_REQUEST, "请先获取有效的验证码");
            int attempts = (int) lookup.get("attempts");
            if (attempts >= 5) throw error(HttpStatus.TOO_MANY_REQUESTS, "验证次数过多，请重新获取验证码");
            lookup.put("attempts", attempts + 1);
            try { underwritingGateway.verifyCode(str(lookup.get("orderId")), str(lookup.get("mobile")), required(body, "code")); }
            catch (UnderwritingGateway.NotConfigured e) { throw error(HttpStatus.SERVICE_UNAVAILABLE, "上游验证码接口尚未接入"); }
            catch (UnderwritingGateway.VerificationRejected e) { throw error(HttpStatus.BAD_REQUEST, "验证码校验失败"); }
            String id = str(lookup.get("orderId"));
            SessionOrders.grant(session, id); session.removeAttribute("policyLookup");
            return Map.of("pageUrl", orderUrl("/m/policy/detail", id));
        }
    }

    /** 接口1：弹框提交客户信息，创建 DRAFT 订单并返回录入页地址。 */
    public Map<String,Object> create(Map<String,Object> body, HttpSession session) {
        if (session.getAttribute("policyLookup") != null) throw error(HttpStatus.CONFLICT, "该合同已有保单，请先验证手机号查看");
        String p = required(body, "productId"), t = required(body, "typeId"), plan = required(body, "planId"), mode = required(body, "mode"), requestId = required(body, "requestId");
        productService.getProduct(p, t);
        requireNumericId(plan);
        if (!requestId.matches("[a-zA-Z0-9-]{8,64}")) {
            throw error(HttpStatus.BAD_REQUEST, "请求标识无效");
        }
        if (!List.of("manual", "authorized").contains(mode)) {
            throw error(HttpStatus.BAD_REQUEST, "入口类型无效");
        }
        String customerType = required(body, "customerType");
        if (!List.of("PERSON", "COMPANY").contains(customerType)) {
            throw error(HttpStatus.BAD_REQUEST, "客户类型无效");
        }
        String name = required(body, "name"), cert = required(body, "certificateNo"), mobile = required(body, "mobile");
        if (!mobile.matches("1[0-9]{10}")) {
            throw error(HttpStatus.BAD_REQUEST, "请输入正确的手机号");
        }

        if (productDao.countActivePlan(plan, t) == 0) {
            throw error(HttpStatus.BAD_REQUEST, "方案不属于当前产品类别或已停用");
        }
        synchronized (session) {
            if (requestId.equals(session.getAttribute("entryRequestId")) && session.getAttribute("order") != null) {
                String previous = session.getAttribute("order").toString();
                String previousStatus = str(orderDao.findOrderSummary(previous).get("STATUS"));
                if ("DRAFT".equals(previousStatus)) return Map.of("orderId", access.publicId(previous), "pageUrl", orderUrl("/m/order/apply", previous));
                if (!List.of("FAILED", "CANCELLED").contains(previousStatus)) throw error(HttpStatus.CONFLICT, "订单正在处理或待支付，当前不可修改");
            }
            Map<String,Object> data;
            String submittedContract = str(body.get("contractNo"));
            Object stored = !submittedContract.isEmpty() && "authorized".equals(mode)
                    ? Map.of("productId", p, "typeId", t, "contractNo", submittedContract, "name", name)
                    : session.getAttribute("linkPrefill");
            if (stored instanceof Map<?,?> prefill) {
                if (!p.equals(prefill.get("productId")) || !t.equals(prefill.get("typeId")) || !mode.equals("authorized") || !name.equals(prefill.get("name"))) {
                    throw error(HttpStatus.BAD_REQUEST, "投保信息与链接信息不一致，请重新打开链接");
                }
                String contractNo = str(prefill.get("contractNo"));
                data = gateway.lookupByContract(p, t, contractNo, customerType, name, cert, mobile);
                if (!(data.get("subject") instanceof Map<?,?> subject) || !contractNo.equals(str(subject.get("contractNo")))
                    || !(data.get("customer") instanceof Map<?,?> customer) || !(customer.get("applicant") instanceof Map<?,?> applicant)
                    || !name.equals(str(applicant.get("name")))) {
                    throw error(HttpStatus.BAD_GATEWAY, "上游返回的合同或客户信息不一致");
                }
            } else if (mode.equals("authorized")) {
                data = gateway.lookup(str(body.get("token")), customerType, name, cert, mobile);
            } else {
                Map<String,Object> applicant = Map.of("name", name, "certificateNo", cert, "mobile", mobile, "customerType", customerType, "address", "");
                data = Map.of(
                    "customer", Map.of("applicant", applicant, "insuredPersons", List.of(Map.of("name", name, "certificateNo", cert, "address", ""))),
                    "subject", Map.of(),
                    "invoice", Map.of("type", "NORMAL", "title", name, "taxNumber", customerType.equals("COMPANY") ? cert : "", "address", "", "telephone", "", "bank", "", "account", "", "email", ""));
            }
            String id = creation.create(p, t, plan, mode, customerType, data);
            SessionOrders.grant(session, id);
            session.setAttribute("entryRequestId", requestId);
            return Map.of("orderId", access.publicId(id), "pageUrl", orderUrl("/m/order/apply", id));
        }
    }

    @Transactional
    public Map<String,Object> cancel(String id, String contractNo) {
        access.requireOperation(id, contractNo);
        if (orderDao.cancelDraft(id) != 1) throw error(HttpStatus.CONFLICT, "只有录入中的订单可以取消");
        return Map.of("status", "CANCELLED");
    }

    /** 录入页回显：查询 DRAFT 订单的产品、客户、标的、方案与发票信息。 */
    public Map<String,Object> application(String id, String contractNo) {
        access.require(id, contractNo, true);
        var rows = orderDao.findApplicationById(id);
        if (rows.isEmpty()) {
            throw error(HttpStatus.NOT_FOUND, "订单不存在或不可继续填写");
        }
        var row = rows.get(0);
        try {
            Map<String,Object> planData = json.readValue(str(row.get("PLAN_DETAIL")), new TypeReference<Map<String,Object>>() {});
            Map<String,Object> customerData = json.readValue(str(row.get("CUSTOMER_DETAIL")), new TypeReference<Map<String,Object>>() {});
            boolean applicantAddressLocked = false;
            if ("authorized".equals(row.get("ENTRY_MODE")) && !str(row.get("SOURCE_SNAPSHOT")).isEmpty()) {
                var original = json.readTree(str(row.get("SOURCE_SNAPSHOT")));
                applicantAddressLocked = !original.path("customer").path("applicant").path("address").asText("").isBlank();
            }
            Map<String,Object> subjectData = json.convertValue(customerData.getOrDefault("subject", planData.getOrDefault("subject", Map.of())), new TypeReference<Map<String,Object>>() {});
            if (customerData.get("protection") instanceof Map<?,?> protection) {
                for (String key : List.of("coverageStart", "coverageEnd", "coverageYears")) if (protection.containsKey(key)) subjectData.put(key, protection.get(key));
            }
            for (String key : List.of("coverageStart", "coverageEnd", "leaseStart", "leaseEnd")) {
                Object value = subjectData.get(key);
                if (value instanceof String date && date.length() >= 10) subjectData.put(key, date.substring(0, 10));
            }
            Map<String,Object> invoiceData = json.readValue(str(row.get("INVOICE_DETAIL")), new TypeReference<Map<String,Object>>() {});
            if ("manual".equals(row.get("ENTRY_MODE"))) {
                Map<String,Object> applicant = json.convertValue(customerData.get("applicant"), new TypeReference<Map<String,Object>>() {});
                applicant.keySet().removeAll(List.of("mobile", "phone", "telephone", "email"));
                List<Map<String,Object>> insured = json.convertValue(customerData.getOrDefault("insuredPersons", List.of()), new TypeReference<List<Map<String,Object>>>() {});
                for (var person : insured) person.keySet().removeAll(List.of("mobile", "phone", "telephone", "email"));
                customerData = new LinkedHashMap<>(Map.of("applicant", applicant, "insuredPersons", insured));
                subjectData = new LinkedHashMap<>();
                invoiceData = InvoiceData.fromApplicant(applicant, str(invoiceData.get("type")), "");
            }
            return Map.of(
                "orderId", access.publicId(id),
                "mode", row.get("ENTRY_MODE"),
                "product", productService.getProduct(str(row.get("PRODUCT_ID")), str(row.get("PRODUCT_TYPE_ID"))),
                "customer", customerData,
                "applicantAddressLocked", applicantAddressLocked,
                "subject", subjectData,
                "invoice", invoiceData,
                "planId", str(row.get("PLAN_ID")),
                "coverages", planData.getOrDefault("coverages", List.of()));
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw error(HttpStatus.INTERNAL_SERVER_ERROR, "订单数据读取失败");
        }
    }

    /** 录入页信息暂存：校验投保要素并重写订单子表。 */
    @Transactional
    public Map<String,Object> save(String id, Map<String,Object> body, String contractNo) {
        access.requireOperation(id, contractNo);
        var order = orderDao.lockOrderForPlanCheck(id);
        if (!"DRAFT".equals(order.get("STATUS"))) {
            throw error(HttpStatus.CONFLICT, "当前订单不可修改");
        }
        String plan = required(body, "planId"), contract = required(body, "contractNo");
        if (!str(contractNo).isEmpty() && !str(contractNo).equals(contract)) throw error(HttpStatus.FORBIDDEN, "订单与融资合同信息不匹配");
        String storedContract = str(order.get("CONTRACT_NO"));
        if (!storedContract.isEmpty() && !storedContract.equals(contract)) throw error(HttpStatus.FORBIDDEN, "订单与融资合同信息不匹配");
        requireNumericId(plan);
        var plans = productDao.findPlanByIdAndType(plan, str(order.get("PRODUCT_TYPE_ID")));
        if (plans.isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "方案不可用");
        }
        Object raw = body.get("coverageIds");
        if (!(raw instanceof List<?> ids)) {
            throw error(HttpStatus.BAD_REQUEST, "请选择责任");
        }
        Set<String> selected = new HashSet<>();
        for (Object v : ids) {
            requireNumericId(str(v));
            if (!selected.add(str(v))) {
                throw error(HttpStatus.BAD_REQUEST, "责任重复");
            }
        }
        var coverages = productDao.findCoveragesForSave(plan);
        Map<?,?> selectionValues = body.get("coverageSelections") instanceof Map<?,?> values ? values : Map.of();
        for (Object key : selectionValues.keySet()) if (!selected.contains(str(key))) throw error(HttpStatus.BAD_REQUEST, "责任选项无效");
        BigDecimal total = BigDecimal.ZERO;
        List<Map<String,Object>> chosen = new ArrayList<>();
        for (var c : coverages) {
            CoverageConfig.normalize(c, json);
            String cid = str(c.get("ID"));
            boolean required = Boolean.TRUE.equals(c.get("REQUIRED"));
            if (required && !selected.contains(cid)) {
                throw error(HttpStatus.BAD_REQUEST, "缺少必选责任");
            }
            if (selected.remove(cid)) {
                Map<?,?> detail = (Map<?,?>) c.get("DETAIL");
                if (detail.get("options") instanceof List<?> options) {
                    String value = str(selectionValues.get(cid));
                    Map<?,?> selectedOption = null;
                    for (Object option : options) if (option instanceof Map<?,?> item && value.equals(str(item.get("value")))) selectedOption = item;
                    if (selectedOption == null || new BigDecimal(value).signum() == 0) throw error(HttpStatus.BAD_REQUEST, "责任保额选项无效");
                    c.put("SELECTED_OPTION", selectedOption);
                    c.put("PREMIUM", CoverageConfig.money(selectedOption.get("amount")));
                    c.put("LIMIT_AMOUNT", str(selectedOption.get("name")));
                } else if (selectionValues.containsKey(cid)) throw error(HttpStatus.BAD_REQUEST, "责任不支持保额选项");
                c.put("ID", cid);
                c.remove("DETAIL");
                chosen.add(c);
                total = total.add(new BigDecimal(c.get("PREMIUM").toString()));
            }
        }
        if (!selected.isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "选择的责任不属于该方案");
        }
        Object customer = body.get("customer"), invoice = body.get("invoice"), subject = body.get("subject");
        if (!(customer instanceof Map<?,?>) || !(invoice instanceof Map<?,?>) || !(subject instanceof Map<?,?>)) {
            throw error(HttpStatus.BAD_REQUEST, "投保信息不完整");
        }
        Map<?,?> cm = (Map<?,?>) customer;
        if (!(cm.get("applicant") instanceof Map<?,?> applicant) || str(applicant.get("name")).isEmpty() || str(applicant.get("certificateNo")).isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "投保人信息不完整");
        }
        if (!(cm.get("insuredPersons") instanceof List<?> insured) || insured.size() != 1 || !(insured.get(0) instanceof Map<?,?> insuredPerson) || str(insuredPerson.get("name")).isEmpty() || str(insuredPerson.get("certificateNo")).isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "被保人信息不完整");
        }
        for (String key : List.of("name", "certificateNo", "address")) {
            if (!str(applicant.get(key)).equals(str(insuredPerson.get(key)))) throw error(HttpStatus.BAD_REQUEST, "被保人信息须与投保人一致");
        }
        Map<?,?> invoiceMap = (Map<?,?>) invoice;
        String customerType = str(applicant.get("customerType"));
        String invoiceType = str(invoiceMap.get("type"));
        Object contactValue = body.get("contact");
        String invoiceEmail = contactValue instanceof Map<?,?> contactMap ? str(contactMap.get("email")) : str(invoiceMap.get("email"));
        Map<String,Object> derivedInvoice = InvoiceData.fromApplicant(applicant, invoiceType, invoiceEmail);
        if (!List.of("PERSON", "COMPANY").contains(customerType)
            || !List.of("NORMAL", "SPECIAL").contains(invoiceType)
            || ("PERSON".equals(customerType) && "SPECIAL".equals(invoiceType))
            || ("SPECIAL".equals(invoiceType) && str(applicant.get("address")).isEmpty())) {
            throw error(HttpStatus.BAD_REQUEST, "发票或客户类型信息不完整");
        }
        Map<?,?> subjectMap = (Map<?,?>) subject;
        if (!contract.equals(str(subjectMap.get("contractNo"))) || str(subjectMap.get("deviceName")).isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "合同号或设备信息不完整");
        }
        try {
            LocalDate start = LocalDate.parse(str(subjectMap.get("coverageStart")));
            LocalDate end = LocalDate.parse(str(subjectMap.get("coverageEnd")));
            int years = Integer.parseInt(str(subjectMap.get("coverageYears")));
            if (years < 1 || years > 3 || !start.plusYears(years).minusDays(1).equals(end)) {
                throw new IllegalArgumentException();
            }
            String ls = str(subjectMap.get("leaseStart")), le = str(subjectMap.get("leaseEnd"));
            if (!ls.isEmpty() && !le.isEmpty() && LocalDate.parse(le).isBefore(LocalDate.parse(ls))) {
                throw new IllegalArgumentException();
            }
            if ((!ls.isEmpty() && start.isAfter(LocalDate.parse(ls))) || (!le.isEmpty() && end.isBefore(LocalDate.parse(le)))) {
                throw new IllegalArgumentException();
            }
        } catch (Exception e) {
            throw error(HttpStatus.BAD_REQUEST, "保障期限无效或未覆盖融资租赁期限");
        }
        if ("authorized".equals(order.get("ENTRY_MODE"))) {
            assertAuthorizedSnapshotUnchanged(id, applicant, subjectMap);
        }
        Map<String,Object> customerDetail = json.convertValue(customer, new TypeReference<Map<String,Object>>() {});
        Object contact = body.get("contact");
        if (contact instanceof Map<?,?> contactMap) {
            customerDetail.put("contact", contactMap);
        }
        Map<String,Object> subjectDetail = json.convertValue(subjectMap, new TypeReference<Map<String,Object>>() {});
        Map<String,Object> protection = new LinkedHashMap<>();
        protection.put("coverageStart", str(subjectMap.get("coverageStart")) + " 00:00:00");
        protection.put("coverageEnd", str(subjectMap.get("coverageEnd")) + " 23:59:59");
        protection.put("coverageYears", subjectMap.get("coverageYears"));
        for (String key : List.of("coverageStart", "coverageEnd", "coverageYears")) subjectDetail.remove(key);
        for (String key : List.of("leaseStart", "leaseEnd")) {
            String date = str(subjectMap.get(key));
            if (!date.isEmpty()) subjectDetail.put(key, date + (key.equals("leaseStart") ? " 00:00:00" : " 23:59:59"));
        }
        customerDetail.put("protection", protection);
        customerDetail.put("subject", subjectDetail);
        orderDao.updateCustomerDetail(id, str(applicant.get("name")), write(customerDetail));
        orderDao.updateOrderPlan(id, plan, (String) plans.get(0).get("NAME"), total, write(Map.of("schemaVersion", 2, "coverages", chosen)));
        orderDao.updateOrderInvoice(id, write(derivedInvoice));
        try { orderDao.updateContractAndPremium(id, contract, total); }
        catch (org.springframework.dao.DuplicateKeyException e) { throw error(HttpStatus.CONFLICT, "该融资合同已有有效订单，请勿重复投保"); }
        return Map.of("totalPremium", total);
    }

    /** 授权模式下回显字段不可修改：与建单快照逐项比对。 */
    private void assertAuthorizedSnapshotUnchanged(String id, Map<?,?> applicant, Map<?,?> subjectMap) {
        try {
            String rawSnapshot = orderDao.findSourceSnapshot(id);
            if (rawSnapshot == null || rawSnapshot.isBlank()) {
                throw error(HttpStatus.CONFLICT, "授权数据快照缺失，请重新办理");
            }
            Map<String,Object> snapshot = json.readValue(rawSnapshot, new TypeReference<Map<String,Object>>() {});
            Map<?,?> locked = (Map<?,?>) snapshot.get("customer");
            Map<?,?> la = (Map<?,?>) locked.get("applicant");
            for (String key : List.of("name", "certificateNo", "address", "customerType")) {
                if (!("address".equals(key) && str(la.get(key)).isEmpty()) && !str(la.get(key)).equals(str(applicant.get(key)))) {
                    throw error(HttpStatus.FORBIDDEN, "回显的投保人信息不可修改");
                }
            }
            Map<?,?> ls = (Map<?,?>) snapshot.get("subject");
            for (var entry : ls.entrySet()) {
                if (!str(entry.getValue()).equals(str(subjectMap.get(entry.getKey())))) {
                    throw error(HttpStatus.FORBIDDEN, "回显的标的信息不可修改");
                }
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw error(HttpStatus.INTERNAL_SERVER_ERROR, "无法校验回显信息");
        }
    }

    /** 发送投保验证码。 */
    public Map<String,Object> sendVerificationCode(String id, Map<String,Object> body, String contractNo) {
        access.requireOperation(id, contractNo);
        String mobile = required(body, "mobile");
        if (!mobile.matches("1[0-9]{10}")) {
            throw error(HttpStatus.BAD_REQUEST, "请输入正确的手机号");
        }
        if (orderDao.countDraftOrder(id) == 0) {
            throw error(HttpStatus.CONFLICT, "当前订单不可发送验证码");
        }
        try {
            underwritingGateway.sendCode(id, mobile);
        } catch (UnderwritingGateway.NotConfigured e) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "上游短信接口尚未接入");
        }
        return Map.of("message", "验证码已发送");
    }

    /** 接口2：提交核保，成功后返回保司收银台地址。 */
    public Map<String,Object> underwriting(String id, Map<String,Object> body, String contractNo) {
        access.requireOperation(id, contractNo);
        String code = required(body, "code");
        if (!(body.get("contact") instanceof Map<?,?> contact) || !str(contact.get("mobile")).matches("1[0-9]{10}")) {
            throw error(HttpStatus.BAD_REQUEST, "请输入正确的联系手机号");
        }
        String mobile = str(contact.get("mobile"));
        if (!(body.get("customer") instanceof Map<?,?> customer)
                || !(customer.get("applicant") instanceof Map<?,?> applicant)
                || !mobile.equals(str(applicant.get("mobile")))) {
            throw error(HttpStatus.BAD_REQUEST, "联系手机号与投保人手机号不一致");
        }
        // Do not consume a code for an order that already has a payment result.
        Map<String,Object> existing = transactions.execute(tx -> {
            var row = orderDao.lockStatusAndExtra(id);
            if ("WAITING_PAYMENT".equals(row.get("STATUS"))) {
                throw error(HttpStatus.CONFLICT, "订单待支付，当前状态不支持修改订单或重新提交核保");
            }
            if (!"DRAFT".equals(row.get("STATUS"))) {
                throw error(HttpStatus.CONFLICT, "订单正在处理或结果待确认，请勿重复投保");
            }
            return null;
        });
        if (existing != null) return existing;
        try {
            underwritingGateway.verifyCode(id, mobile, code);
        } catch (UnderwritingGateway.NotConfigured e) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "上游验证码校验接口尚未接入");
        } catch (UnderwritingGateway.VerificationRejected e) {
            throw error(HttpStatus.BAD_REQUEST, "验证码校验失败，请重新获取或输入");
        } catch (Exception e) {
            throw error(HttpStatus.BAD_GATEWAY, "验证码校验服务暂不可用，请稍后重试");
        }
        Map<String,Object> prepared = transactions.execute(tx -> {
            var row = orderDao.lockStatusAndExtra(id);
            if ("WAITING_PAYMENT".equals(row.get("STATUS"))) {
                throw error(HttpStatus.CONFLICT, "订单待支付，当前状态不支持修改订单或重新提交核保");
            }
            if (!"DRAFT".equals(row.get("STATUS"))) {
                throw error(HttpStatus.CONFLICT, "订单正在处理或结果待确认，请勿重复投保");
            }
            save(id, body, contractNo);
            orderDao.updateToSubmitting(id);
            var order = orderDao.findOrderForUnderwriting(id);
            try {
                Map<String,Object> payload = new LinkedHashMap<>();
                payload.put("order", order);
                payload.put("order_customer", json.readValue(orderDao.findCustomerDetail(id), new TypeReference<Map<String,Object>>() {}));
                payload.put("order_invoice", json.readValue(orderDao.findInvoiceDetail(id), new TypeReference<Map<String,Object>>() {}));
                var plan = orderDao.findOrderPlanRow(id);
                Map<String,Object> planPayload = new LinkedHashMap<>(plan);
                planPayload.put("DETAIL", json.readValue(str(plan.get("DETAIL")), new TypeReference<Map<String,Object>>() {}));
                payload.put("order_plan", planPayload);
                return payload;
            } catch (Exception e) {
                throw error(HttpStatus.INTERNAL_SERVER_ERROR, "投保数据读取失败");
            }
        });
        try {
            Map<String,Object> response = underwritingGateway.submit(id, prepared, code);
            String cashier = str(response.get("cashierUrl"));
            java.net.URI uri = java.net.URI.create(cashier);
            boolean mockUrl = underwritingGateway.isMockEnabled() && Boolean.TRUE.equals(response.get("mock"))
                    && cashier.equals("/m/order/payment-success?orderId=" + id);
            if (!mockUrl && (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null)) {
                throw new IllegalStateException("invalid cashier URL");
            }
            String stored = write(response);
            transactions.executeWithoutResult(tx -> {
                if (orderDao.markWaitingPayment(id, stored) != 1) {
                    throw new IllegalStateException("order state changed");
                }
            });
            return cashierResult(response, id);
        } catch (UnderwritingGateway.NotConfigured e) {
            orderDao.revertFromSubmitting(id, "DRAFT");
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "上游核保及收银台接口尚未接入，投保信息已保存");
        } catch (UnderwritingGateway.Rejected e) {
            orderDao.revertFromSubmitting(id, "DRAFT");
            throw error(HttpStatus.BAD_REQUEST, "上游未通过投保申请，订单已返回草稿，请核对后重试");
        } catch (Exception e) {
            orderDao.revertFromSubmitting(id, "SUBMIT_UNKNOWN");
            throw error(HttpStatus.BAD_GATEWAY, "上游处理结果待确认，请勿重复投保并联系客服");
        }
    }

    private String orderUrl(String path, String id) {
        var rows = orderDao.findAccess(id);
        String contract = rows.isEmpty() ? "" : str(rows.get(0).get("CONTRACT_NO"));
        return path + "?orderId=" + access.publicId(id) + (contract.isEmpty() ? "" : "&contractNo=" + java.net.URLEncoder.encode(contract, java.nio.charset.StandardCharsets.UTF_8));
    }

    private Map<String,Object> cashierResult(Map<?,?> response, String id) {
        if (Boolean.TRUE.equals(response.get("mock"))) {
            return Map.of("cashierUrl", orderUrl("/m/order/payment-success", id), "mock", true);
        }
        return Map.of("cashierUrl", str(response.get("cashierUrl")));
    }

    /** 订单状态查询（支付结果轮询用）。 */
    public Map<String,Object> status(String id, String contractNo) {
        access.require(id, contractNo, true);
        var result = new LinkedHashMap<>(orderDao.findOrderSummary(id));
        result.put("ID", access.publicId(id));
        return result;
    }
}
