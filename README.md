# migration-one

A minimal, self-contained **Java 25 + Spring Boot** demo showing how to build hand-rolled SQL database migrations without Flyway or Liquibase.

## Tech Stack

- **Java 25**
- **Spring Boot 4.2** (Spring JDBC, Spring Web)
- **H2** in-memory database (with web console enabled)
- **Gradle 9.9**

## How It Works

1. **Tracking table setup (`MigrationService.init`):** On startup (`@PostConstruct`), creates a `migration_history` table (`id`, `migration_file`, `executed_at`) if it does not already exist.
2. **Classpath discovery (`MigrationService.onApplicationEvent`):** Once the application is ready (`ApplicationReadyEvent`), scans `classpath:migrations/**/*.sql` (configurable via `migrations.location`), skips files ending in `_ignored.sql`, and sorts the remaining scripts lexicographically by filename.
3. **Transactional execution (`MigrationExecutor.applyMigration`):** For each script not yet recorded in `migration_history`, executes the SQL and inserts a history row inside a `@Transactional` boundary on a separate Spring bean (avoiding `@Transactional` self-invocation).

### Project Layout

```text
src/
├── main/
│   ├── java/dev/migrationone/
│   │   ├── MigrationOneApplication.java
│   │   ├── entity/
│   │   │   ├── MigrationHistory.java
│   │   │   └── Person.java
│   │   └── migration/
│   │       ├── MigrationService.java      # Discovers & orders migration scripts
│   │       └── MigrationExecutor.java     # Runs each script inside @Transactional
│   └── resources/
│       ├── application.properties
│       └── migrations/
│           ├── 2024-01-15_initial _schema.sql
│           └── 2024-01-16_add_column.sql
└── test/
    ├── java/dev/migrationone/
    │   ├── MigrationOneApplicationTests.java
    │   └── migration/
    │       └── MigrationServiceIntegrationTest.java
    └── resources/
        ├── application-test.properties
        └── migrations/
            ├── 2024-01-15_initial _schema.sql
            ├── 2024-01-16_add_column.sql
            └── 2024-03-13_ignored.sql
```

## Running Locally

Run the application:

```bash
./gradlew bootRun
```

Once running, you can inspect the in-memory H2 database at `http://localhost:8080/h2-console` using:

- **JDBC URL:** `jdbc:h2:mem:testdb`
- **User Name:** `sa`
- **Password:** *(empty)*

Run the test suite:

```bash
./gradlew test
```

Check for dependency updates or Gradle warnings:

```bash
./gradlew dependencyUpdates -Drevision=release
./gradlew build --warning-mode=all
```

---

## Using This in Your Own Project

You can drop this migration setup into any Spring Boot project in a few minutes:

### 1. Ensure you have Spring JDBC and a database driver

`spring-boot-starter-jdbc` gives you `JdbcTemplate` and transaction management with minimal dependencies (it also works if your project already uses `spring-boot-starter-data-jdbc` or `spring-boot-starter-data-jpa`):

```groovy
dependencies {
    implementation 'org.springframework.boot:spring-boot-starter-jdbc'
    runtimeOnly 'org.postgresql:postgresql' // or your database driver
}
```

### 2. Copy the two migration classes

Copy these two files into your project and update the `package` declaration:

- `src/main/java/dev/migrationone/migration/MigrationService.java`
- `src/main/java/dev/migrationone/migration/MigrationExecutor.java`

> **Note:** Keep `MigrationService` and `MigrationExecutor` as separate beans so Spring's `@Transactional` proxy wraps every `applyMigration(...)` call.

### 3. Adapt the `migration_history` DDL for your database

The demo uses H2 syntax (`INT AUTO_INCREMENT PRIMARY KEY`). Update the `CREATE TABLE IF NOT EXISTS migration_history` statement in `MigrationService.init()` for your target database, for example:

- **PostgreSQL:** `id BIGSERIAL PRIMARY KEY` (or `id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY`)
- **MySQL / MariaDB:** `id BIGINT AUTO_INCREMENT PRIMARY KEY`
- **SQLite:** `id INTEGER PRIMARY KEY AUTOINCREMENT`

### 4. Configure `application.properties`

By default, migrations are loaded from `classpath:migrations/**/*.sql`. You can override that location if needed:

```properties
# Optional: override the default classpath:migrations/**/*.sql location
# migrations.location=classpath:db/migrations/**/*.sql
```

If your project also uses Hibernate / Spring Data JPA, disable automatic schema generation so Hibernate does not conflict with your SQL migrations:

```properties
spring.jpa.hibernate.ddl-auto=none
```

### 5. Add your SQL migration files

Create `src/main/resources/migrations/` and add SQL scripts prefixed so that alphabetical sorting matches execution order (e.g., ISO dates or zero-padded version numbers):

```text
src/main/resources/migrations/
├── 2026-01-01_01_create_users.sql
├── 2026-01-02_01_add_users_email.sql
└── 2026-01-03_01_wip_feature_ignored.sql   # skipped because of the _ignored.sql suffix
```

When your Spring Boot application starts, any unapplied `.sql` files are executed in order and recorded in `migration_history`. Subsequent restarts skip already-applied files.

### 6. (Optional) Run migrations earlier if JPA validates at startup

This demo triggers migrations on `ApplicationReadyEvent` (after the Spring context finishes starting). If you set `spring.jpa.hibernate.ddl-auto=validate`, Hibernate validates the schema *during* context startup before `ApplicationReadyEvent` fires. In that case, run `checkAndRunMigrations()` during initialization (for example via a `BeanFactoryPostProcessor` / `@DependsOn("migrationService")` on `entityManagerFactory`) so migrations finish before Hibernate validates.

---

## Intentional Limitations

This project is designed to stay small and readable. For production systems with more complex needs, consider adding these features—or graduating to **Flyway** or **Liquibase**:

- **Multi-instance locking:** Running multiple app replicas simultaneously can race on unapplied migrations unless guarded by a database lock (e.g., PostgreSQL advisory lock or a lock table).
- **Checksums:** Storing a SHA-256 hash of each script in `migration_history` detects if an already-applied migration file was accidentally edited.
- **DDL transactions:** Not all databases support transactional DDL (e.g., MySQL/H2 implicitly commit DDL statements), so a failed mid-script DDL change may require manual cleanup.
- **Down/rollback migrations:** Only forward migrations are supported.
