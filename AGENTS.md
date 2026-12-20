# NEWM Chain AI Agent Instructions

> **For all AI coding assistants.** This file provides a starting point for understanding the NEWM Chain codebase.

---

## Quick Start

**Read the full documentation:** [`.agent/readme.md`](./.agent/readme.md)

The `.agent/` directory contains documentation organized for AI agents:

| Folder | Purpose | When to Read |
|--------|---------|--------------|
| `.agent/system/` | Architecture and database schema | Understanding system design |
| `.agent/task/` | Past PRDs and implementation plans | Before implementing new features |
| `.agent/SOPs/` | Standard operating procedures | When encountering known issues |
| `.agent/workflows/` | Step-by-step guides | When executing specific tasks |
| `.agent/skills/` | Specialized skills (`newm-chain-grpc`, `cbor-encoding-decoding`, `git-commit-formatter`) | When performing those tasks |

---

## Available Workflows

Use these slash commands to access workflows:

| Command | Description |
|---------|-------------|
| `/build` | Build all project modules |
| `/test` | Run test suites |
| `/backend` | Backend Kotlin development |
| `/backend_dependencies` | Check and update dependencies |
| `/database` | Database migrations |
| `/kotlin_migration` | Java to Kotlin migration |
| `/update-doc` | Update this documentation |

---

## Project Overview

**NEWM Chain** is the Cardano blockchain indexer, address/asset monitor, transaction builder, and gRPC server for Project NEWM.

### Tech Stack

| Layer | Technology |
|-------|------------|
| Language & Runtime | Kotlin 2.x on Java 21 |
| Server / RPC | Ktor + custom `ktor-grpc` engine, gRPC-Kotlin, Protobuf |
| Cardano Node Client | UTxORPC gRPC (`newm-chain-node-client`) |
| CBOR / Crypto | `kotlinx-cbor` (Cardano), BouncyCastle, EdDSA |
| ORM & Migrations | Exposed + Flyway + HikariCP |
| DI | Koin |
| Database | PostgreSQL |
| Caching / Monitoring | Caffeine, Sentry |

### Key Modules

| Module | Responsibility |
|--------|----------------|
| `newm-chain` | Cardano blockchain indexer/monitor daemons and gRPC server |
| `newm-chain-db` | Exposed tables, repositories, and Flyway migrations |
| `newm-chain-grpc` | `.proto` schema (`newm_chain.proto`) and generated gRPC Kotlin stubs |
| `newm-chain-node-client` | UTxORPC client for Cardano node sync, ledger queries, and tx submission |
| `newm-chain-util` | Cardano cryptography, Bech32/Blake2b, CBOR, and chain utilities |
| `newm-tx-builder` | Cardano transaction building, fee/min-UTxO calculation, signing |
| `ktor-grpc` | Custom Ktor `ApplicationEngine` hosting gRPC Netty server |
| `newm-objectpool` | Suspendable object pooling utilities |

---

## Important Patterns

### gRPC Service (`newm-chain`)
- Proto source of truth: `newm-chain-grpc/src/main/proto/newm_chain.proto`
- Service implementation: `io.newm.chain.grpc.NewmChainService`
- Authentication: `JwtAuthorizationServerInterceptor` (Bearer JWT)
- Background sync/monitoring daemons implement `io.newm.chain.daemon.Daemon` and are registered via `daemonsKoinModule`

### Database (`newm-chain-db` — Exposed ORM)
```kotlin
object ChainTable : LongIdTable(name = "chain") {
    val blockNumber = long("block_number")
    val slotNumber = long("slot_number")
    val hash = text("hash")
}
```
- Flyway Kotlin migrations live in `newm-chain-db/src/main/kotlin/io/newm/chain/database/migration/` (`V1__...` through `V17__...`).

---

## Before You Start

1. Read [`.agent/readme.md`](./.agent/readme.md) for the full documentation index
2. Check [`.agent/system/architecture.md`](./.agent/system/architecture.md) for the system overview
3. Review relevant workflows in [`.agent/workflows/`](./.agent/workflows/)

---

## Security Notes

- Never commit secrets, JWT tokens, signing keys (`*.skey`), or credentials
- Configure secrets via environment variables / `application.conf` overrides
- gRPC endpoints require JWT Bearer authentication via `JwtAuthorizationServerInterceptor`
