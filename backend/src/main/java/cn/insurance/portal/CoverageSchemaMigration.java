package cn.insurance.portal;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;

/** Move legacy plan-specific values only when they can be represented unambiguously. */
@Component
@Order(-10)
public class CoverageSchemaMigration implements CommandLineRunner {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public CoverageSchemaMigration(JdbcTemplate db, ObjectMapper json) { this.db = db; this.json = json; }

    @Override public void run(String... args) throws Exception {
        Set<String> columns = new HashSet<>();
        try (Connection c = Objects.requireNonNull(db.getDataSource()).getConnection();
             ResultSet rs = c.getMetaData().getColumns(c.getCatalog(), c.getSchema(), null, null)) {
            while (rs.next()) if ("plan_coverage".equalsIgnoreCase(rs.getString("TABLE_NAME"))) columns.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
        }
        boolean hasRequired = columns.contains("required_flag"), hasPremium = columns.contains("premium");
        if (!hasRequired && !hasPremium) return;
        String sql = "SELECT c.id,c.detail" + (hasRequired ? ",pc.required_flag" : "") + (hasPremium ? ",pc.premium" : "") + " FROM coverage c JOIN plan_coverage pc ON pc.coverage_id=c.id ORDER BY c.id";
        Map<Object,Map<String,Object>> updates = new LinkedHashMap<>();
        for (Map<String,Object> row : db.queryForList(sql)) {
            Object id = row.get("ID");
            Map<String,Object> detail = updates.get(id);
            if (detail == null) {
                String raw = Objects.toString(row.get("DETAIL"), "");
                detail = raw.isBlank() ? new LinkedHashMap<>() : json.readValue(raw, new TypeReference<LinkedHashMap<String,Object>>() {});
                updates.put(id, detail);
            }
            // Existing detail is authoritative. Track values filled from legacy rows separately.
            mergeLegacy(detail, "required", row.get("REQUIRED_FLAG"), hasRequired, id);
            mergeLegacy(detail, "premium", row.get("PREMIUM"), hasPremium, id);
        }
        for (var entry : updates.entrySet()) {
            Map<String,Object> copy = new LinkedHashMap<>(entry.getValue());
            copy.remove("__legacy_required"); copy.remove("__legacy_premium");
            try { cn.insurance.portal.service.CoverageConfig.normalize(new LinkedHashMap<>(Map.of("DETAIL", json.writeValueAsString(copy))), json); }
            catch (RuntimeException e) { throw new IllegalStateException("责任 " + entry.getKey() + " 配置无效，迁移已停止", e); }
        }
        for (var entry : updates.entrySet()) {
            Map<String,Object> detail = entry.getValue();
            detail.remove("__legacy_required"); detail.remove("__legacy_premium");
            db.update("UPDATE coverage SET detail=? WHERE id=?", json.writeValueAsString(detail), entry.getKey());
        }
        if (hasRequired) db.execute("ALTER TABLE plan_coverage DROP COLUMN required_flag");
        if (hasPremium) db.execute("ALTER TABLE plan_coverage DROP COLUMN premium");
    }

    private void mergeLegacy(Map<String,Object> detail, String key, Object value, boolean available, Object id) {
        String marker = "__legacy_" + key;
        if (!detail.containsKey(key)) {
            if (!available || value == null) throw new IllegalStateException("责任 " + id + " 缺少 " + key + "，请先完成迁移配置");
            detail.put(key, value); detail.put(marker, true);
        } else if (Boolean.TRUE.equals(detail.get(marker))) {
            boolean matches = key.equals("premium") ? new BigDecimal(detail.get(key).toString()).compareTo(new BigDecimal(value.toString())) == 0 : Objects.equals(detail.get(key), value);
            if (!matches) throw new IllegalStateException("责任 " + id + " 在不同方案的 " + key + " 不一致，无法自动迁移");
        }
    }
}
