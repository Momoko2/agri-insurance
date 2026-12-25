package cn.insurance.portal.service;

import cn.insurance.portal.dao.ProductDao;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 产品详情组装：产品、类别、方案与保障责任的聚合展示。 */
@Service
public class ProductService {
    private final ProductDao productDao;
    private final ObjectMapper json;

    public ProductService(ProductDao productDao, ObjectMapper json) {
        this.productDao = productDao;
        this.json = json;
    }

    private ResponseStatusException error(HttpStatus code, String message) { return new ResponseStatusException(code, message); }
    private String str(Object v) { return v == null ? "" : v.toString().trim(); }

    public Map<String,Object> getProduct(String product, String type) {
        try {
            if (!product.matches("[1-9][0-9]*") || Long.parseLong(product) <= 0) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw error(HttpStatus.BAD_REQUEST, "Invalid product ID");
        }
        try {
            if (!type.matches("[1-9][0-9]*") || Long.parseLong(type) <= 0) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) { throw error(HttpStatus.BAD_REQUEST, "Invalid product type ID"); }
        var rows = productDao.findProductWithType(product, type);
        if (rows.isEmpty()) {
            throw error(HttpStatus.NOT_FOUND, "产品或产品类型不存在");
        }
        Map<String,Object> result = new LinkedHashMap<>(rows.get(0));
        try {
            Map<String,Object> detail = json.readValue(
                str(result.get("DETAIL")).isEmpty() ? "{}" : str(result.get("DETAIL")),
                new TypeReference<Map<String,Object>>() {});
            detail.remove("typeContent");
            result.put("DETAIL", detail);
            result.put("TYPE_DETAIL", json.readValue(
                str(result.get("TYPE_DETAIL")).isEmpty() ? "{}" : str(result.get("TYPE_DETAIL")),
                new TypeReference<Map<String,Object>>() {}));
        } catch (Exception e) {
            throw error(HttpStatus.INTERNAL_SERVER_ERROR, "产品或类别资料配置有误");
        }
        result.put("ID", str(result.get("ID")));
        result.put("readingMaterials", cn.insurance.portal.ProductDocuments.forProduct(product));
        result.put("welcomeNotice", cn.insurance.portal.ProductDocuments.welcomeForProduct(product));
        result.put("TYPE_ID", str(result.get("TYPE_ID")));
        var plans = productDao.findPlansByType(type);
        for (var p : plans) {
            String planId = str(p.get("ID"));
            p.put("ID", planId);
            var coverages = productDao.findCoveragesByPlan(planId);
            for (var coverage : coverages) { CoverageConfig.normalize(coverage, json); coverage.put("ID", str(coverage.get("ID"))); }
            p.put("coverages", coverages);
        }
        result.put("plans", plans);
        return result;
    }
}
