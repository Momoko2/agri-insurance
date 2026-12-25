import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** One-time migration for the previous local H2 schema. Requires empty order/policy tables. */
public class MigrateLocalH2 {
    static long insert(Connection c, String sql, Object... values) throws Exception {
        try (PreparedStatement s = c.prepareStatement(sql, new String[]{"ID"})) {
            for (int i=0; i<values.length; i++) s.setObject(i+1, values[i]);
            s.executeUpdate();
            try (ResultSet keys=s.getGeneratedKeys()) { if (!keys.next()) throw new SQLException("No generated ID"); return keys.getLong(1); }
        }
    }
    static long count(Connection c, String table) throws Exception {
        try (Statement s=c.createStatement(); ResultSet r=s.executeQuery("SELECT COUNT(*) FROM " + table)) { r.next(); return r.getLong(1); }
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("source and new database paths required");
        Class.forName("org.h2.Driver");
        String opts=";MODE=MySQL;USER=sa;PASSWORD=";
        try (Connection old=DriverManager.getConnection("jdbc:h2:file:"+args[0]+opts+";IFEXISTS=TRUE");
             Connection dest=DriverManager.getConnection("jdbc:h2:file:"+args[1]+opts)) {
            for (String table: List.of("insurance_order","order_customer","order_plan","order_invoice","policy","policy_endorsement"))
                if (count(old,table)!=0) throw new IllegalStateException("Migration requires empty table: "+table);
            String schema=Files.readString(Path.of("src/main/resources/schema.sql"));
            try (Statement s=dest.createStatement()) { for (String sql:schema.split(";")) if (!sql.isBlank()) s.execute(sql); }
            // Stage legacy values for the application's checked coverage migration on first startup.
            try (Statement s=dest.createStatement()) {
                s.execute("ALTER TABLE plan_coverage ADD COLUMN required_flag BOOLEAN");
                s.execute("ALTER TABLE plan_coverage ADD COLUMN premium DECIMAL(12,2)");
            }
            dest.setAutoCommit(false);
            Map<String,Long> types=new HashMap<>(), plans=new HashMap<>(), coverages=new HashMap<>();
            try (Statement s=old.createStatement(); ResultSet r=s.executeQuery("SELECT * FROM product ORDER BY id")) {
                while(r.next()) try (PreparedStatement p=dest.prepareStatement("INSERT INTO product(id,name,description,detail,status) VALUES(?,?,?,?,?)")) {
                    for(int i=1;i<=5;i++) p.setObject(i,r.getObject(new String[]{"id","name","description","detail","status"}[i-1])); p.executeUpdate();
                }
            }
            try (Statement s=old.createStatement(); ResultSet r=s.executeQuery("SELECT * FROM product_type ORDER BY id")) {
                while(r.next()) types.put(r.getString("id"),insert(dest,"INSERT INTO product_type(code,product_id,name,detail,status) VALUES(?,?,?,?,?)",r.getString("id"),r.getObject("product_id"),r.getString("name"),r.getString("detail"),r.getString("status")));
            }
            try (Statement s=old.createStatement(); ResultSet r=s.executeQuery("SELECT * FROM plan ORDER BY id")) {
                while(r.next()) plans.put(r.getString("id"),insert(dest,"INSERT INTO plan(code,product_type_id,name,description,status) VALUES(?,?,?,?,?)",r.getString("id"),Objects.requireNonNull(types.get(r.getString("product_type_id"))),r.getString("name"),r.getString("description"),r.getString("status")));
            }
            try (Statement s=old.createStatement(); ResultSet r=s.executeQuery("SELECT * FROM coverage ORDER BY id")) {
                boolean hasDetail = false;
                for (int i=1;i<=r.getMetaData().getColumnCount();i++) if (r.getMetaData().getColumnName(i).equalsIgnoreCase("detail")) hasDetail=true;
                while(r.next()) coverages.put(r.getString("id"),insert(dest,"INSERT INTO coverage(code,name,description,limit_amount,deductible,detail,status) VALUES(?,?,?,?,?,?,?)",r.getString("id"),r.getString("name"),r.getString("description"),r.getString("limit_amount"),r.getString("deductible"),hasDetail ? r.getString("detail") : null,r.getString("status")));
            }
            try (Statement s=old.createStatement(); ResultSet r=s.executeQuery("SELECT * FROM plan_coverage")) {
                while(r.next()) try (PreparedStatement p=dest.prepareStatement("INSERT INTO plan_coverage(plan_id,coverage_id,required_flag,premium,sort_order) VALUES(?,?,?,?,?)")) {
                    p.setLong(1,Objects.requireNonNull(plans.get(r.getString("plan_id")))); p.setLong(2,Objects.requireNonNull(coverages.get(r.getString("coverage_id")))); p.setObject(3,r.getObject("required_flag")); p.setObject(4,r.getObject("premium")); p.setObject(5,r.getObject("sort_order")); p.executeUpdate();
                }
            }
            for (String table: List.of("product","product_type","plan","coverage","plan_coverage"))
                if (count(old,table)!=count(dest,table)) throw new IllegalStateException("Count mismatch: "+table);
            long next;
            try (Statement s=dest.createStatement(); ResultSet r=s.executeQuery("SELECT COALESCE(MAX(id),0)+1 FROM product")) { r.next(); next=r.getLong(1); }
            dest.commit();
            try (Statement s=dest.createStatement()) { s.execute("ALTER TABLE product ALTER COLUMN id RESTART WITH "+next); }
            System.out.println("Migrated product configuration: "+args[0]+" -> "+args[1]);
        }
    }
}
