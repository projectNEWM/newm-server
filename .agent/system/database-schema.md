# NEWM Chain Database Schema

> **PostgreSQL database managed by `newm-chain-db` via Exposed ORM and Flyway Kotlin migrations.**

---

## Overview

- **ORM:** Exposed (`org.jetbrains.exposed.v1`)
- **Connection Pool:** HikariCP (configured in `newm-chain/src/main/kotlin/io/newm/chain/database/DatabaseInit.kt`)
- **Migrations:** Kotlin `BaseJavaMigration` classes in `newm-chain-db/src/main/kotlin/io/newm/chain/database/migration/`
- **Tables:** `newm-chain-db/src/main/kotlin/io/newm/chain/database/table/`
- **Entities:** `newm-chain-db/src/main/kotlin/io/newm/chain/database/entity/`
- **Repositories:** `newm-chain-db/src/main/kotlin/io/newm/chain/database/repository/`

---

## Tables

| Exposed Object | SQL Table Name | Purpose |
|----------------|----------------|---------|
| `ChainTable` | `chain` | Synced Cardano block headers (block number, slot number, hash, timestamps, rollback tracking) |
| `LedgerTable` | `ledger` | Indexed ledger addresses |
| `LedgerUtxosTable` | `ledger_utxos` | Live and spent UTxOs (hash, ix, address, lovelace, datum/inline datum, script ref, created/spent slots) |
| `LedgerUtxoAssetsTable` | `ledger_utxo_assets` | Native asset balances attached to each UTxO |
| `LedgerUtxosHistoryTable` | `ledger_utxos_history` | Historical UTxO records |
| `LedgerAssetsTable` | `ledger_assets` | Distinct Cardano native assets (policy ID, hex name, supply/metadata linkage) |
| `LedgerAssetMetadataTable` | `ledger_asset_metadata` | CIP-25 / CIP-68 native asset metadata key-value tree |
| `RawTransactionsTable` | `raw_transactions` | Raw CBOR transactions stored for indexed blocks |
| `PaymentStakeAddressTable` | `payment_stake_addresses` | Mapping between payment credentials/addresses and stake addresses |
| `StakeRegistrationsTable` | `stake_registrations` | Stake key registration events |
| `StakeDelegationsTable` | `stake_delegations` | Stake pool delegation events |
| `MonitoredAddressChainTable` | `monitored_address_chain` | Chain sync checkpoints for `MonitorAddressDaemon` |
| `AddressTxLogTable` | `address_tx_log` | Persisted address transaction monitoring stream events |
| `NativeAssetMonitorLogTable` | `native_asset_log` | Persisted native asset mint/burn/metadata monitoring stream events |
| `TransactionLogTable` | `transaction_log` | Submitted/observed transaction log entries |
| `UsersTable` | `api_users` | Authorized gRPC API users for JWT authentication |

---

## Repositories

- **`ChainRepository` / `ChainRepositoryImpl`**: Block tip queries, block insertion, rollback deletion, monitored address chain checkpoints.
- **`LedgerRepository` / `LedgerRepositoryImpl`**: UTxO queries, native asset & metadata lookup, stake/delegation queries, address/asset monitor logs, transaction info queries, ledger updates on block apply/rollback.
- **`UsersRepository` / `UsersRepositoryImpl`**: API user lookup (with 15-minute Caffeine cache) and management for JWT verification.

---

## Flyway Migrations

Migrations are executed automatically on startup by `FlywayPlugin` in `DatabaseInit.kt` from package `io.newm.chain.database.migration`:

- `V1__InitialCreation.kt` — Base `chain`, `ledger`, `ledger_utxos`, `ledger_assets`, `ledger_utxo_assets`, stake/raw tx tables
- `V2__CreateLedgerAssetMetadata.kt` — `ledger_asset_metadata`
- `V3__AlterLedgerUtxos.kt`, `V5__AlterLedgerUtxos.kt`, `V16__AlterLedgerUtxos.kt`, `V17__AlterLedgerUtxos.kt` — UTxO schema and index evolutions
- `V4__CreateUsers.kt` — `api_users`
- `V6__CreateAddressTxLog.kt` — `address_tx_log`
- `V7__DropKeys.kt` — Drop legacy key table
- `V8__AlterLedgerAssets.kt` — `ledger_assets` updates
- `V9__CreateNativeAssetLog.kt` — `native_asset_log`
- `V10__AlterLedgerAssetMetadata.kt` — `ledger_asset_metadata` updates
- `V11__CreateLedgerUtxoHistory.kt` — `ledger_utxos_history`
- `V12__AlterNativeAssetLogAddressTxLog.kt` — Log table schema updates
- `V13__CreateMonitoredAddressChain.kt` — `monitored_address_chain`
- `V14__CleanupIndexes.kt`, `V15__CleanupIndexes.kt` — Index optimizations
- `V18__AddLedgerUtxosUnspentIndex.kt` — Partial index on `ledger_utxos (ledger_id) WHERE block_spent IS NULL`

### Adding a New Migration
1. Create `V{N}__{Description}.kt` in `newm-chain-db/src/main/kotlin/io/newm/chain/database/migration/` extending `BaseJavaMigration`.
2. Update the corresponding Exposed `Table` / `Entity` / `Repository` classes in `newm-chain-db`.
3. Verify against PostgreSQL (e.g. via Testcontainers in `:newm-chain-db:test` or local `newm-chain/docker-compose.yml`).

---

**Last Updated:** December 2026
