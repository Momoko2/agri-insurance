package cn.insurance.portal;

import cn.insurance.portal.dao.OrderDao;
import cn.insurance.portal.service.OrderAccess;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class OrderAccessTest {
    @Test void checksContractAndManualDraftBoundaries() {
        var db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:access_rules;DB_CLOSE_DELAY=-1", "sa", ""));
        db.execute("CREATE TABLE insurance_order(id BIGINT PRIMARY KEY, order_uuid VARCHAR(36) NOT NULL UNIQUE, entry_mode VARCHAR(20), status VARCHAR(30), contract_no VARCHAR(255))");
        db.update("INSERT INTO insurance_order VALUES (1,'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa','authorized','DRAFT','LEASE-1'),(2,'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb','manual','DRAFT',NULL),(3,'cccccccc-cccc-4ccc-8ccc-cccccccccccc','manual','DRAFT','LEASE-3'),(4,'dddddddd-dddd-4ddd-8ddd-dddddddddddd','manual','WAITING_PAYMENT','LEASE-4')");
        var access = new OrderAccess(new OrderDao(db));
        assertEquals("1", access.internalId("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"));
        assertEquals("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", access.publicId("1"));
        assertThrows(ResponseStatusException.class, () -> access.internalId("1"));
        assertThrows(ResponseStatusException.class, () -> access.internalId("eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee"));
        assertNotNull(access.require("1", "LEASE-1", true));
        assertThrows(ResponseStatusException.class, () -> access.require("1", null, true));
        assertThrows(ResponseStatusException.class, () -> access.require("1", "LEASE-3", true));
        assertNotNull(access.require("2", null, true));
        assertNotNull(access.requireOperation("2", "NEW-CONTRACT"));
        assertNotNull(access.require("3", null, true));
        assertThrows(ResponseStatusException.class, () -> access.requireOperation("3", null));
        assertNotNull(access.requireOperation("3", "LEASE-3"));
        assertThrows(ResponseStatusException.class, () -> access.require("4", null, true));
        assertNotNull(access.require("4", "LEASE-4", false));
        assertThrows(ResponseStatusException.class, () -> access.require("9999999999999999999", null, true));
    }
}
