package dev.migrationone.migration;

import dev.migrationone.entity.MigrationHistory;
import dev.migrationone.entity.Person;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class MigrationServiceIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MigrationExecutor migrationExecutor;

    @Autowired
    private ResourcePatternResolver resourcePatternResolver;

    @Test
    void testMigrationHistoryTable() {
        // Check if the "migration_history" table exists
        Integer tableCount = jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM INFORMATION_SCHEMA.TABLES
            WHERE TABLE_SCHEMA = 'PUBLIC'
            AND TABLE_NAME = 'MIGRATION_HISTORY'
            """, Integer.class);
        assertTrue(tableCount != null && tableCount > 0, "Migration history table should exist");

        // Check if there are 2 entries in the "migration_history" table
        Integer count = jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM migration_history
            """, Integer.class);
        assertEquals(2, count, "There should be 2 entries in the migration history table");

        List<String> expectedOrder = List.of("2024-01-15_initial _schema.sql", "2024-01-16_add_column.sql");
        // Query all rows in order of execution
        List<String> actualOrder = jdbcTemplate.queryForList("""
            SELECT migration_file
            FROM migration_history
            ORDER BY executed_at, id
            """, String.class);

        assertEquals(expectedOrder, actualOrder, "Migrations should be executed in the correct order");
    }

    @Test
    void testPersonTable() {
        String tableName = "person";

        // Check if the "person" table exists
        Integer tableCount = jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM INFORMATION_SCHEMA.TABLES
            WHERE TABLE_SCHEMA = 'PUBLIC'
            AND TABLE_NAME = ?
            """, Integer.class, tableName.toUpperCase());
        assertTrue(tableCount != null && tableCount > 0, "Person table should exist");

        List<String> expectedColumns = List.of("id", "name", "age", "email");

        for (String column : expectedColumns) {
            Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_NAME = ?
                AND COLUMN_NAME = ?
                """, Integer.class, tableName.toUpperCase(), column.toUpperCase());

            assertTrue(count != null && count > 0, "Column " + column + " does not exist in " + tableName);
        }
    }

    @Test
    void testIgnoredMigrationFileIsNotExecuted() throws IOException {
        String ignoredFileName = "2024-03-13_ignored.sql";

        // Confirm the ignored file is actually discovered on the test classpath
        Resource[] resources = resourcePatternResolver.getResources(MigrationService.DEFAULT_MIGRATIONS_LOCATION);
        boolean discovered = Arrays.stream(resources)
                .map(Resource::getFilename)
                .anyMatch(ignoredFileName::equals);
        assertTrue(discovered, "Ignored migration file should be present on the test classpath");

        Integer historyCount = jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM migration_history
            WHERE migration_file = ?
            """, Integer.class, ignoredFileName);
        assertFalse(historyCount != null && historyCount > 0,
                "Ignored migration file " + ignoredFileName + " should not be executed");

        Integer tableCount = jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM INFORMATION_SCHEMA.TABLES
            WHERE TABLE_SCHEMA = 'PUBLIC'
            AND TABLE_NAME = 'SHOULD_NOT_EXIST'
            """, Integer.class);
        assertEquals(0, tableCount, "Table from ignored migration should not exist");
    }

    @Test
    void testFailedMigrationRollsBack() {
        String failingFileName = "2024-03-14_failing.sql";
        String failingSql = """
            INSERT INTO person (name, age, email) VALUES ('Rollback Test', 30, 'rollback@example.com');
            THIS IS NOT VALID SQL;
            """;

        Resource failingMigration = new ByteArrayResource(failingSql.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return failingFileName;
            }
        };

        assertThrows(RuntimeException.class, () -> migrationExecutor.applyMigration(failingMigration));

        Integer personCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM person WHERE email = ?",
                Integer.class,
                "rollback@example.com"
        );
        assertEquals(0, personCount, "DML from failed migration should be rolled back");

        Integer historyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM migration_history WHERE migration_file = ?",
                Integer.class,
                failingFileName
        );
        assertEquals(0, historyCount, "Failed migration should not be recorded in migration_history");
    }

    @Test
    void testReapplyingMigrationIsIdempotent() throws IOException {
        Resource alreadyApplied = resourcePatternResolver.getResource("classpath:migrations/2024-01-16_add_column.sql");

        migrationExecutor.applyMigration(alreadyApplied);

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM migration_history WHERE migration_file = ?",
                Integer.class,
                "2024-01-16_add_column.sql"
        );
        assertEquals(1, count, "Already applied migration should not be executed or recorded twice");
    }

    @Test
    void testEntityRecordsMapFromMigratedTables() {
        List<MigrationHistory> history = jdbcTemplate.query(
                "SELECT id, migration_file, checksum, executed_at FROM migration_history ORDER BY id",
                (rs, rowNum) -> new MigrationHistory(
                        rs.getLong("id"),
                        rs.getString("migration_file"),
                        rs.getString("checksum"),
                        rs.getTimestamp("executed_at").toLocalDateTime()
                )
        );
        assertEquals(2, history.size());
        assertEquals("2024-01-15_initial _schema.sql", history.getFirst().migrationFile());
        assertEquals(64, history.getFirst().checksum().length());

        jdbcTemplate.update(
                "INSERT INTO person (name, age, email) VALUES (?, ?, ?)",
                "Alice", 28, "alice@example.com"
        );
        try {
            Person person = jdbcTemplate.queryForObject(
                    "SELECT id, name, age, email FROM person WHERE email = ?",
                    (rs, rowNum) -> new Person(
                            rs.getLong("id"),
                            rs.getString("name"),
                            rs.getInt("age"),
                            rs.getString("email")
                    ),
                    "alice@example.com"
            );
            assertEquals("Alice", person.name());
            assertEquals(28, person.age());
            assertEquals("alice@example.com", person.email());
        } finally {
            jdbcTemplate.update("DELETE FROM person WHERE email = ?", "alice@example.com");
        }
    }
}
