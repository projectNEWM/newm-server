---
description: Build all project modules
---

# Build Workflow

Quick commands and procedures for building all NEWM Chain modules.

## Quick Commands

### Full Build

// turbo
```bash
./gradlew build
```

### Fat JAR (for deployment)

// turbo
```bash
./gradlew :newm-chain:shadowJar
```

### Clean Build

// turbo
```bash
./gradlew clean build
```

### Module-Specific Builds

```bash
./gradlew :newm-chain:build
./gradlew :newm-chain-db:build
./gradlew :newm-chain-grpc:build
./gradlew :newm-chain-node-client:build
./gradlew :newm-chain-util:build
./gradlew :newm-tx-builder:build
./gradlew :ktor-grpc:build
./gradlew :newm-objectpool:build
```

### Lint Check

// turbo
```bash
./gradlew ktlintCheck
```

### Docker Image Build

```bash
docker build -f newm-chain/Dockerfile -t newm-chain:latest .
```
