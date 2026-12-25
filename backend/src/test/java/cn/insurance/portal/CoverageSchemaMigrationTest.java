package cn.insurance.portal;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

class CoverageSchemaMigrationTest {
    private JdbcTemplate database(String name) {
        var db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + name + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        db.execute("CREATE TABLE coverage(id BIGINT PRIMARY KEY, detail TEXT)");
        db.execute("CREATE TABLE plan_coverage(plan_id BIGINT, coverage_id BIGINT, required_flag BOOLEAN, premium DECIMAL(12,2))");
        return db;
    }

    @Test void movesUnambiguousLegacyValuesAndDropsColumns() throws Exception {
        var db = database("coverage_migration_ok");
        db.update("INSERT INTO coverage VALUES(1, NULL),(2, ?)", "{\"required\":false,\"premium\":30}");
        db.update("INSERT INTO plan_coverage VALUES(1,1,TRUE,620),(2,1,TRUE,620),(1,2,TRUE,100),(2,2,FALSE,200)");
        var migration = new CoverageSchemaMigration(db, new ObjectMapper());
        migration.run(); migration.run();
        var json = new ObjectMapper();
        var first = json.readTree(db.queryForObject("SELECT detail FROM coverage WHERE id=1", String.class));
        assertTrue(first.path("required").asBoolean());
        assertEquals(620, first.path("premium").asInt());
        assertEquals(30, json.readTree(db.queryForObject("SELECT detail FROM coverage WHERE id=2", String.class)).path("premium").asInt());
        assertThrows(org.springframework.dao.DataAccessException.class, () -> db.queryForList("SELECT required_flag,premium FROM plan_coverage"));
    }

    @Test void rejectsConflictsBeforeChangingAnyData() {
        var db = database("coverage_migration_conflict");
        db.update("INSERT INTO coverage VALUES(1,NULL),(2,NULL)");
        db.update("INSERT INTO plan_coverage VALUES(1,1,TRUE,620),(2,1,FALSE,620),(1,2,FALSE,100)");
        assertThrows(IllegalStateException.class, () -> new CoverageSchemaMigration(db, new ObjectMapper()).run());
        assertNull(db.queryForObject("SELECT detail FROM coverage WHERE id=2", String.class));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM plan_coverage WHERE premium IS NOT NULL", Integer.class));
    }
}
