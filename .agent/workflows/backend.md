---
description: Backend Kotlin development for gRPC, database, and Cardano modules
---

# Backend Development Workflow

This workflow guides development on the Kotlin modules in NEWM Chain.

## Overview

The codebase uses:
- **Kotlin 2.x** — Primary language (running on Java 21)
- **Ktor + `ktor-grpc`** — gRPC application engine and configuration
- **gRPC-Kotlin & Protobuf** — RPC definitions and service stubs (`newm-chain-grpc`)
- **Exposed** — Kotlin SQL framework (ORM) in `newm-chain-db`
- **Koin** — Dependency injection
- **PostgreSQL + Flyway** — Database and migrations
- **Gradle** — Build system (Kotlin DSL)

---

## Module Structure

| Module | Package | Purpose |
|--------|---------|---------|
| `newm-chain` | `io.newm.chain` | Cardano indexer/monitor daemons and gRPC server |
| `newm-chain-db` | `io.newm.chain.database` | Exposed tables, entities, repositories, Flyway migrations |
| `newm-chain-grpc` | `io.newm.chain.grpc` | Protobuf schema (`newm_chain.proto`) and generated stubs |
| `newm-chain-node-client` | `io.newm.chain.node.client` | UTxORPC Cardano node client |
| `newm-chain-util` | `io.newm.chain.util` | Cardano cryptography, CBOR, address, and chain utilities |
| `newm-tx-builder` | `io.newm.txbuilder` | Cardano transaction builder |
| `ktor-grpc` | `io.newm.ktor.server.grpc` | Custom Ktor gRPC engine |
| `newm-objectpool` | `io.newm.objectpool` | Suspendable object pool |

---

## Quick Commands

### Build

// turbo
```bash
./gradlew build
```

### Test

// turbo
```bash
./gradlew test
```

### Single Module Test

```bash
./gradlew :newm-chain:test
./gradlew :newm-chain-db:test
./gradlew :newm-tx-builder:test
```

### Lint (ktlint)

// turbo
```bash
./gradlew ktlintCheck
./gradlew ktlintFormat  # Auto-fix
```

---

## Architecture Patterns

### Layer Architecture

```
┌─────────────────────────────────────────┐
│            gRPC / Daemons               │
│  (NewmChainService, BlockDaemon, etc.)  │
├─────────────────────────────────────────┤
│          Repository / Client            │
│ (LedgerRepository, ChainRepository,     │
│  UTxORPC Clients, TransactionBuilder)   │
├─────────────────────────────────────────┤
│            Table / Entity               │
│     (Exposed Tables in newm-chain-db)   │
└─────────────────────────────────────────┘
```

### Koin DI Pattern
- DI modules live under `io.newm.chain.*` (`daemonsKoinModule`, `databaseKoinModule`, `grpcKoinModule`, `ledgerKoinModule`) and are registered in `DependencyInjectionInstall.kt`.
- Use `io.newm.chain.di.inject` for lazy injection where constructor injection is not available.

### Configuration Helpers
- Use `io.newm.chain.ktx` (`getConfigString`, `getConfigInt`, `getConfigLong`, `getConfigBoolean`, `getConfigSplitStrings`) to read from Ktor's `ApplicationEnvironment` / `ApplicationConfig`.

### Database Development
- Define tables in `newm-chain-db/src/main/kotlin/io/newm/chain/database/table/`.
- Write Flyway Kotlin migrations in `newm-chain-db/src/main/kotlin/io/newm/chain/database/migration/`.
- Scope all Exposed operations inside `transaction { ... }`.
