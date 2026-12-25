package cn.insurance.portal.service;

import cn.insurance.portal.dao.OrderDao;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.Objects;

/** Association checks only: contract numbers do not authenticate a user. */
@Component
public class OrderAccess {
    private final OrderDao orders;
    public OrderAccess(OrderDao orders) { this.orders = orders; }

    public String internalId(String uuid) {
        if (uuid == null || !uuid.matches("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在或信息不匹配");
        var rows = orders.findByUuid(uuid);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在或信息不匹配");
        return rows.get(0).get("ID").toString();
    }

    public String publicId(String id) {
        var rows = orders.findAccess(id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在或信息不匹配");
        return Objects.toString(rows.get(0).get("ORDER_UUID"));
    }

    public Map<String,Object> require(String id, String contract, boolean allowManualDraft) {
        if (id == null || !id.matches("[1-9][0-9]{0,18}")) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在或信息不匹配");
        try { Long.parseLong(id); } catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在或信息不匹配"); }
        var rows = orders.findAccess(id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在或信息不匹配");
        var row = rows.get(0);
        String expected = Objects.toString(row.get("CONTRACT_NO"), "").trim();
        String supplied = Objects.toString(contract, "").trim();
        if (allowManualDraft && "manual".equals(row.get("ENTRY_MODE")) && "DRAFT".equals(row.get("STATUS")) && (supplied.isEmpty() || expected.isEmpty())) return row;
        if (expected.isEmpty() || supplied.isEmpty() || !expected.equals(supplied)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "订单与融资合同信息不匹配");
        return row;
    }

    public Map<String,Object> requireOperation(String id, String contract) {
        var row = require(id, contract, true);
        String expected = Objects.toString(row.get("CONTRACT_NO"), "").trim();
        if (!expected.isEmpty() && !expected.equals(Objects.toString(contract, "").trim()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "订单与融资合同信息不匹配");
        return row;
    }
}
