package cn.insurance.portal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

/** 上游集成边界：真实的客户查询与加密链接验证尚未接入，当前仅 demo 模式返回演示数据。 */
@Component
public class CustomerLookupGateway {
    private final boolean demo;

    public CustomerLookupGateway(@Value("${app.demo-enabled:false}") boolean demo) {
        this.demo = demo;
    }

    /** 真实上游查询协议尚未接入；演示模式仅用于本地模拟，不能作为真实数据验证。 */
    public Map<String,Object> lookupByContract(String productId, String typeId, String contractNo,
                                                String type, String name, String cert, String mobile) {
        if (!demo) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "上游客户信息查询接口尚未接入");
        if ("FAIL".equalsIgnoreCase(contractNo) || "FAIL".equalsIgnoreCase(name) || "FAIL".equalsIgnoreCase(cert)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未查询到对应的合同及客户信息");
        }
        Map<String,Object> result = new LinkedHashMap<>(lookup("demo-authorized", type, name, cert, mobile));
        @SuppressWarnings("unchecked")
        Map<String,Object> subject = new LinkedHashMap<>((Map<String,Object>) result.get("subject"));
        subject.put("contractNo", contractNo);
        result.put("subject", subject);
        return result;
    }

    /** 按授权 token 查询客户、标的与发票信息，返回建单所需的完整数据结构。 */
    public Map<String,Object> lookup(String token, String type, String name, String cert, String mobile) {
        if (!demo || !"demo-authorized".equals(token)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "客户查询接口尚未接入");
        }
        if ("FAIL".equalsIgnoreCase(cert)) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "客户信息查询失败，请重试");
        }
        Map<String,Object> applicant = new LinkedHashMap<>();
        applicant.put("name", name);
        applicant.put("certificateNo", cert);
        applicant.put("mobile", mobile);
        applicant.put("customerType", type);
        applicant.put("address", type.equals("COMPANY") ? "演示企业地址" : "");
        Map<String,Object> insured = Map.of("name", name, "certificateNo", cert, "address", applicant.get("address"));
        Map<String,Object> customer = Map.of("applicant", applicant, "insuredPersons", List.of(insured));
        Map<String,Object> subject = Map.ofEntries(
            Map.entry("contractNo", "JBFL26P12L011203-01"),
            Map.entry("deviceName", "轮式拖拉机"),
            Map.entry("model", "东方红 LX-1204"),
            Map.entry("manufacturer", "中国一拖集团"),
            Map.entry("serialNo", "LY1204F20250318"),
            Map.entry("engineNo", "YT4A2-25T882"),
            Map.entry("price", "85000"),
            Map.entry("deviceTier", "小型设备（50 万元以下）"),
            Map.entry("site", "江苏省徐州市铜山区农机产业园 12 号"),
            Map.entry("leaseStart", "2026-08-01"),
            Map.entry("leaseEnd", "2029-07-31"));
        Map<String,Object> invoice = Map.of(
            "type", "NORMAL",
            "title", name,
            "taxNumber", type.equals("COMPANY") ? cert : "",
            "address", applicant.get("address"),
            "telephone", "",
            "bank", "",
            "account", "");
        return Map.of("customer", customer, "subject", subject, "invoice", invoice);
    }
}
