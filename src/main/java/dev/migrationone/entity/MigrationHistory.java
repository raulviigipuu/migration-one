package dev.migrationone.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import java.time.LocalDateTime;

@Entity
public class MigrationHistory {

    @Id
    private Long id;

    private String migrationFile;
    private LocalDateTime executedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getMigrationFile() {
        return migrationFile;
    }

    public void setMigrationFile(String migrationFile) {
        this.migrationFile = migrationFile;
    }

    public LocalDateTime getExecutedAt() {
        return executedAt;
    }

    public void setExecutedAt(LocalDateTime executedAt) {
        this.executedAt = executedAt;
    }
}
