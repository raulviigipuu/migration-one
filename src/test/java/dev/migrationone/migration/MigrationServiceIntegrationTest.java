package dev.migrationone.migration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class MigrationServiceIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
    void testIgnoredMigrationFileIsNotExecuted() {
        String ignoredFileName = "2024-03-13_ignored.sql";

        Integer count = jdbcTemplate.queryForObject("""
            SELECT COUNT(*)
            FROM migration_history
            WHERE migration_file = ?
            """, Integer.class, ignoredFileName);

        // Assert that this file is not present in the migration history table
        assertFalse(count != null && count > 0, "Ignored migration file " + ignoredFileName + " should not be executed");
    }
}
