package cn.insurance.portal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.demo-enabled=true", "app.mock-upstream-enabled=true", "spring.datasource.url=jdbc:h2:mem:mockflow;MODE=MySQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class LocalMockFlowTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    @Test void mockFlowPersistsOrderAndChecksCode() throws Exception {
        var session = new MockHttpSession();
        var created = mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON)
            .content("{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"mock-test-01\",\"mode\":\"authorized\",\"token\":\"demo-authorized\",\"customerType\":\"PERSON\",\"name\":\"Test\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}"))
            .andExpect(status().isOk()).andReturn();
        String id = json.readTree(created.getResponse().getContentAsByteArray()).path("orderId").asText();
        var loaded = mvc.perform(get("/api/v1/orders/" + id + "/application").session(session)).andExpect(status().isOk()).andReturn();
        Map response = json.readValue(loaded.getResponse().getContentAsByteArray(), Map.class);
        Map subject = new LinkedHashMap((Map) response.get("subject"));
        subject.put("coverageStart", "2026-08-01"); subject.put("coverageYears", 3); subject.put("coverageEnd", "2029-07-31");
        Map request = new LinkedHashMap();
        request.put("contractNo", subject.get("contractNo")); request.put("planId", "1"); request.put("coverageIds", List.of("1"));
        request.put("customer", response.get("customer")); request.put("invoice", response.get("invoice")); request.put("subject", subject);
        request.put("contact", Map.of("mobile", "13800000000", "email", "test@example.com")); request.put("code", "000000");
        String thirdId = db.queryForObject("SELECT id FROM coverage WHERE code='third-party'", String.class);
        request.put("coverageIds", List.of("1", thirdId));
        request.put("coverageSelections", Map.of(thirdId, "999999"));
        mvc.perform(put("/api/v1/orders/" + id + "/application").session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        request.put("coverageSelections", Map.of(thirdId, "100000"));
        mvc.perform(put("/api/v1/orders/" + id + "/application").session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isOk()).andExpect(jsonPath("$.totalPremium").value(740));
        mvc.perform(post("/api/v1/orders/" + id + "/verification-codes").session(session).contentType(MediaType.APPLICATION_JSON).content("{\"mobile\":\"13800000000\"}"))
            .andExpect(status().isOk());
        String url = "/api/v1/orders/" + id + "/underwriting";
        mvc.perform(post(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        assertTrue(id.matches("[1-9][0-9]*"));
        assertTrue(db.queryForObject("SELECT created_at FROM insurance_order WHERE id=?", String.class, id).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
        assertEquals("DRAFT", db.queryForObject("SELECT status FROM insurance_order WHERE id=?", String.class, id));
        mvc.perform(post("/api/v1/orders/" + id + "/mock-issuance").session(session)).andExpect(status().isForbidden());
        request.put("code", "123456");
        mvc.perform(post(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.mock").value(true))
            .andExpect(jsonPath("$.cashierUrl").value("/m/order/payment-success?orderId=" + id));
        assertEquals("WAITING_PAYMENT", db.queryForObject("SELECT status FROM insurance_order WHERE id=?", String.class, id));
        assertTrue(db.queryForObject("SELECT detail FROM order_customer WHERE order_id=?", String.class, id).contains("test@example.com"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM order_plan WHERE order_id=?", Integer.class, id));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM order_invoice WHERE order_id=?", Integer.class, id));
        mvc.perform(post(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/orders/" + id + "/completion").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("WAITING_PAYMENT"));
        mvc.perform(get("/api/v1/orders/" + id + "/documents/policy").session(session)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/orders/" + id + "/mock-issuance")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/orders/" + id + "/mock-issuance").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.policy.policyNo").isNotEmpty());
        mvc.perform(post("/api/v1/orders/" + id + "/mock-issuance").session(session)).andExpect(status().isOk());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM policy WHERE order_id=?", Integer.class, id));
        assertEquals("COMPLETED", db.queryForObject("SELECT status FROM insurance_order WHERE id=?", String.class, id));
        var saved = json.readTree(db.queryForObject("SELECT detail FROM policy WHERE order_id=?", String.class, id));
        var customer = json.readTree(db.queryForObject("SELECT detail FROM order_customer WHERE order_id=?", String.class, id));
        assertEquals("Test", customer.path("applicant").path("name").asText());
        assertEquals("2029-07-31 23:59:59", customer.path("protection").path("coverageEnd").asText());
        assertFalse(customer.path("subject").has("coverageEnd"));
        assertEquals("2026-08-01 00:00:00", customer.path("subject").path("leaseStart").asText());
        var lookup = new MockHttpSession();
        mvc.perform(post("/api/v1/link-sessions").session(lookup).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("productId", "1", "typeId", "1", "contractNo", subject.get("contractNo"), "name", "Test"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.issuedPolicy.mobile").value("138****0000"));
        mvc.perform(get("/api/v1/orders/" + id + "/completion").session(lookup)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/link-sessions/policy-verification").session(lookup).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/link-sessions/policy-verification-codes").session(lookup)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/link-sessions/policy-verification").session(lookup).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"000000\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/link-sessions/policy-verification").session(lookup).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/orders/" + id + "/completion").session(lookup)).andExpect(status().isOk());
        assertTrue(saved.path("documents").path("policy").path("policyUrl").asText().endsWith("/documents/policy"));
        assertTrue(saved.path("documents").path("invoice").path("invoiceUrl").asText().endsWith("/documents/invoice"));
        mvc.perform(get("/api/v1/orders/" + id + "/documents/policy").session(session)).andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", "attachment; filename=mock-policy.txt"));
        mvc.perform(get("/api/v1/orders/" + id + "/documents/invoice").session(session)).andExpect(status().isOk());
        assertTrue(db.queryForObject("SELECT updated_at FROM insurance_order WHERE id=?", String.class, id)
            .matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
        long policyId = db.queryForObject("SELECT id FROM policy WHERE order_id=?", Long.class, id);
        db.update("INSERT INTO policy_endorsement(policy_id,endorsement_no,version_no,latest_policy_detail) VALUES(?,?,?,?)", policyId, "e1", 1, "{\"policyNo\":\"old\"}");
        db.update("INSERT INTO policy_endorsement(policy_id,endorsement_no,version_no,latest_policy_detail) VALUES(?,?,?,?)", policyId, "e2", 2, "{\"policyNo\":\"new\"}");
        assertEquals(2, db.queryForObject("SELECT COUNT(DISTINCT id) FROM policy_endorsement WHERE policy_id=?", Integer.class, policyId));
        mvc.perform(get("/api/v1/orders/" + id + "/completion").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.policy.policyNo").value("new"));
    }

    @Test void mockRequiresBothSwitches() {
        assertThrows(UnderwritingGateway.NotConfigured.class, () -> new UnderwritingGateway(false, true).sendCode("order", "13800000000"));
        assertThrows(UnderwritingGateway.NotConfigured.class, () -> new UnderwritingGateway(true, false).sendCode("order", "13800000000"));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> new CustomerLookupGateway(false).lookupByContract("1", "1", "LEASE-1", "PERSON", "Alice", "TEST", "13800000000"));
    }
}
