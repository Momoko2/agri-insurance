package cn.insurance.portal;

import cn.insurance.portal.service.OrderAccess;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class OrderUuidIntegrationTest {
    @Test void publicIdsAndExistingOrderMigration() throws Exception {
        try (var context = new SpringApplicationBuilder(PortalApplication.class).web(WebApplicationType.NONE)
                .run("--spring.datasource.url=jdbc:h2:mem:uuidintegration;MODE=MySQL;DB_CLOSE_DELAY=-1", "--app.demo-enabled=true", "--app.mock-upstream-enabled=true")) {
            var controller = context.getBean(PortalController.class);
            var access = context.getBean(OrderAccess.class);
            var db = context.getBean(JdbcTemplate.class);
            var json = context.getBean(ObjectMapper.class);
            var session = new MockHttpSession();
            var body = Map.<String,Object>of("productId", "1", "typeId", "1", "planId", "1", "requestId", "uuid-test-001", "mode", "manual", "customerType", "PERSON", "name", "Test", "certificateNo", "TEST", "mobile", "13800000000");
            var created = controller.create(body, session);
            String uuid = created.get("orderId").toString();
            assertEquals("/m/order/apply?orderId=" + uuid, created.get("pageUrl"));
            assertEquals("Test", ((Map<?,?>)((Map<?,?>)controller.application(uuid, null).get("customer")).get("applicant")).get("name"));
            String internal = access.internalId(uuid);
            var initialCoverage = json.readTree(db.queryForObject("SELECT detail FROM order_plan WHERE order_id=?", String.class, internal)).path("coverages").get(0);
            assertFalse(initialCoverage.has("DETAIL"));
            assertTrue(initialCoverage.has("PREMIUM"));
            assertThrows(ResponseStatusException.class, () -> controller.application(internal, null));
            assertThrows(ResponseStatusException.class, () -> controller.completion(uuid, null));

            var authorized = new LinkedHashMap<>(body);
            authorized.put("mode", "authorized"); authorized.put("requestId", "uuid-test-002");
            authorized.put("contractNo", "LEASE-UUID"); authorized.put("name", "Alice");
            var linked = controller.create(authorized, new MockHttpSession());
            String linkedUuid = linked.get("orderId").toString();
            assertTrue(linked.get("pageUrl").toString().contains("contractNo=LEASE-UUID"));
            var application = controller.application(linkedUuid, "LEASE-UUID");
            assertEquals("authorized", application.get("mode"));
            assertThrows(ResponseStatusException.class, () -> controller.application(linkedUuid, "wrong"));
            String linkedInternal = access.internalId(linkedUuid);
            var subject = new LinkedHashMap<>((Map<String,Object>) application.get("subject"));
            subject.put("coverageStart", "2026-08-01"); subject.put("coverageYears", 3); subject.put("coverageEnd", "2029-07-31");
            var request = new LinkedHashMap<String,Object>();
            String optionalId = db.queryForObject("SELECT id FROM coverage WHERE code='third-party'", String.class);
            request.put("contractNo", "LEASE-UUID"); request.put("planId", "1"); request.put("coverageIds", List.of("1", optionalId));
            request.put("coverageSelections", Map.of(optionalId, "100000"));
            request.put("customer", application.get("customer")); request.put("invoice", application.get("invoice")); request.put("subject", subject);
            request.put("contact", Map.of("mobile", "13800000000"));
            controller.save(linkedUuid, request, "LEASE-UUID");
            var savedCoverages = json.readTree(db.queryForObject("SELECT detail FROM order_plan WHERE order_id=?", String.class, linkedInternal)).path("coverages");
            var savedCoverage = savedCoverages.get(0);
            assertFalse(savedCoverage.has("DETAIL"));
            assertTrue(savedCoverage.has("PREMIUM"));
            assertFalse(savedCoverages.get(1).has("DETAIL"));
            assertEquals("100000", savedCoverages.get(1).path("SELECTED_OPTION").path("value").asText());
            db.update("UPDATE insurance_order SET status='WAITING_PAYMENT',extra=? WHERE id=?", "{\"mock\":true}", linkedInternal);
            var completed = controller.mockIssuance(linkedUuid, "LEASE-UUID");
            assertEquals(linkedUuid, completed.get("orderId"));
            var policy = (Map<?,?>) completed.get("policy");
            var documents = (Map<?,?>) policy.get("documents");
            var document = (Map<?,?>) documents.get("policy");
            assertEquals("/api/v1/orders/" + linkedUuid + "/documents/policy", document.get("policyUrl"));
            assertEquals(200, controller.document(linkedUuid, "policy", "LEASE-UUID").getStatusCode().value());
            var lookupSession = new MockHttpSession();
            var lookup = controller.link(Map.of("productId", "1", "typeId", "1", "contractNo", "LEASE-UUID", "name", "Alice"), lookupSession);
            assertFalse(lookup.containsKey("policyUrl"));
            assertEquals("138****0000", ((Map<?,?>) lookup.get("issuedPolicy")).get("mobile"));
            assertThrows(ResponseStatusException.class, () -> controller.verifyPolicy(Map.of("code", "123456"), lookupSession));
            controller.sendPolicyCode(lookupSession);
            assertThrows(ResponseStatusException.class, () -> controller.verifyPolicy(Map.of("code", "000000"), lookupSession));
            var verified = controller.verifyPolicy(Map.of("code", "123456"), lookupSession);
            assertEquals("/m/policy/detail?orderId=" + linkedUuid + "&contractNo=LEASE-UUID", verified.get("pageUrl"));
            assertThrows(ResponseStatusException.class, () -> controller.verifyPolicy(Map.of("code", "123456"), lookupSession));

            db.execute("ALTER TABLE insurance_order ALTER COLUMN order_uuid DROP NOT NULL");
            db.update("UPDATE insurance_order SET order_uuid=NULL WHERE id=?", internal);
            var migration = new ResourceDatabasePopulator(new ClassPathResource("schema.sql"));
            migration.execute(db.getDataSource());
            String migrated = db.queryForObject("SELECT order_uuid FROM insurance_order WHERE id=?", String.class, internal);
            assertEquals(internal, access.internalId(migrated));
            migration.execute(db.getDataSource());
            assertEquals(migrated, db.queryForObject("SELECT order_uuid FROM insurance_order WHERE id=?", String.class, internal));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> db.update("UPDATE insurance_order SET order_uuid=NULL WHERE id=?", internal));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> db.update("UPDATE insurance_order SET order_uuid=? WHERE id=?", linkedUuid, internal));
        }
    }
}
