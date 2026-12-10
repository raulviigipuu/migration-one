package dev.migrationone.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;

@Component
public class MigrationExecutor {

    private static final Logger log = LoggerFactory.getLogger(MigrationExecutor.class);

    private final JdbcTemplate jdbcTemplate;

    public MigrationExecutor(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public void applyMigration(Resource migration) {
        String migrationFileName = migration.getFilename();
        try {
            log.debug("🔍 Checking migration file: {}", migrationFileName);

            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM migration_history WHERE migration_file = ?",
                    Integer.class,
                    migrationFileName
            );

            if (count == null || count == 0) {
                log.info("🚀 Executing migration: {}", migrationFileName);
                String sqlContent = migration.getContentAsString(StandardCharsets.UTF_8);
                jdbcTemplate.execute(sqlContent);

                jdbcTemplate.update("""
                    INSERT INTO migration_history (migration_file, executed_at)
                    VALUES (?, ?)
                    """, migrationFileName, new Timestamp(System.currentTimeMillis()));

                log.info("✅ Executed migration: {}", migrationFileName);
            } else {
                log.info("✅✅ Migration already applied: {}", migrationFileName);
            }
        } catch (Exception e) {
            log.error("⚠️ Migration failed: {}", migrationFileName, e);
            throw new RuntimeException("⚠️ Migration failed: " + migrationFileName, e);
        }
    }
}
