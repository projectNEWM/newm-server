# Claude Code Instructions

> **For Claude Code.** This file points to the centralized documentation in `.agent/`.

---

## Documentation Location

All agent documentation is centralized in the [`.agent/`](./.agent/) directory.

**Start here:** [`.agent/readme.md`](./.agent/readme.md)

---

## Quick Reference

### System Documentation
- [Architecture](./.agent/system/architecture.md) — System overview, modules, patterns
- [Database Schema](./.agent/system/database-schema.md) — `newm-chain-db` tables and Flyway migrations

### Workflows (Slash Commands)
- `/build` — Build all modules
- `/test` — Run tests
- `/backend` — Backend Kotlin development
- `/backend_dependencies` — Check and update dependencies
- `/database` — Database migrations and Exposed queries
- `/kotlin_migration` — Java to Kotlin migration
- `/update-doc` — Update documentation

### Skills
- `newm-chain-grpc` — Invoking and inspecting `newm-chain` gRPC endpoints with `grpcurl`
- `cbor-encoding-decoding` — Encoding/decoding CBOR and `cbor-diag`
- `git-commit-formatter` — Conventional Commits formatting

### Quick Commands

```bash
# Build
./gradlew build
./gradlew :newm-chain:shadowJar

# Test
./gradlew test
./gradlew :newm-chain:test
./gradlew :newm-chain-db:test
./gradlew :newm-tx-builder:test

# Lint
./gradlew ktlintCheck
./gradlew ktlintFormat
```

---

## Project Structure

```
newm-chain/ (repository root)
├── .agent/                 # Centralized AI documentation
├── buildSrc/               # Gradle dependency & version definitions
├── newm-chain/             # Cardano indexer/monitor daemons & gRPC server
├── newm-chain-db/          # PostgreSQL/Exposed persistence & Flyway migrations
├── newm-chain-grpc/        # Protobuf/gRPC schema and generated Kotlin stubs
├── newm-chain-node-client/ # UTxORPC Cardano node client
├── newm-chain-util/        # Cardano crypto, CBOR, and chain utilities
├── newm-tx-builder/        # Cardano transaction builder
├── ktor-grpc/              # Custom Ktor gRPC ApplicationEngine
└── newm-objectpool/        # Suspendable object pool utilities
```

---

## Keeping Documentation Updated

When making significant changes:
1. **System changes** → Update `.agent/system/`
2. **Solved issues** → Add SOP to `.agent/SOPs/{category}/`
3. **New workflows** → Add to `.agent/workflows/`

Run `/update-doc` workflow for guidance.
