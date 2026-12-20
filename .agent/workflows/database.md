---
description: Database migrations and persistence layer workflow
---

# Database Workflow

Guide for `newm-chain-db` database operations, migrations, and persistence layer development.

## Overview

NEWM Chain uses:
- **Exposed ORM** — Kotlin SQL framework (`org.jetbrains.exposed.v1`)
- **PostgreSQL** — Database
- **Flyway** — Kotlin-based database migrations (`BaseJavaMigration`)
- **HikariCP** — Connection pooling (configured in `newm-chain/src/main/kotlin/io/newm/chain/database/DatabaseInit.kt`)

---

## Quick Setup

### Local Development

Docker Compose is available in `newm-chain/`:

```bash
cd newm-chain
docker-compose up -d postgres
```

---

## Migrations

### Location

```
newm-chain-db/src/main/kotlin/io/newm/chain/database/migration/
```

### Naming Convention

```
V{number}__{Description}.kt
```

Examples:
- `V15__CleanupIndexes.kt`
- `V16__AlterLedgerUtxos.kt`
- `V17__AlterLedgerUtxos.kt`

### Creating a New Migration

1. Check the highest existing version number in `newm-chain-db/src/main/kotlin/io/newm/chain/database/migration/`.
2. Create `V{N}__{Description}.kt` extending `org.flywaydb.core.api.migration.BaseJavaMigration` and executing SQL via Exposed's `transaction { exec(...) }` or JDBC.
3. Update the matching Exposed `Table`, `Entity`, and `Repository` classes in `newm-chain-db`.
4. Run tests to verify:

// turbo
```bash
./gradlew :newm-chain-db:test :newm-chain:test
```
