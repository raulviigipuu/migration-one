package dev.migrationone.migration;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Timestamp;
import java.util.Comparator;
import java.util.stream.Stream;

@Service
public class MigrationService implements ApplicationListener<ApplicationReadyEvent> {
    public static final Path MIGRATIONS_PATH = Paths.get("src/main/resources/migrations");
    public static final String IGNORE_SUFFIX = "_ignore.sql";

    private static final Logger log = LoggerFactory.getLogger(MigrationService.class);

    private final JdbcTemplate jdbcTemplate;

    public MigrationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    public void init() {
        log.info("🚀 Initializing migration service");
        // Create a table for tracking migrations if it doesn't exist
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS migration_history (
                id INT AUTO_INCREMENT PRIMARY KEY,
                migration_file VARCHAR(255),
                executed_at TIMESTAMP
            )
            """);
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        log.info("🚀 Application ready. Checking and running migrations.");
        checkAndRunMigrations();
    }

    private void checkAndRunMigrations() {
        try (Stream<Path> paths = Files.walk(MIGRATIONS_PATH)) {
            paths.filter(Files::isRegularFile)
                    .filter(path -> {
                        String fileName = path.getFileName().toString();
                        return fileName.endsWith(".sql") && !fileName.endsWith(IGNORE_SUFFIX);
                    })
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .forEach(this::applyMigration);
        } catch (IOException e) {
            log.error("⚠️ Error reading migration files", e);
            throw new RuntimeException("⚠️ Error reading migration files", e);
        }
    }

    @Transactional
    public void applyMigration(Path migration) {
        try {
            String migrationFileName = migration.getFileName().toString();
            log.debug("🔍 Checking migration file: {}", migrationFileName);

            // Check if this migration has been executed
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM migration_history WHERE migration_file = ?",
                    Integer.class,
                    migrationFileName
            );

            if (count == null || count == 0) {
                log.info("🚀 Executing migration: {}", migrationFileName);
                String sqlContent = Files.readString(migration, StandardCharsets.UTF_8);
                jdbcTemplate.execute(sqlContent);

                // Record the migration execution
                jdbcTemplate.update("""
                    INSERT INTO migration_history (migration_file, executed_at)
                    VALUES (?, ?)
                    """, migrationFileName, new Timestamp(System.currentTimeMillis()));

                log.info("✅ Executed migration: {}", migrationFileName);
            } else {
                log.info("✅✅ Migration already applied: {}", migrationFileName);
            }
        } catch (Exception e) {
            log.error("⚠️ Migration failed: {}", migration.getFileName(), e);
            throw new RuntimeException("⚠️ Migration failed: " + migration.getFileName(), e);
        }
    }
}
