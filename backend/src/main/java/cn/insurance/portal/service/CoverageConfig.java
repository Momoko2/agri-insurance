package cn.insurance.portal.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;

/** Normalizes configured terms and keeps pricing on the server. */
public final class CoverageConfig {
    private CoverageConfig() { }
    public static void normalize(Map<String,Object> row, ObjectMapper json) {
        try {
            String raw = Objects.toString(row.get("DETAIL"), "");
            Map<String,Object> detail = raw.isBlank() ? new LinkedHashMap<>() : json.readValue(raw, new TypeReference<Map<String,Object>>() {});
            if (!(detail.get("required") instanceof Boolean required)) throw new IllegalArgumentException();
            BigDecimal premium = money(detail.get("premium"));
            Object options = detail.get("options");
            if (options != null) {
                if (!(options instanceof List<?> list) || list.isEmpty()) throw new IllegalArgumentException();
                Set<String> values = new HashSet<>();
                for (Object item : list) {
                    if (!(item instanceof Map<?,?> option) || Objects.toString(option.get("name"), "").isBlank()) throw new IllegalArgumentException();
                    String value = Objects.toString(option.get("value"), "");
                    if (value.isBlank() || !values.add(value) || new BigDecimal(value).signum() < 0) throw new IllegalArgumentException();
                    BigDecimal amount = money(option.get("amount"));
                    if (new BigDecimal(value).signum() == 0 && amount.signum() != 0) throw new IllegalArgumentException();
                }
            }
            row.put("MAIN", Boolean.TRUE.equals(detail.get("main")));
            row.put("REQUIRED", required); row.put("PREMIUM", premium); row.put("DETAIL", detail);
        } catch (Exception e) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "责任配置有误", e); }
    }
    public static BigDecimal money(Object value) {
        BigDecimal n = new BigDecimal(Objects.toString(value, ""));
        if (n.signum() < 0 || n.scale() > 2) throw new IllegalArgumentException();
        return n;
    }
}
