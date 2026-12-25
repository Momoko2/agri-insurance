package cn.insurance.portal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.annotation.Order;
import org.springframework.transaction.annotation.Transactional;

/** 演示数据初始化：仅在 app.demo-enabled=true 时创建演示产品、类别、方案与责任配置。 */
@Component
@Order(0)
public class DemoData implements CommandLineRunner {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final boolean enabled;

    public DemoData(JdbcTemplate db, ObjectMapper json, @Value("${app.demo-enabled:false}") boolean enabled) {
        this.db = db;
        this.json = json;
        this.enabled = enabled;
    }

    @Override
    @Transactional
    public void run(String... args) throws Exception {
        if (!enabled) {
            return;
        }
        String detail = """
            {"heroImage":"/hero.jpg","meta":[{"key":"操作人员要求","value":"18-65 周岁，持有效操作证"},{"key":"保障期限","value":"保险期限需覆盖融资租赁期限"},{"key":"保障区域","value":"全国（不含港澳台及青海、西藏、海南）"},{"key":"保单生效日","value":"T+1 或指定日期"},{"key":"购买份数","value":"每台机械限投 1 份"},{"key":"共同被保险人","value":"江苏法巴农科设备金融租赁有限公司"}],"documents":[{"title":"投保须知（演示）","url":"/demo-document.html#notice"},{"title":"个人信息授权书（演示）","url":"/demo-document.html#privacy"},{"title":"保险条款（演示）","url":"/demo-document.html#terms"},{"title":"责任免除（演示）","url":"/demo-document.html#exclusions"}],"typeContent":{"agri":{"feature":{"image":"/product-feature.jpg","text":"产品特色以正式产品资料为准。"},"flow":[{"title":"出险报案","content":"请按保单载明的方式及时报案。"},{"title":"现场查勘","content":"保险公司安排查勘并告知后续流程。"},{"title":"提交资料","content":"按照保险公司要求提交理赔资料。"},{"title":"核定与赔付","content":"具体赔付以保险条款和核定结果为准。"}],"faq":[{"title":"保险期限如何选择？","content":"保险期限应覆盖融资租赁期限，具体以保险合同为准。"},{"title":"如何获取保单和发票？","content":"以承保后保险公司提供的方式为准。"}]}}}
            """;
        ObjectNode defaults = (ObjectNode) json.readTree(detail);
        var initialTypeContent = defaults.remove("typeContent").path("agri");
        defaults.put("heroBrand", "华泰财险");
        defaults.put("heroPartner", "江苏法巴金租");
        defaults.put("heroSubtitle", "江苏法巴金租融资客户专属方案");
        defaults.putArray("heroFeatures")
            .add("农业机械设备风险保障，按方案选择保障责任")
            .add("基础保障与扩展责任可按实际需求搭配")
            .add("线上填写投保资料，保障内容以正式保单为准");
        if (!exists("SELECT COUNT(*) FROM product WHERE id=?", "1")) {
            db.update("INSERT INTO product(name,description,detail,status) VALUES(?,?,?,?)",
                 "农用机械设备保险", "为农业机械设备提供风险保障", json.writeValueAsString(defaults), "ACTIVE");
        } else {
            mergeProductDetailDefaults(defaults);
        }
        ensureType("agri", "农机设备", json.writeValueAsString(initialTypeContent));
        ensurePlan("basic", "agri", "基础版", "覆盖设备基础风险");
        ensurePlan("plus", "agri", "提升版", "按需扩展保障责任");
        String[][] coverages = {
            {"base", "机身损失", "620.00", "同设备金额", "1000 元或 10%"},
            {"collision", "碰撞、倾覆扩展条款", "90.00", "同主险保额", "1000 元或 10%"},
            {"fire", "自燃损失扩展条款", "70.00", "同主险保额", "1000 元或 15%"},
            {"theft", "盗抢扩展条款", "90.00", "同主险保额", "1000 元或 10%"}};
        for (int i = 0; i < coverages.length; i++) {
            if (!exists("SELECT COUNT(*) FROM coverage WHERE code=?", coverages[i][0])) {
                String coverageDetail = json.writeValueAsString(java.util.Map.of("main", i == 0, "required", i == 0, "premium", new java.math.BigDecimal(coverages[i][2])));
                db.update("INSERT INTO coverage(code,name,description,limit_amount,deductible,detail,status) VALUES(?,?,?,?,?,?,?)",
                    coverages[i][0], coverages[i][1], "具体保障以正式条款为准", coverages[i][3], coverages[i][4], coverageDetail, "ACTIVE");
            }
            for (String plan : new String[]{"basic", "plus"}) {
                if (plan.equals("plus") || i == 0) {
                    ensurePlanCoverage(plan, coverages[i][0], i);
                }
            }
        }
        ensureOptionCoverage("third-party", "第三者责任", "120", 10);
        ensureOptionCoverage("operator", "操作人员责任", "80", 11);
        db.update("UPDATE plan_coverage SET coverage_type='设备损失扩展' WHERE coverage_type IS NULL AND coverage_id IN (SELECT id FROM coverage WHERE code IN ('collision','fire','theft'))");
        fillMissingCoverageLimits();
        ensureAlternativeType();
    }

