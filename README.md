# NEWM Chain

Cardano blockchain indexer, monitor, gRPC interface, and transaction builder written 100% in [Kotlin](https://kotlinlang.org) on Java 21.

## Modules

| Module | Description |
|--------|-------------|
| `newm-chain` | Cardano blockchain indexer/monitor and gRPC server (`newmchain.NewmChain`) |
| `newm-chain-db` | PostgreSQL persistence layer (Exposed ORM) and Flyway migrations |
| `newm-chain-grpc` | Protobuf & gRPC service definitions and generated Kotlin stubs |
| `newm-chain-node-client` | UTxORPC Cardano node client over UDS or TCP |
| `newm-chain-util` | Cardano cryptography, CBOR, address, and chain utility functions |
| `newm-tx-builder` | Cardano transaction builder |
| `ktor-grpc` | Custom Ktor gRPC application engine |
| `newm-objectpool` | Suspendable object pool utilities |

## Setup Environment

### IntelliJ IDEA
[IntelliJ IDEA](https://www.jetbrains.com/idea) is used for development.

### Building & Testing

```bash
./gradlew build
./gradlew test
./gradlew :newm-chain:shadowJar
```

### Ktlint
[Ktlint](https://ktlint.github.io/) is used in CI to lint the codebase for every PR.

The project contains a pre-commit hook to run Ktlint for every commit. To enable it, install Ktlint and run:

```bash
git config core.hooksPath .githooks
```

You can also format via Gradle:

```bash
./gradlew ktlintFormat
```

### Running Locally

See `newm-chain/docker-compose.yml`, `newm-chain/Dockerfile`, and `newm-chain/src/main/resources/application.conf` for container and local configuration details.

## License

```
Copyright 2022-2026 Project NEWM
Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at
  http://www.apache.org/licenses/LICENSE-2.0
Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```
