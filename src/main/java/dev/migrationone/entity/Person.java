package dev.migrationone.entity;

public record Person(
        Long id,
        String name,
        Integer age,
        String email
) {
}
