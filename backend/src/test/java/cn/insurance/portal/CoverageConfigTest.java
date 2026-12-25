package cn.insurance.portal;

import cn.insurance.portal.service.CoverageConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class CoverageConfigTest {
    @Test
    void onlyBooleanTrueMarksMainWithoutChangingRequiredOrPremium() {
        ObjectMapper json = new ObjectMapper();
        for (String main : new String[]{"true", "false", "\"true\"", "null"}) {
            var row = new LinkedHashMap<String, Object>(Map.of("DETAIL", "{\"main\":" + main + ",\"required\":true,\"premium\":620}"));
            CoverageConfig.normalize(row, json);
            assertEquals("true".equals(main), row.get("MAIN"));
            assertEquals(true, row.get("REQUIRED"));
            assertEquals("620", row.get("PREMIUM").toString());
        }
        var legacy = new LinkedHashMap<String, Object>(Map.of("DETAIL", "{\"required\":false,\"premium\":0}"));
        CoverageConfig.normalize(legacy, json);
        assertEquals(false, legacy.get("MAIN"));
    }
}
