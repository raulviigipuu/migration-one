package dev.migrationone.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class MigrationExecutorTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-01-01T12:00:00Z");

    @Mock
    private JdbcTemplate jdbcTemplate;

    private MigrationExecutor migrationExecutor;

    @BeforeEach
    void setUp() {
        migrationExecutor = new MigrationExecutor(jdbcTemplate, Clock.fixed(FIXED_TIME, ZoneOffset.UTC));
    }

    @Test
    void applyMigrationExecutesAndRecordsChecksumAndTimestamp() {
        String sql = "CREATE TABLE demo (id INT);";
        String expectedChecksum = MigrationExecutor.checksum(sql);
        Resource migration = namedResource("2024-01-01_demo.sql", sql);
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), eq("2024-01-01_demo.sql")))
                .thenReturn(List.of());

        migrationExecutor.applyMigration(migration);

        verify(jdbcTemplate).execute(sql);
        verify(jdbcTemplate).update(
                anyString(),
                eq("2024-01-01_demo.sql"),
                eq(expectedChecksum),
                eq(Timestamp.from(FIXED_TIME)));
    }

    @Test
    void applyMigrationSkipsWhenChecksumMatches() {
        String sql = "CREATE TABLE demo (id INT);";
        String checksum = MigrationExecutor.checksum(sql);
        Resource migration = namedResource("2024-01-01_demo.sql", sql);
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), eq("2024-01-01_demo.sql")))
                .thenReturn(List.of(checksum));

        migrationExecutor.applyMigration(migration);

        verify(jdbcTemplate, never()).execute(anyString());
        verify(jdbcTemplate, never()).update(anyString(), any(), any(), any());
    }

    @Test
    void applyMigrationBackfillsNullChecksumForLegacyRows() {
        String sql = "CREATE TABLE demo (id INT);";
        String checksum = MigrationExecutor.checksum(sql);
        Resource migration = namedResource("2024-01-01_demo.sql", sql);
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), eq("2024-01-01_demo.sql")))
                .thenReturn(Collections.singletonList(null));

        migrationExecutor.applyMigration(migration);

        verify(jdbcTemplate, never()).execute(anyString());
        verify(jdbcTemplate).update(anyString(), eq(checksum), eq("2024-01-01_demo.sql"));
    }

    @Test
    void applyMigrationFailsWhenAppliedScriptWasModified() {
        Resource migration = namedResource("2024-01-01_demo.sql", "CREATE TABLE demo (id INT, extra TEXT);");
        when(jdbcTemplate.queryForList(anyString(), eq(String.class), eq("2024-01-01_demo.sql")))
                .thenReturn(List.of(MigrationExecutor.checksum("CREATE TABLE demo (id INT);")));

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> migrationExecutor.applyMigration(migration));

        assertInstanceOf(IllegalStateException.class, exception.getCause());
        verify(jdbcTemplate, never()).execute(anyString());
    }

    @Test
    void checksumNormalizesLineEndings() {
        assertEquals(
                MigrationExecutor.checksum("SELECT 1;\nSELECT 2;\n"),
                MigrationExecutor.checksum("SELECT 1;\r\nSELECT 2;\r\n"));
    }

    @Test
    void applyMigrationWrapsExceptionWhenResourceCannotBeRead() throws IOException {
        Resource migration = mock(Resource.class);
        when(migration.getFilename()).thenReturn("2024-01-01_broken.sql");
        when(migration.getContentAsString(StandardCharsets.UTF_8))
                .thenThrow(new IOException("cannot read file"));

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> migrationExecutor.applyMigration(migration));

        assertInstanceOf(IOException.class, exception.getCause());
        verify(jdbcTemplate, never()).execute(anyString());
    }

    private static Resource namedResource(String fileName, String sql) {
        return new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return fileName;
            }
        };
    }
}