    private boolean exists(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args) > 0;
    }

    private void ensureOptionCoverage(String code, String name, String basePremium, int sort) {
        if (!exists("SELECT COUNT(*) FROM coverage WHERE code=?", code)) {
            String detail = "{\"main\":false,\"required\":false,\"premium\":0,\"options\":[{\"name\":\"不投保\",\"value\":\"0\",\"amount\":\"0\"},{\"name\":\"10万\",\"value\":\"100000\",\"amount\":\"" + basePremium + "\"},{\"name\":\"20万\",\"value\":\"200000\",\"amount\":\"" + new java.math.BigDecimal(basePremium).multiply(new java.math.BigDecimal("2")) + "\"}]}";
            db.update("INSERT INTO coverage(code,name,description,detail,status) VALUES(?,?,?,?,?)", code, name, "演示责任", detail, "ACTIVE");
        }
        for (String plan : new String[]{"basic", "plus"}) ensurePlanCoverage(plan, code, sort);
    }

    private long typeId(String code) { return db.queryForObject("SELECT id FROM product_type WHERE code=?", Long.class, code); }
    private long planId(String code) { return db.queryForObject("SELECT id FROM plan WHERE code=?", Long.class, code); }
    private long coverageId(String code) { return db.queryForObject("SELECT id FROM coverage WHERE code=?", Long.class, code); }

    private void ensureType(String code, String name, String detail) {
        if (!exists("SELECT COUNT(*) FROM product_type WHERE code=?", code)) {
            db.update("INSERT INTO product_type(code,product_id,name,detail,status) VALUES(?,?,?,?,?)", code, 1L, name, detail, "ACTIVE");
        } else if (!exists("SELECT COUNT(*) FROM product_type WHERE code=? AND product_id=?", code, 1L)) {
            throw new IllegalStateException("Duplicate demo type code: " + code);
        } else {
            db.update("UPDATE product_type SET detail=? WHERE code=? AND (detail IS NULL OR TRIM(detail)='')", detail, code);
        }
    }

    private void ensurePlan(String code, String type, String name, String description) {
        long typeId = typeId(type);
        if (!exists("SELECT COUNT(*) FROM plan WHERE code=?", code)) {
            db.update("INSERT INTO plan(code,product_type_id,name,description,status) VALUES(?,?,?,?,?)", code, typeId, name, description, "ACTIVE");
        } else if (!exists("SELECT COUNT(*) FROM plan WHERE code=? AND product_type_id=?", code, typeId)) {
            throw new IllegalStateException("Duplicate demo plan code: " + code);
        }
    }

    private void ensurePlanCoverage(String plan, String coverage, int order) {
        long planId = planId(plan), coverageId = coverageId(coverage);
        if (!exists("SELECT COUNT(*) FROM plan_coverage WHERE plan_id=? AND coverage_id=?", planId, coverageId)) {
            db.update("INSERT INTO plan_coverage(plan_id,coverage_id,sort_order) VALUES(?,?,?)", planId, coverageId, order);
        }
    }

    /** 已有演示数据时，为空的责任限额/免赔字段补充默认值。 */
    private void fillMissingCoverageLimits() {
        String[][] limits = {
            {"base", "同设备金额", "1000 元或 10%"},
            {"collision", "同主险保额", "1000 元或 10%"},
            {"fire", "同主险保额", "1000 元或 15%"},
            {"theft", "同主险保额", "1000 元或 10%"}};
        for (var limit : limits) {
            db.update(
                "UPDATE coverage SET limit_amount=COALESCE(NULLIF(limit_amount,''),?),deductible=COALESCE(NULLIF(deductible,''),?) "
                + "WHERE code=? AND EXISTS (SELECT 1 FROM plan_coverage pc JOIN plan p ON p.id=pc.plan_id JOIN product_type t ON t.id=p.product_type_id "
                + "WHERE pc.coverage_id=coverage.id AND t.product_id=1)",
                limit[1], limit[2], limit[0]);
        }
    }

    /** 已有演示数据时，仅合并产品 detail 中缺失的键，不覆盖已配置内容。 */
    private void mergeProductDetailDefaults(ObjectNode defaults) throws Exception {
        String existing = db.queryForObject("SELECT detail FROM product WHERE id=1", String.class);
        var parsed = json.readTree(existing == null || existing.isBlank() ? "{}" : existing);
        if (!(parsed instanceof ObjectNode current)) {
            throw new IllegalStateException("演示产品 detail 必须为 JSON 对象");
        }
        defaults.fields().forEachRemaining(entry -> {
            if (!current.has(entry.getKey())) {
                current.set(entry.getKey(), entry.getValue());
            }
        });
        db.update("UPDATE product SET detail=? WHERE id=1", json.writeValueAsString(current));
    }

    /** 补充第二个演示产品类别，展示按类别加载产品资料的能力。 */
    private void ensureAlternativeType() throws Exception {
        String alternate = """
          {"feature":{"text":"演示类别二：这里展示该产品类别专属的产品特色。"},"flow":[{"title":"类别二报案流程（演示）","content":"请根据本类别正式流程提交报案。"}],"faq":[{"title":"类别二常见问题（演示）","content":"具体内容以该类别正式产品资料为准。"}]}
          """;
        ensureType("agri-demo-other", "农机设备类别二（演示）", alternate);
        ensurePlan("demo-other-basic", "agri-demo-other", "基础版", "类别二演示方案");
        ensurePlanCoverage("demo-other-basic", "base", 0);
    }
}
