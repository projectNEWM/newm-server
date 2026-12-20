# NEWM Chain Agent Documentation Index

> **Central hub for all AI agent documentation.** Read this first to navigate the NEWM Chain codebase effectively.

---

## Quick Navigation

### System Documentation (`system/`)
Core technical architecture and schema documentation:

| Document | Description |
|----------|-------------|
| [architecture.md](./system/architecture.md) | System overview, module dependency graph, daemon & gRPC architecture |
| [database-schema.md](./system/database-schema.md) | `newm-chain-db` PostgreSQL tables, Exposed definitions, and Flyway migrations |

### Workflows (`workflows/`)
Step-by-step operational guides (accessible via slash commands):

| Command | Document | Description |
|---------|----------|-------------|
| `/build` | [build.md](./workflows/build.md) | Build all project modules and fat JAR |
| `/test` | [test.md](./workflows/test.md) | Run unit and integration test suites |
| `/backend` | [backend.md](./workflows/backend.md) | Kotlin backend, gRPC, and Exposed development |
| `/backend_dependencies` | [backend_dependencies.md](./workflows/backend_dependencies.md) | Check and update Gradle dependencies |
| `/database` | [database.md](./workflows/database.md) | Database migrations and persistence workflow |
| `/kotlin_migration` | [kotlin_migration.md](./workflows/kotlin_migration.md) | Safe Java to Kotlin migration guide |
| `/update-doc` | [update-doc.md](./workflows/update-doc.md) | Update this documentation |

### Skills (`skills/`)
- [`newm-chain-grpc`](./skills/newm-chain-grpc/SKILL.md) — Querying and testing `newm-chain` gRPC endpoints with `grpcurl`
- [`cbor-encoding-decoding`](./skills/cbor-encoding-decoding/SKILL.md) — CBOR encoding/decoding with `cbor-diag`
- [`git-commit-formatter`](./skills/git-commit-formatter/SKILL.md) — Conventional Commits message formatting

### Standard Operating Procedures (`SOPs/`)
- [SOPs/readme.md](./SOPs/readme.md) — Index and template for operational troubleshooting guides

### Task History (`task/`)
- [task/readme.md](./task/readme.md) — Index and templates for PRDs and implementation plans
- [newm-chain-db-performance-prd.md](./task/newm-chain-db-improvement/newm-chain-db-performance-prd.md) — Database performance improvement PRD

---

## Project Overview

**NEWM Chain** is a Kotlin/JVM multi-module project providing a Cardano blockchain indexer, address/asset monitor, transaction builder, and gRPC API (`newmchain.NewmChain`).

### Tech Stack

| Layer | Technology | Modules |
|-------|------------|---------|
| **Server & gRPC** | Kotlin 2.x, Java 21, Ktor + `ktor-grpc`, gRPC-Kotlin, Protobuf | `newm-chain`, `newm-chain-grpc`, `ktor-grpc` |
| **Cardano Node Client** | UTxORPC gRPC over UDS/TCP, Netty native transport | `newm-chain-node-client` |
| **Transaction Builder & Crypto** | `kotlinx-cbor`, BouncyCastle, EdDSA, Apache Commons | `newm-tx-builder`, `newm-chain-util` |
| **Persistence** | PostgreSQL, Exposed ORM, HikariCP, Flyway | `newm-chain-db`, `newm-chain` |
| **DI & Utilities** | Koin, Caffeine, Sentry, Kotlin Logging | `newm-chain`, `newm-objectpool` |

### High-Level Flow

```
gRPC Clients (port 3737, JWT + optional TLS)
                   │
                   ▼
             newm-chain (ktor-grpc)
        ┌──────────┼──────────┐
        ▼          ▼          ▼
  newm-chain-db  newm-tx-   newm-chain-node-client
  (PostgreSQL)   builder    (UTxORPC -> Cardano Node)
```

---

## Quick Commands

```bash
# Build all modules
./gradlew build

# Build deployable fat JAR
./gradlew :newm-chain:shadowJar

# Run all tests
./gradlew test

# Run tests for a specific module
./gradlew :newm-chain:test
./gradlew :newm-chain-db:test
./gradlew :newm-tx-builder:test

# Lint / format
./gradlew ktlintCheck
./gradlew ktlintFormat
```

---

**Last Updated:** December 2026
