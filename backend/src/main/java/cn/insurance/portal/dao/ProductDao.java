package cn.insurance.portal.dao;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Map;

/** 产品、产品类别、方案、保障责任的统一查询入口。 */
@Repository
public class ProductDao {
    private final JdbcTemplate db;

    public ProductDao(JdbcTemplate db) { this.db = db; }

    /** 查询产品及其类别（均需 ACTIVE），返回列别名为 ID/NAME/DESCRIPTION/DETAIL/TYPE_ID/TYPE_DETAIL。 */
    public List<Map<String,Object>> findProductWithType(String productId, String typeId) {
        return db.queryForList(
            "SELECT p.id AS ID,p.name AS NAME,p.description AS DESCRIPTION,p.detail AS DETAIL,t.id AS TYPE_ID,t.detail AS TYPE_DETAIL "
            + "FROM product p INNER JOIN product_type t ON t.product_id=p.id "
            + "WHERE p.id=? AND t.id=? AND p.status='ACTIVE' AND t.status='ACTIVE'",
            productId, typeId);
    }

    /** 查询类别下全部启用方案。 */
    public List<Map<String,Object>> findPlansByType(String typeId) {
        return db.queryForList(
            "SELECT id AS ID,name AS NAME,description AS DESCRIPTION FROM plan "
            + "WHERE product_type_id=? AND status='ACTIVE' ORDER BY id",
            typeId);
    }

    /** 查询方案下全部启用责任（含必选标记与保费）。 */
    public List<Map<String,Object>> findCoveragesByPlan(String planId) {
        return db.queryForList(
            "SELECT c.id AS ID,c.name AS NAME,c.description AS DESCRIPTION,c.limit_amount AS LIMIT_AMOUNT,c.deductible AS DEDUCTIBLE,c.detail AS DETAIL,pc.coverage_type AS COVERAGE_TYPE "
            + "FROM plan_coverage pc INNER JOIN coverage c ON c.id=pc.coverage_id "
            + "WHERE pc.plan_id=? AND c.status='ACTIVE' ORDER BY pc.sort_order",
            planId);
    }

    /** 查询方案下全部启用责任，小写别名 required/premium 供订单保存逻辑使用。 */
    public List<Map<String,Object>> findCoveragesForSave(String planId) {
        return db.queryForList(
            "SELECT c.id,c.name,c.description,c.limit_amount AS LIMIT_AMOUNT,c.deductible AS DEDUCTIBLE,c.detail AS DETAIL,pc.coverage_type AS COVERAGE_TYPE "
            + "FROM plan_coverage pc INNER JOIN coverage c ON c.id=pc.coverage_id "
            + "WHERE pc.plan_id=? AND c.status='ACTIVE' ORDER BY pc.sort_order",
            planId);
    }

    /** 查询建单时方案的必选责任。 */
    public List<Map<String,Object>> findRequiredCoverages(String planId) {
        return findCoveragesForSave(planId);
    }

    /** 统计方案在指定类别下是否可用（存在且启用），返回 1 表示可用。 */
    public int countActivePlan(String planId, String typeId) {
        Integer count = db.queryForObject(
            "SELECT COUNT(*) FROM plan WHERE id=? AND product_type_id=? AND status='ACTIVE'",
            Integer.class, planId, typeId);
        return count == null ? 0 : count;
    }

    /** 按类别校验并查询方案名称。 */
    public List<Map<String,Object>> findPlanByIdAndType(String planId, String typeId) {
        return db.queryForList(
            "SELECT id,name FROM plan WHERE id=? AND product_type_id=? AND status='ACTIVE'",
            planId, typeId);
    }
}
