package dev.migrationone.migration;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;

@Service
public class MigrationService implements ApplicationListener<ApplicationReadyEvent> {
    public static final String DEFAULT_MIGRATIONS_LOCATION = "classpath:migrations/**/*.sql";
    public static final String IGNORE_SUFFIX = "_ignored.sql";

    private static final Logger log = LoggerFactory.getLogger(MigrationService.class);

    private final JdbcTemplate jdbcTemplate;
    private final ResourcePatternResolver resourcePatternResolver;
    private final MigrationExecutor migrationExecutor;
    private final String migrationsLocation;

    public MigrationService(
            JdbcTemplate jdbcTemplate,
            ResourcePatternResolver resourcePatternResolver,
            MigrationExecutor migrationExecutor,
            @Value("${migrations.location:" + DEFAULT_MIGRATIONS_LOCATION + "}") String migrationsLocation
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.resourcePatternResolver = resourcePatternResolver;
        this.migrationExecutor = migrationExecutor;
        this.migrationsLocation = migrationsLocation;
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
        try {
            Resource[] resources = resourcePatternResolver.getResources(migrationsLocation);
            Arrays.stream(resources)
                    .filter(Resource::isReadable)
                    .filter(resource -> {
                        String fileName = resource.getFilename();
                        return fileName != null
                                && fileName.endsWith(".sql")
                                && !fileName.endsWith(IGNORE_SUFFIX);
                    })
                    .sorted(Comparator.comparing(Resource::getFilename))
                    .forEach(migrationExecutor::applyMigration);
        } catch (IOException e) {
            log.error("⚠️ Error reading migration files from {}", migrationsLocation, e);
            throw new RuntimeException("⚠️ Error reading migration files", e);
        }
    }
}
