# NEWM Chain Architecture

## System Overview

`newm-chain` is a Cardano blockchain indexer, address and native-asset monitor, transaction builder, and gRPC server (`newmchain.NewmChain`).

```
┌───────────────────────────┐
│       gRPC Clients        │
│ (Bearer JWT, TLS/Plain)   │
└─────────────┬─────────────┘
              │ HTTP/2 gRPC (:3737)
              ▼
┌─────────────────────────────────────────────────────────────────┐
│                         newm-chain                              │
│  ┌─────────────────────┐  ┌────────────────┐  ┌──────────────┐  │
│  │  NewmChainService   │  │  BlockDaemon   │  │MonitorAddress│  │
│  │  (gRPC endpoints)   │  │ (chain sync)   │  │   Daemon     │  │
│  └──────────┬──────────┘  └───────┬────────┘  └──────┬───────┘  │
│             │                     │                  │          │
│  ┌──────────┴──────────┐  ┌───────┴──────────────────┴───────┐  │
│  │   newm-tx-builder   │  │     newm-chain-node-client       │  │
│  │ (CBOR tx building)  │  │ (UTxORPC: Sync / Query / Submit) │  │
│  └─────────────────────┘  └──────────────────┬───────────────┘  │
│                                              │                  │
│  ┌───────────────────────────────────────────┴───────────────┐  │
│  │                    newm-chain-db                          │  │
│  │          (Exposed ORM + Flyway + PostgreSQL)              │  │
│  └───────────────────────────────────────────────────────────┘  │
└───────────────────────────────┬─────────────────────────────────┘
                                │ UTxORPC (UDS or TCP)
                                ▼
                    ┌───────────────────────┐
                    │     Cardano Node      │
                    └───────────────────────┘
```

---

## Module Architecture

| Module | Package | Responsibility | Published to Maven Central |
|--------|---------|----------------|----------------------------|
| `newm-chain` | `io.newm.chain` | Main executable: gRPC server, `BlockDaemon`, `MonitorAddressDaemon`, Koin DI, Sentry, Flyway init | No (Shadow JAR / Docker) |
| `newm-chain-db` | `io.newm.chain.database` | Exposed tables, entities, repositories (`ChainRepository`, `LedgerRepository`, `UsersRepository`), Flyway Kotlin migrations | No |
| `newm-chain-grpc` | `io.newm.chain.grpc` | Protobuf contract (`newm_chain.proto`) and generated gRPC-Kotlin client/server stubs | `io.newm.server:newm-chain-grpc` |
| `newm-chain-node-client` | `io.newm.chain.node.client` | UTxORPC gRPC clients (`UtxoRpcChainSyncClient`, `UtxoRpcLedgerQueryClient`, `UtxoRpcTxSubmissionClient`) | No |
| `newm-chain-util` | `io.newm.chain.util` | Cardano cryptography (Blake2b, Bech32), CBOR decoding, chain point/slot math, client interfaces | `io.newm.server:newm-chain-util` |
| `newm-tx-builder` | `io.newm.txbuilder` | Cardano transaction construction, min-UTxO calculation, script/key signing | `io.newm.server:newm-tx-builder` |
| `ktor-grpc` | `io.newm.ktor.server.grpc` | Custom Ktor `ApplicationEngine` wrapping `io.grpc.ServerBuilder` | `io.newm.server:ktor-grpc` |
| `newm-objectpool` | `io.newm.objectpool` | Coroutine-friendly suspendable object pool | `io.newm:newm-objectpool` |

### Dependency Graph

```
newm-chain
├── ktor-grpc
├── newm-chain-db ──────────────► newm-chain-util
├── newm-chain-grpc
├── newm-chain-node-client ─────► newm-chain-util
├── newm-chain-util
├── newm-objectpool
└── newm-tx-builder ────────────► newm-chain-grpc, newm-chain-util
```

---

## Core Runtime Components (in `newm-chain`)

### Application Bootstrap (`Application.kt`)
1. Configures Logback log level (`INFO`, `DEBUG`, or `TRACE` via CLI args) and logs JVM startup info (`io.newm.chain.logging.printJvmCommandLine`).
2. Starts Ktor using `io.newm.ktor.server.grpc.EngineMain.main(args, GrpcConfig.init)`.
3. `Application.module()` initializes:
   - Sentry (`initializeSentry()`)
   - PostgreSQL connection pool (HikariCP) + Flyway migrations + Exposed (`initializeDatabase()`)
   - Koin DI (`installDependencyInjection()`)
   - Either CLI JWT user creation (`JWT <username>` arg) or background daemons (`initializeDaemons()`)

### gRPC Server & Security (`io.newm.chain.grpc`)
- **`GrpcConfig`**: Configures Netty gRPC keepalive, max connection age, `JwtAuthorizationServerInterceptor`, and optional PEM TLS with automatic 60-second hot-reload via Ayza `SSLFactory`.
- **`NewmChainService`**: Implements `newmchain.NewmChain` RPCs (live UTxOs, address/asset monitoring streams, transaction info, datum/stake/epoch queries, wallet derivation, transaction building, submission, and distributed mutexes).
- **`GrpcKoinModule`**: Wires `CardanoNodeChannelFactory` (UDS or TCP) and the UTxORPC clients into Koin.

### Background Daemons (`io.newm.chain.daemon`)
- **`Daemon`**: Base coroutine scope interface with `SupervisorJob`, `Dispatchers.IO`, and fatal exception handling.
- **`BlockDaemon`**: Syncs blocks from Cardano node via `ChainSyncClient`, persists chain blocks, UTxOs, native assets, metadata, stake registrations/delegations, and raw transactions into PostgreSQL, and handles rollbacks.
- **`MonitorAddressDaemon`**: Dedicated per-address chain sync/monitoring daemon for configured `newmchain.monitorAddresses`.

---

## Configuration & Deployment

- Configuration file: `newm-chain/src/main/resources/application.conf` (HOCON with env var overrides for database, JWT, gRPC port/TLS, Cardano node UTxORPC transport, Sentry).
- Container build: `newm-chain/Dockerfile` (builds `:newm-chain:shadowJar` and runs on `amazoncorretto:21-alpine` with ZGC).
- Local stack: `newm-chain/docker-compose.yml`.

---

**Last Updated:** December 2026
