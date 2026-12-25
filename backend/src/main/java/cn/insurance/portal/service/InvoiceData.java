package cn.insurance.portal.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** 发票主体字段始终从投保人生成，发票类型和联系邮箱单独选择。 */
final class InvoiceData {
    private InvoiceData() { }

    static Map<String,Object> fromApplicant(Map<?,?> applicant, String type, String email) {
        boolean company = "COMPANY".equals(Objects.toString(applicant.get("customerType"), ""));
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put("title", Objects.toString(applicant.get("name"), "").trim());
        result.put("taxNumber", company ? Objects.toString(applicant.get("certificateNo"), "").trim() : "");
        result.put("address", company ? Objects.toString(applicant.get("address"), "").trim() : "");
        for (String key : new String[]{"telephone", "bank", "account"}) result.put(key, Objects.toString(applicant.get(key), "").trim());
        result.put("email", email);
        return result;
    }
}
