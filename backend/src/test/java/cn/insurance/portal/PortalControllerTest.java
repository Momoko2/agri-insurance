package cn.insurance.portal;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.boot.test.mock.mockito.MockBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.demo-enabled=true","spring.datasource.url=jdbc:h2:mem:test;MODE=MySQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class PortalControllerTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired DemoData demoData;
    @MockBean UnderwritingGateway underwritingGateway;
    @Test @org.springframework.transaction.annotation.Transactional
    void demoDataRepairsMissingConfigurationWithoutOverwritingExistingValues() throws Exception {
        db.update("UPDATE product SET name=? WHERE id=1", "custom product");
        db.update("UPDATE product_type SET detail=NULL WHERE id='1'");
        db.update("UPDATE coverage SET detail=? WHERE id='1'", "{\"required\":true,\"premium\":777}");
        db.update("DELETE FROM plan_coverage WHERE plan_id='2' AND coverage_id='3'");
        db.update("DELETE FROM plan_coverage WHERE plan_id='3'");
        db.update("DELETE FROM plan WHERE id='3'");
        demoData.run();
        demoData.run();
        org.junit.jupiter.api.Assertions.assertEquals("custom product", db.queryForObject("SELECT name FROM product WHERE id=1", String.class));
        org.junit.jupiter.api.Assertions.assertTrue(db.queryForObject("SELECT detail FROM product_type WHERE id='1'", String.class).contains("feature"));
        org.junit.jupiter.api.Assertions.assertEquals(777, json.readTree(db.queryForObject("SELECT detail FROM coverage WHERE id='1'", String.class)).path("premium").asInt());
        org.junit.jupiter.api.Assertions.assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM plan_coverage WHERE plan_id='2' AND coverage_id='3'", Integer.class));
        org.junit.jupiter.api.Assertions.assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM plan_coverage WHERE plan_id=(SELECT id FROM plan WHERE code='demo-other-basic') AND coverage_id='1'", Integer.class));
    }
    @Test void applicationPagePathsForwardToFrontend() throws Exception {
        for (String path : List.of("/m/product/detail", "/m/order/apply", "/m/order/payment-success", "/m/policy/detail", "/apply", "/payment-success", "/policy")) {
            mvc.perform(get(path).param("orderId", "example"))
                .andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
        }
    }
    @Test void manualLinkWorksWithoutCustomerQuery() throws Exception {
        mvc.perform(post("/api/v1/link-sessions").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"1\",\"typeId\":\"1\"}"))
           .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("manual"));
    }
    @Test @org.springframework.transaction.annotation.Transactional void sessionKeepsOrdersAcrossHomepageVisitsAndNewOrders() throws Exception {
        var session = new MockHttpSession();
        String link = "{\"productId\":\"1\",\"typeId\":\"1\"}";
        String order = "{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"session-001\",\"mode\":\"manual\",\"customerType\":\"PERSON\",\"name\":\"Test\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}";
        mvc.perform(post("/api/v1/link-sessions").session(session).contentType(MediaType.APPLICATION_JSON).content(link)).andExpect(status().isOk());
        var first = mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(order)).andExpect(status().isOk()).andReturn();
        String id = json.readTree(first.getResponse().getContentAsByteArray()).path("orderId").asText();
        mvc.perform(post("/api/v1/link-sessions").session(session).contentType(MediaType.APPLICATION_JSON).content(link)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/orders/" + id + "/application").session(session)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(order.replace("session-001", "session-002"))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/orders/" + id + "/application").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/orders/" + id + "/application").session(new MockHttpSession())).andExpect(status().isForbidden());
    }
    @Test void linkedOrderRequiresLookupAndBindsTheReturnedContract() throws Exception {
        var session = new MockHttpSession();
        mvc.perform(post("/api/v1/link-sessions").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"1\",\"typeId\":\"1\",\"contractNo\":\"LEASE-123\",\"name\":\"Alice\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("authorized"))
            .andExpect(jsonPath("$.prefill.name").value("Alice"));
        mvc.perform(post("/api/v1/link-sessions").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"1\",\"typeId\":\"1\",\"resumePrefill\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.prefill.name").value("Alice"));
        var created = mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"prefill-01\",\"mode\":\"authorized\",\"customerType\":\"PERSON\",\"name\":\"Alice\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}"))
            .andExpect(status().isOk()).andReturn();
        String id = json.readTree(created.getResponse().getContentAsByteArray()).path("orderId").asText();
        mvc.perform(get("/api/v1/orders/" + id + "/application").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("authorized"))
            .andExpect(jsonPath("$.subject.contractNo").value("LEASE-123"))
            .andExpect(jsonPath("$.customer.applicant.name").value("Alice"));
        org.junit.jupiter.api.Assertions.assertEquals("LEASE-123", db.queryForObject("SELECT contract_no FROM insurance_order WHERE id=?", String.class, id));
        org.junit.jupiter.api.Assertions.assertNotNull(db.queryForObject("SELECT source_snapshot FROM order_customer WHERE order_id=?", String.class, id));
        mvc.perform(post("/api/v1/link-sessions").session(new MockHttpSession()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"1\",\"typeId\":\"1\",\"contractNo\":\"LEASE-123\"}"))
            .andExpect(status().isBadRequest());
    }
    @Test void failedLinkedLookupCreatesNoOrder() throws Exception {
        var session = new MockHttpSession();
        long before = db.queryForObject("SELECT COUNT(*) FROM insurance_order", Long.class);
        mvc.perform(post("/api/v1/link-sessions").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"1\",\"typeId\":\"1\",\"contractNo\":\"FAIL\",\"name\":\"Alice\"}"))
            .andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"prefill-02\",\"mode\":\"authorized\",\"customerType\":\"PERSON\",\"name\":\"Alice\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}"))
            .andExpect(status().isNotFound());
        org.junit.jupiter.api.Assertions.assertEquals(before, db.queryForObject("SELECT COUNT(*) FROM insurance_order", Long.class));
    }
    @Test @org.springframework.transaction.annotation.Transactional void activeContractReusesDraftAndCancelledOrderCanBeReplaced() throws Exception {
        var session = new MockHttpSession();
        String link = "{\"productId\":\"1\",\"typeId\":\"1\",\"contractNo\":\"REUSE-TEST\",\"name\":\"Alice\"}";
        String entry = "{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"reuse-0001\",\"mode\":\"authorized\",\"customerType\":\"PERSON\",\"name\":\"Alice\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}";
        mvc.perform(post("/api/v1/link-sessions").session(session).contentType(MediaType.APPLICATION_JSON).content(link)).andExpect(status().isOk());
        var first = mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(entry)).andExpect(status().isOk()).andReturn();
        String id = json.readTree(first.getResponse().getContentAsByteArray()).path("orderId").asText();
        var originalCreated = db.queryForObject("SELECT created_at FROM order_invoice WHERE order_id=?", String.class, id);
        org.junit.jupiter.api.Assertions.assertTrue(originalCreated.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
        db.update("UPDATE order_invoice SET updated_at=? WHERE order_id=?", "1900-01-01 00:00:00", id);
        org.junit.jupiter.api.Assertions.assertEquals(originalCreated, db.queryForObject("SELECT created_at FROM order_invoice WHERE order_id=?", String.class, id));
        org.junit.jupiter.api.Assertions.assertNotEquals("1900-01-01 00:00:00", db.queryForObject("SELECT updated_at FROM order_invoice WHERE order_id=?", String.class, id));
        mvc.perform(post("/api/v1/link-sessions").session(session).contentType(MediaType.APPLICATION_JSON).content(link)).andExpect(status().isOk());
        var again = mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(entry.replace("reuse-0001", "reuse-0002"))).andExpect(status().isOk()).andReturn();
        org.junit.jupiter.api.Assertions.assertEquals(id, json.readTree(again.getResponse().getContentAsByteArray()).path("orderId").asText());
        mvc.perform(post("/api/v1/orders/" + id + "/cancel").session(session)).andExpect(status().isOk());
        var replacement = mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(entry.replace("reuse-0001", "reuse-0003"))).andExpect(status().isOk()).andReturn();
        String next = json.readTree(replacement.getResponse().getContentAsByteArray()).path("orderId").asText();
        org.junit.jupiter.api.Assertions.assertNotEquals(id, next);
        db.update("UPDATE insurance_order SET status='WAITING_PAYMENT' WHERE id=?", next);
        mvc.perform(post("/api/v1/orders/" + next + "/cancel").session(session)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(entry.replace("reuse-0001", "reuse-0004"))).andExpect(status().isConflict());
    }
    @Test @org.springframework.transaction.annotation.Transactional void rejectedUnderwritingReturnsToDraft() throws Exception {
        var session = new MockHttpSession();
        String link = "{\"productId\":\"1\",\"typeId\":\"1\",\"contractNo\":\"REJECT-TEST\",\"name\":\"Alice\"}";
        String entry = "{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"reject-0001\",\"mode\":\"authorized\",\"customerType\":\"PERSON\",\"name\":\"Alice\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}";
        mvc.perform(post("/api/v1/link-sessions").session(session).contentType(MediaType.APPLICATION_JSON).content(link)).andExpect(status().isOk());
        var created=mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(entry)).andExpect(status().isOk()).andReturn();
        String id=json.readTree(created.getResponse().getContentAsByteArray()).path("orderId").asText();
        var loaded=mvc.perform(get("/api/v1/orders/"+id+"/application").session(session)).andExpect(status().isOk()).andReturn();
        Map data=json.readValue(loaded.getResponse().getContentAsByteArray(),Map.class);
        Map subject=new LinkedHashMap((Map)data.get("subject")); subject.put("coverageStart","2026-08-01"); subject.put("coverageYears",3); subject.put("coverageEnd","2029-07-31");
        Map request=new LinkedHashMap(); request.put("contractNo","REJECT-TEST"); request.put("planId","1"); request.put("coverageIds",List.of("1")); request.put("customer",data.get("customer")); request.put("invoice",data.get("invoice")); request.put("subject",subject); request.put("contact",Map.of("mobile","13800000000")); request.put("code","123456");
        org.mockito.Mockito.when(underwritingGateway.submit(org.mockito.ArgumentMatchers.eq(id),org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.anyString())).thenThrow(new UnderwritingGateway.Rejected());
        mvc.perform(post("/api/v1/orders/"+id+"/underwriting").session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals("DRAFT",db.queryForObject("SELECT status FROM insurance_order WHERE id=?",String.class,id));
        var next=mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(entry.replace("reject-0001","reject-0002"))).andExpect(status().isOk()).andReturn();
        org.junit.jupiter.api.Assertions.assertEquals(id,json.readTree(next.getResponse().getContentAsByteArray()).path("orderId").asText());
    }
    @Test void failedDemoCustomerQueryIsNotReportedAsSuccess() throws Exception {
        long before=db.queryForObject("SELECT COUNT(*) FROM insurance_order",Long.class);
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"fail-test-01\",\"mode\":\"authorized\",\"token\":\"demo-authorized\",\"customerType\":\"PERSON\",\"name\":\"test\",\"certificateNo\":\"FAIL\",\"mobile\":\"13800000000\"}"))
           .andExpect(status().isBadGateway());
        org.junit.jupiter.api.Assertions.assertEquals(before,db.queryForObject("SELECT COUNT(*) FROM insurance_order",Long.class));
    }
    @Test void productAndTypeMustMatch() throws Exception {
        mvc.perform(get("/api/v1/products/1").param("type","999")).andExpect(status().isNotFound());
    }
    @Test void productReturnsCoverageLimitAndDeductible() throws Exception {
        mvc.perform(get("/api/v1/products/1").param("type","1"))
           .andExpect(status().isOk()).andExpect(jsonPath("$.plans[0].coverages[0].LIMIT_AMOUNT").value("同设备金额"))
           .andExpect(jsonPath("$.plans[0].coverages[0].DEDUCTIBLE").value("1000 元或 10%"))
           .andExpect(jsonPath("$.DETAIL.heroImage").value("/hero.jpg"))
           .andExpect(jsonPath("$.DETAIL.heroFeatures[0]").isNotEmpty())
           .andExpect(jsonPath("$.DETAIL.meta[0].key").value("操作人员要求"));
    }
    @Test void tabsAreLoadedFromSelectedProductType() throws Exception {
        mvc.perform(get("/api/v1/products/1").param("type","1"))
           .andExpect(status().isOk()).andExpect(jsonPath("$.TYPE_ID").value("1"))
           .andExpect(jsonPath("$.TYPE_DETAIL.feature.image").value("/product-feature.jpg"))
           .andExpect(jsonPath("$.DETAIL.typeContent").doesNotExist());
        mvc.perform(get("/api/v1/products/1").param("type","2"))
           .andExpect(status().isOk()).andExpect(jsonPath("$.TYPE_ID").value("2"))
           .andExpect(jsonPath("$.TYPE_DETAIL.flow[0].title").value("类别二报案流程（演示）"))
           .andExpect(jsonPath("$.TYPE_DETAIL.feature.image").doesNotExist());
    }
    @Test void legacyTypeContentCopiesOnlyIntoEmptyTypeDetail() throws Exception {
        String legacy="{\"typeContent\":{\"legacy-a\":{\"feature\":{\"text\":\"original\"}},\"legacy-b\":{\"feature\":{\"text\":\"old\"}}}}";
        db.update("INSERT INTO product(id,name,detail,status) VALUES(?,?,?,?)","99","legacy",legacy,"ACTIVE");
        db.update("INSERT INTO product_type(code,product_id,name,detail,status) VALUES(?,?,?,?,?)","legacy-a","99","A",null,"ACTIVE");
        db.update("INSERT INTO product_type(code,product_id,name,detail,status) VALUES(?,?,?,?,?)","legacy-b","99","B","{\"feature\":{\"text\":\"new\"}}","ACTIVE");
        var migration=new LegacyTypeContentMigration(db,json); migration.run(null); migration.run(null);
        String a=db.queryForObject("SELECT detail FROM product_type WHERE code='legacy-a'",String.class);
        String b=db.queryForObject("SELECT detail FROM product_type WHERE code='legacy-b'",String.class);
        org.junit.jupiter.api.Assertions.assertEquals("original",json.readTree(a).path("feature").path("text").asText());
        org.junit.jupiter.api.Assertions.assertEquals("new",json.readTree(b).path("feature").path("text").asText());
        org.junit.jupiter.api.Assertions.assertEquals(legacy,db.queryForObject("SELECT detail FROM product WHERE id=99",String.class));
    }
    @Test @org.springframework.transaction.annotation.Transactional void authorizedFieldsCannotBeChangedAndCoverageMustCoverLease() throws Exception {
        var session=new MockHttpSession();
        var create=mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"auth-test-01\",\"mode\":\"authorized\",\"token\":\"demo-authorized\",\"customerType\":\"PERSON\",\"name\":\"Test\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}"))
                .andExpect(status().isOk()).andReturn();
        Map created=json.readValue(create.getResponse().getContentAsByteArray(),Map.class);
        var loaded=mvc.perform(get("/api/v1/orders/"+created.get("orderId")+"/application").session(session)).andExpect(status().isOk()).andReturn();
        Map response=json.readValue(loaded.getResponse().getContentAsByteArray(),Map.class);
        Map subject=new LinkedHashMap((Map)response.get("subject")); subject.put("coverageStart","2026-08-01"); subject.put("coverageYears",3); subject.put("coverageEnd","2029-07-31");
        Map request=new LinkedHashMap(); request.put("contractNo",subject.get("contractNo")); request.put("planId","1"); request.put("coverageIds",List.of("1")); request.put("customer",response.get("customer")); request.put("invoice",response.get("invoice")); request.put("subject",subject);
        String url="/api/v1/orders/"+response.get("orderId")+"/application";
        Map changedCustomer = new LinkedHashMap((Map) response.get("customer"));
        changedCustomer.put("insuredPersons", List.of(Map.of("name", "Other", "certificateNo", "TEST", "address", "")));
        request.put("customer", changedCustomer);
        mvc.perform(put(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        request.put("customer", response.get("customer"));
        mvc.perform(put(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isOk()).andExpect(jsonPath("$.totalPremium").value(620.00));
        String planDetail=db.queryForObject("SELECT detail FROM order_plan WHERE order_id=?",String.class,response.get("orderId"));
        var snapshot=json.readTree(planDetail).path("coverages").get(0);
        org.junit.jupiter.api.Assertions.assertEquals("同设备金额",snapshot.path("LIMIT_AMOUNT").asText());
        org.junit.jupiter.api.Assertions.assertEquals("1000 元或 10%",snapshot.path("DEDUCTIBLE").asText());
        subject.put("deviceName","changed");
        mvc.perform(put(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isForbidden());
        subject.put("deviceName","轮式拖拉机"); subject.put("coverageYears",1); subject.put("coverageEnd","2027-07-31");
        mvc.perform(put(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        subject.put("coverageStart","2026-08-02"); subject.put("coverageYears",3); subject.put("coverageEnd","2029-08-01");
        mvc.perform(put(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
    }
    @Test void orderEntrySavesSelectedPlanAndRequiresSession() throws Exception {
        var session=new MockHttpSession();
        String payload="{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"2\",\"requestId\":\"manual-test-01\",\"mode\":\"manual\",\"customerType\":\"PERSON\",\"name\":\"Test\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}";
        var first=mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk()).andReturn();
        var created=json.readTree(first.getResponse().getContentAsByteArray()); String id=created.path("orderId").asText();
        org.junit.jupiter.api.Assertions.assertEquals("/m/order/apply?orderId="+id,created.path("pageUrl").asText());
        var second=mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk()).andReturn();
        org.junit.jupiter.api.Assertions.assertEquals(id,json.readTree(second.getResponse().getContentAsByteArray()).path("orderId").asText());
        var application = mvc.perform(get("/api/v1/orders/"+id+"/application").session(session)).andExpect(status().isOk())
           .andExpect(jsonPath("$.mode").value("manual")).andExpect(jsonPath("$.planId").value("2"))
           .andExpect(jsonPath("$.product.TYPE_ID").value("1")).andExpect(jsonPath("$.customer.applicant.name").value("Test"))
           .andExpect(jsonPath("$.coverages[0].ID").value("1")).andReturn();
        Map data=json.readValue(application.getResponse().getContentAsByteArray(),Map.class);
        Map customerData=(Map)data.get("customer"), applicant=(Map)customerData.get("applicant");
        applicant.put("name", "Updated");
        Map subject=new LinkedHashMap(Map.of("contractNo","MANUAL-1","deviceName","设备","coverageStart","2026-08-01","coverageEnd","2027-07-31","coverageYears",1));
        Map request=new LinkedHashMap(Map.of("contractNo","MANUAL-1","planId","2","coverageIds",List.of("1"),"customer",customerData,"subject",subject,"invoice",data.get("invoice")));
        String saveUrl="/api/v1/orders/"+id+"/application";
        mvc.perform(put(saveUrl).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        customerData.put("insuredPersons",List.of(Map.of("name","Updated","certificateNo","TEST","address","")));
        mvc.perform(put(saveUrl).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals("Updated",json.readTree(db.queryForObject("SELECT detail FROM order_customer WHERE order_id=?",String.class,id)).path("insuredPersons").get(0).path("name").asText());
        org.junit.jupiter.api.Assertions.assertEquals("Updated",json.readTree(db.queryForObject("SELECT detail FROM order_invoice WHERE order_id=?",String.class,id)).path("title").asText());
        applicant.put("customerType", "COMPANY");
        Map invoice = (Map) request.get("invoice");
        invoice.put("type", "SPECIAL"); invoice.put("title", "Other"); invoice.put("taxNumber", "Other"); invoice.put("address", "Other");
        mvc.perform(put(saveUrl).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        applicant.put("address", "Company address");
        customerData.put("insuredPersons",List.of(Map.of("name","Updated","certificateNo","TEST","address","Company address")));
        mvc.perform(put(saveUrl).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isOk());
        var savedInvoice=json.readTree(db.queryForObject("SELECT detail FROM order_invoice WHERE order_id=?",String.class,id));
        org.junit.jupiter.api.Assertions.assertEquals("SPECIAL",savedInvoice.path("type").asText());
        org.junit.jupiter.api.Assertions.assertEquals("Updated",savedInvoice.path("title").asText());
        org.junit.jupiter.api.Assertions.assertEquals("TEST",savedInvoice.path("taxNumber").asText());
        org.junit.jupiter.api.Assertions.assertEquals("Company address",savedInvoice.path("address").asText());
        mvc.perform(get("/api/v1/orders/"+id+"/application")).andExpect(status().isForbidden());
        org.junit.jupiter.api.Assertions.assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM order_plan WHERE order_id=? AND plan_id='2'",Integer.class,id));
    }
    @Test @org.springframework.transaction.annotation.Transactional void confirmSavesSnapshotsAndCallsUpstreamOnce() throws Exception {
        var session=new MockHttpSession();
        var created=mvc.perform(post("/api/v1/orders").session(session).contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"confirm-test-01\",\"mode\":\"authorized\",\"token\":\"demo-authorized\",\"customerType\":\"PERSON\",\"name\":\"Test\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}"))
            .andExpect(status().isOk()).andReturn();
        String id=json.readTree(created.getResponse().getContentAsByteArray()).path("orderId").asText();
        var loaded=mvc.perform(get("/api/v1/orders/"+id+"/application").session(session)).andReturn();
        Map response=json.readValue(loaded.getResponse().getContentAsByteArray(),Map.class);
        Map subject=new LinkedHashMap((Map)response.get("subject")); subject.put("coverageStart","2026-08-01"); subject.put("coverageYears",3); subject.put("coverageEnd","2029-07-31");
        Map request=new LinkedHashMap(); request.put("contractNo",subject.get("contractNo")); request.put("planId","1"); request.put("coverageIds",List.of("1")); request.put("customer",response.get("customer")); request.put("invoice",response.get("invoice")); request.put("subject",subject); request.put("contact",Map.of("mobile","13800000000","email","test@example.com")); request.put("code","123456");
        org.mockito.Mockito.when(underwritingGateway.submit(org.mockito.ArgumentMatchers.eq(id),org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.eq("123456"))).thenReturn(Map.of("cashierUrl","https://cashier.example.com/pay","reference","upstream-1"));
        String url="/api/v1/orders/"+id+"/underwriting";
        String originalDetail=db.queryForObject("SELECT detail FROM order_customer WHERE order_id=?",String.class,id);
        org.mockito.Mockito.doThrow(new UnderwritingGateway.NotConfigured()).when(underwritingGateway).verifyCode(id,"13800000000","123456");
        mvc.perform(post(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request)))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").value("上游验证码校验接口尚未接入"));
        org.junit.jupiter.api.Assertions.assertEquals(originalDetail,db.queryForObject("SELECT detail FROM order_customer WHERE order_id=?",String.class,id));
        org.junit.jupiter.api.Assertions.assertEquals("DRAFT",db.queryForObject("SELECT status FROM insurance_order WHERE id=?",String.class,id));
        org.mockito.Mockito.verify(underwritingGateway,org.mockito.Mockito.never()).submit(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.anyString());
        org.mockito.Mockito.doThrow(new UnderwritingGateway.VerificationRejected()).when(underwritingGateway).verifyCode(id,"13800000000","123456");
        mvc.perform(post(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals(originalDetail,db.queryForObject("SELECT detail FROM order_customer WHERE order_id=?",String.class,id));
        org.mockito.Mockito.doNothing().when(underwritingGateway).verifyCode(id,"13800000000","123456");
        org.mockito.Mockito.clearInvocations(underwritingGateway);
        mvc.perform(post(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isOk()).andExpect(jsonPath("$.cashierUrl").value("https://cashier.example.com/pay")).andExpect(jsonPath("$.reference").doesNotExist());
        mvc.perform(post(url).session(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isConflict());
        var callOrder=org.mockito.Mockito.inOrder(underwritingGateway);
        callOrder.verify(underwritingGateway).verifyCode(id,"13800000000","123456");
        callOrder.verify(underwritingGateway).submit(org.mockito.ArgumentMatchers.eq(id),org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.eq("123456"));
        org.mockito.Mockito.verify(underwritingGateway,org.mockito.Mockito.times(1)).verifyCode(id,"13800000000","123456");
        org.mockito.Mockito.verify(underwritingGateway,org.mockito.Mockito.times(1)).submit(org.mockito.ArgumentMatchers.eq(id),org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.eq("123456"));
        var order=db.queryForMap("SELECT status,extra FROM insurance_order WHERE id=?",id);
        org.junit.jupiter.api.Assertions.assertEquals("WAITING_PAYMENT",order.get("STATUS"));
        org.junit.jupiter.api.Assertions.assertEquals("upstream-1",json.readTree(order.get("EXTRA").toString()).path("reference").asText());
        String detail=db.queryForObject("SELECT detail FROM order_customer WHERE order_id=?",String.class,id);
        org.junit.jupiter.api.Assertions.assertEquals("test@example.com",json.readTree(detail).path("contact").path("email").asText());
        org.junit.jupiter.api.Assertions.assertEquals("2029-07-31 23:59:59",json.readTree(detail).path("protection").path("coverageEnd").asText());
        org.junit.jupiter.api.Assertions.assertFalse(detail.contains("123456"));
        var otherSession=new MockHttpSession();
        mvc.perform(post("/api/v1/link-sessions").session(otherSession).contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"1\",\"typeId\":\"1\",\"contractNo\":\"OTHER-LEASE\",\"name\":\"Test\"}")).andExpect(status().isOk());
        var other=mvc.perform(post("/api/v1/orders").session(otherSession).contentType(MediaType.APPLICATION_JSON).content("{\"productId\":\"1\",\"typeId\":\"1\",\"planId\":\"1\",\"requestId\":\"confirm-test-02\",\"mode\":\"authorized\",\"customerType\":\"PERSON\",\"name\":\"Test\",\"certificateNo\":\"TEST\",\"mobile\":\"13800000000\"}")).andExpect(status().isOk()).andReturn();
        String otherId=json.readTree(other.getResponse().getContentAsByteArray()).path("orderId").asText();
        request.put("contractNo", "OTHER-LEASE"); subject.put("contractNo", "OTHER-LEASE");
        org.mockito.Mockito.when(underwritingGateway.submit(org.mockito.ArgumentMatchers.eq(otherId),org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.anyString())).thenThrow(new RuntimeException("timeout"));
        String otherUrl="/api/v1/orders/"+otherId+"/underwriting";
        mvc.perform(post(otherUrl).session(otherSession).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isBadGateway());
        org.junit.jupiter.api.Assertions.assertEquals("SUBMIT_UNKNOWN",db.queryForObject("SELECT status FROM insurance_order WHERE id=?",String.class,otherId));
        mvc.perform(post(otherUrl).session(otherSession).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andExpect(status().isConflict());
        org.mockito.Mockito.verify(underwritingGateway,org.mockito.Mockito.times(1)).submit(org.mockito.ArgumentMatchers.eq(otherId),org.mockito.ArgumentMatchers.anyMap(),org.mockito.ArgumentMatchers.anyString());
    }
}
