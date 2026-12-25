package cn.insurance.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 将产品 detail 中的旧版按类别内容迁移到空的 product_type.detail，绝不覆盖已配置内容。 */
@Component
@Order(100)
public class LegacyTypeContentMigration implements ApplicationRunner {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public LegacyTypeContentMigration(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        for (var row : db.queryForList(
            "SELECT t.id AS TYPE_ID,t.code AS TYPE_CODE,p.detail AS PRODUCT_DETAIL "
            + "FROM product_type t JOIN product p ON p.id=t.product_id "
            + "WHERE (t.detail IS NULL OR TRIM(t.detail)='') AND p.detail IS NOT NULL")) {
            String raw = row.get("PRODUCT_DETAIL").toString();
            if (raw.isBlank()) {
                continue;
            }
            JsonNode root = json.readTree(raw);
            JsonNode content = root.path("typeContent").path(row.get("TYPE_CODE").toString());
            if (content.isObject()) {
                db.update(
                    "UPDATE product_type SET detail=? WHERE id=? AND (detail IS NULL OR TRIM(detail)='')",
                    json.writeValueAsString(content),
                    row.get("TYPE_ID"));
            }
        }
    }
}
