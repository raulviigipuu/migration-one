package dev.migrationone.migration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class MigrationServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private ResourcePatternResolver resourcePatternResolver;

    @Mock
    private MigrationExecutor migrationExecutor;

    private MigrationService migrationService;

    @BeforeEach
    void setUp() {
        migrationService = new MigrationService(
                jdbcTemplate,
                resourcePatternResolver,
                migrationExecutor,
                MigrationService.DEFAULT_MIGRATIONS_LOCATION,
                true
        );
    }

    @Test
    void migrateDoesNothingWhenDisabled() {
        MigrationService disabled = new MigrationService(
                jdbcTemplate,
                resourcePatternResolver,
                migrationExecutor,
                MigrationService.DEFAULT_MIGRATIONS_LOCATION,
                false
        );

        disabled.migrate();

        verifyNoInteractions(jdbcTemplate, resourcePatternResolver, migrationExecutor);
    }

    @Test
    void migrateCreatesHistoryTableAndFiltersAndSortsValidSqlMigrations() throws IOException {
        Resource second = mockResource("2024-02-01_second.sql", true);
        Resource first = mockResource("2024-01-01_first.sql", true);
        Resource ignored = mockResource("2024-03-01_skip_ignored.sql", true);
        Resource nonSql = mockResource("README.txt", true);
        Resource nullName = mockResource(null, true);
        Resource unreadable = mockResource("2024-04-01_unreadable.sql", false);

        when(resourcePatternResolver.getResources(MigrationService.DEFAULT_MIGRATIONS_LOCATION))
                .thenReturn(new Resource[]{second, ignored, nonSql, nullName, unreadable, first});

        migrationService.migrate();

        verify(jdbcTemplate).execute(contains("CREATE TABLE IF NOT EXISTS migration_history"));
        verify(jdbcTemplate).execute(contains("uk_migration_history_file"));

        InOrder inOrder = inOrder(migrationExecutor);
        inOrder.verify(migrationExecutor).applyMigration(first);
        inOrder.verify(migrationExecutor).applyMigration(second);
        inOrder.verifyNoMoreInteractions();
    }

    @Test
    void migrateWrapsIOExceptionInRuntimeException() throws IOException {
        when(resourcePatternResolver.getResources(MigrationService.DEFAULT_MIGRATIONS_LOCATION))
                .thenThrow(new IOException("disk failure"));

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> migrationService.migrate()
        );

        assertInstanceOf(IOException.class, exception.getCause());
        verifyNoInteractions(migrationExecutor);
    }

    private static Resource mockResource(String filename, boolean readable) {
        Resource resource = mock(Resource.class);
        when(resource.isReadable()).thenReturn(readable);
        if (readable) {
            when(resource.getFilename()).thenReturn(filename);
        }
        return resource;
    }
}
