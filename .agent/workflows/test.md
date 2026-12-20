---
description: Run test suites for all modules
---

# Test Workflow

Quick commands for running tests across NEWM Chain modules.

## Quick Commands

### Run All Tests

// turbo
```bash
./gradlew test
```

### Run Specific Module Tests

```bash
./gradlew :newm-chain:test
./gradlew :newm-chain-db:test
./gradlew :newm-chain-node-client:test
./gradlew :newm-chain-util:test
./gradlew :newm-tx-builder:test
./gradlew :ktor-grpc:test
./gradlew :newm-objectpool:test
```

### Run a Single Test Class

```bash
./gradlew :newm-chain:test --tests "io.newm.chain.grpc.QueryTransactionInfoServiceTest"
./gradlew :newm-chain-db:test --tests "io.newm.chain.database.repository.QueryTransactionInfoRepositoryTest"
./gradlew :newm-tx-builder:test --tests "io.newm.txbuildertest.TransactionBuilderTest"
```

---

## Test Stack

- **JUnit 6** (`junit-jupiter`)
- **MockK** for mocking
- **Google Truth** for assertions
- **Kotlinx Coroutines Test**
- **Testcontainers (PostgreSQL)** for database repository tests
- **gRPC InProcess** for gRPC client/service tests
