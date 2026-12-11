package dev.migrationone.migration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies one migration file, at most once, and guards against applied files being edited.
 *
 * <ol>
 *   <li>A file not yet in {@code migration_history} is executed and recorded with its SHA-256 checksum and time.</li>
 *   <li>A file already recorded is compared with its stored checksum; a mismatch stops startup and names the file.</li>
 *   <li>A legacy row with a {@code NULL} checksum gets its current checksum recorded so it is guarded going forward.</li>
 * </ol>
 */
@Component
public class MigrationExecutor {

    private static final Logger log = LoggerFactory.getLogger(MigrationExecutor.class);

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public MigrationExecutor(JdbcTemplate jdbcTemplate, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    @Transactional
    public void applyMigration(Resource migration) {
        String migrationFileName = migration.getFilename();
        try {
            log.debug("🔍 Checking migration file: {}", migrationFileName);
            String sqlContent = migration.getContentAsString(StandardCharsets.UTF_8);
            String checksum = checksum(sqlContent);

            List<String> recorded = jdbcTemplate.queryForList(
                    "SELECT checksum FROM migration_history WHERE migration_file = ?",
                    String.class,
                    migrationFileName
            );

            if (recorded.isEmpty()) {
                log.info("🚀 Executing migration: {}", migrationFileName);
                jdbcTemplate.execute(sqlContent);
                jdbcTemplate.update("""
                    INSERT INTO migration_history (migration_file, checksum, executed_at)
                    VALUES (?, ?, ?)
                    """, migrationFileName, checksum, Timestamp.from(clock.instant()));
                log.info("✅ Executed migration: {}", migrationFileName);
                return;
            }

            String storedChecksum = recorded.getFirst();
            if (storedChecksum == null) {
                jdbcTemplate.update("UPDATE migration_history SET checksum = ? WHERE migration_file = ?",
                        checksum, migrationFileName);
                log.info("✅ Recorded checksum for previously applied migration: {}", migrationFileName);
            } else if (!storedChecksum.equals(checksum)) {
                throw new IllegalStateException("Migration " + migrationFileName
                        + " was changed after it was applied (stored checksum " + storedChecksum + ", file now "
                        + checksum + "). Restore the original file and put the change in a new migration.");
            } else {
                log.info("✅✅ Migration already applied: {}", migrationFileName);
            }
        } catch (Exception e) {
            log.error("⚠️ Migration failed: {}", migrationFileName, e);
            throw new RuntimeException("⚠️ Migration failed: " + migrationFileName, e);
        }
    }

    /** SHA-256 of the script as hex, with CRLF normalised to LF so checkouts on any OS produce the same checksum. */
    public static String checksum(String sqlContent) {
        String normalised = sqlContent.replace("\r\n", "\n");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalised.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }
}
