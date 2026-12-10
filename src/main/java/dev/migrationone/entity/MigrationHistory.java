package dev.migrationone.entity;

import java.time.LocalDateTime;

public record MigrationHistory(
        Long id,
        String migrationFile,
        LocalDateTime executedAt
) {
}
