package cn.insurance.portal;

import org.h2.api.Trigger;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** H2 audit trigger; existing rows with unknown creation times remain null. */
public final class AuditTimestampTrigger implements Trigger {
    private int created = -1, updated = -1, contract = -1, status = -1, activeContract = -1;
    public void init(Connection c, String schema, String name, String table, boolean before, int type) throws SQLException {
        try (ResultSet columns = c.getMetaData().getColumns(null, schema, table, null)) {
            while (columns.next()) {
                if ("CREATED_AT".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) created = columns.getInt("ORDINAL_POSITION") - 1;
                if ("UPDATED_AT".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) updated = columns.getInt("ORDINAL_POSITION") - 1;
                if ("INSURANCE_ORDER".equalsIgnoreCase(table)) {
                    if ("CONTRACT_NO".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) contract = columns.getInt("ORDINAL_POSITION") - 1;
                    if ("STATUS".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) status = columns.getInt("ORDINAL_POSITION") - 1;
                    if ("ACTIVE_CONTRACT".equalsIgnoreCase(columns.getString("COLUMN_NAME"))) activeContract = columns.getInt("ORDINAL_POSITION") - 1;
                }
            }
        }
        if (created < 0 || updated < 0 || ("INSURANCE_ORDER".equalsIgnoreCase(table) && (contract < 0 || status < 0 || activeContract < 0))) throw new SQLException("Audit columns missing: " + table);
    }
    public void fire(Connection c, Object[] oldRow, Object[] newRow) {
        String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        if (oldRow == null) { newRow[created] = now; newRow[updated] = now; }
        else { newRow[created] = oldRow[created]; newRow[updated] = now; }
        if (activeContract >= 0) {
            String value = java.util.Objects.toString(newRow[contract], "").trim();
            String state = java.util.Objects.toString(newRow[status], "");
            newRow[activeContract] = value.isEmpty() || "CANCELLED".equals(state) || "FAILED".equals(state) ? null : value;
        }
    }
    public void close() { }
    public void remove() { }
}
