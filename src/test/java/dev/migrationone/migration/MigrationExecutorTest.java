package dev.migrationone.migration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationExecutorTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    private MigrationExecutor migrationExecutor;

    @BeforeEach
    void setUp() {
        migrationExecutor = new MigrationExecutor(jdbcTemplate);
    }

    @Test
    void applyMigrationExecutesAndRecordsWhenCountIsZero() {
        String sql = "CREATE TABLE demo (id INT);";
        Resource migration = namedResource("2024-01-01_demo.sql", sql);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq("2024-01-01_demo.sql")))
                .thenReturn(0);

        migrationExecutor.applyMigration(migration);

        verify(jdbcTemplate).execute(sql);
        verify(jdbcTemplate).update(anyString(), eq("2024-01-01_demo.sql"), any(Timestamp.class));
    }

    @Test
    void applyMigrationExecutesAndRecordsWhenCountIsNull() {
        String sql = "CREATE TABLE demo (id INT);";
        Resource migration = namedResource("2024-01-01_demo.sql", sql);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq("2024-01-01_demo.sql")))
                .thenReturn(null);

        migrationExecutor.applyMigration(migration);

        verify(jdbcTemplate).execute(sql);
        verify(jdbcTemplate).update(anyString(), eq("2024-01-01_demo.sql"), any(Timestamp.class));
    }

    @Test
    void applyMigrationSkipsWhenAlreadyApplied() {
        Resource migration = namedResource("2024-01-01_demo.sql", "CREATE TABLE demo (id INT);");
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq("2024-01-01_demo.sql")))
                .thenReturn(1);

        migrationExecutor.applyMigration(migration);

        verify(jdbcTemplate, never()).execute(anyString());
        verify(jdbcTemplate, never()).update(anyString(), any(), any());
    }

    @Test
    void applyMigrationWrapsExceptionWhenResourceCannotBeRead() throws IOException {
        Resource migration = mock(Resource.class);
        when(migration.getFilename()).thenReturn("2024-01-01_broken.sql");
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), eq("2024-01-01_broken.sql")))
                .thenReturn(0);
        when(migration.getContentAsString(StandardCharsets.UTF_8))
                .thenThrow(new IOException("cannot read file"));

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> migrationExecutor.applyMigration(migration)
        );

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
