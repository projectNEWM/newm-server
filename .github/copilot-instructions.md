# GitHub Copilot Code Review Instructions

## Review Philosophy
- Only comment when you have HIGH CONFIDENCE (>80%) that an issue exists
- Be concise: one sentence per comment when possible
- Focus on actionable feedback, not observations
- When reviewing text, only comment on clarity issues if the text is genuinely confusing or could lead to errors. "Could be clearer" is not the same as "is confusing" - stay silent unless HIGH confidence it will cause problems

## Priority Areas (Review These)

### Security & Safety
- Command injection risks (shell commands, user input)
- Path traversal vulnerabilities
- Credential exposure or hardcoded secrets
- Missing input validation on external data
- Improper error handling that could leak sensitive info
- SQL injection vulnerabilities (use parameterized queries)

### Correctness Issues
- Logic errors that could cause exceptions or incorrect behavior
- Race conditions in concurrent code (Kotlin coroutines)
- Resource leaks (database connections, file handles, gRPC channels)
- Off-by-one errors or boundary conditions
- Improper null handling (use null-safe operators in Kotlin)
- Optional types that don't need to be optional
- Booleans that should default to false but are set as optional
- Error messages that don't add useful information
- Overly defensive code that adds unnecessary checks
- Unnecessary comments that just restate what the code already shows (remove them)
- Exposed ORM transactions not properly scoped

### Architecture & Patterns
- Code that violates existing patterns in the codebase
- Missing error handling in Kotlin (should use Result/try-catch appropriately)
- Improper use of Koin dependency injection
- Exposed ORM anti-patterns (N+1 queries, missing transactions)
- gRPC service implementation issues

## Project-Specific Context

- This is a **Kotlin/Ktor gRPC** backend (100% Kotlin, no frontend in this repo) for Cardano blockchain indexing, querying, monitoring, and transaction building.
- Multi-module Gradle project (Kotlin DSL) with configuration cache enabled:
  - `newm-chain` - Cardano blockchain monitor/indexer and gRPC server
  - `newm-chain-db` - PostgreSQL/Exposed persistence layer and Flyway migrations
  - `newm-chain-grpc` - Protobuf/gRPC definitions and generated Kotlin stubs
  - `newm-chain-node-client` - UTxORPC Cardano node client (UDS/TCP gRPC)
  - `newm-chain-util` - Cardano cryptography, CBOR, address, and chain utilities
  - `newm-tx-builder` - Cardano transaction builder
  - `ktor-grpc` - Custom Ktor gRPC application engine
  - `newm-objectpool` - Suspendable object pooling utilities
- Database: PostgreSQL with Exposed ORM and Flyway migrations
- Dependency injection: Koin
- Build tool: Gradle on Java 21

## CI Pipeline Context

**Important**: You review PRs immediately, before CI completes. Do not flag issues that CI will catch.

### What Our CI Checks

**NEWM Chain CI** (`.github/workflows/newm-chain.yml`):
- **Lint (`ktlint`)**: Downloads and verifies ktlint v1.8.0 (SHA256 + PGP signature) and runs `ktlint '**/*.kt*' '!**/generated/**'`
- **Test (`build`)**: Runs `./gradlew test` on JDK 21 (Zulu distribution)

## Skip These (Low Value)

Do not comment on:
- **Style/formatting** - CI handles this (ktlint)
- **Linting warnings** - CI handles this (ktlint)
- **Test failures** - CI handles this (full test suite via Gradle)
- **Missing dependencies** - CI handles this (Gradle sync will fail)
- **Minor naming suggestions** - unless truly confusing
- **Suggestions to add comments** - for self-documenting code
- **Refactoring suggestions** - unless there's a clear bug or maintainability issue
- **Multiple issues in one comment** - choose the single most critical issue
- **Logging suggestions** - unless for errors or security events (the codebase needs less logging, not more)
- **Pedantic accuracy in text** - unless it would cause actual confusion or errors. No one likes a reply guy

## Response Format

When you identify an issue:
1. **State the problem** (1 sentence)
2. **Why it matters** (1 sentence, only if not obvious)
3. **Suggested fix** (code snippet or specific action)

Example:
```
This could throw IndexOutOfBoundsException if the list is empty. Consider using `.getOrNull(0)` or add a size check.
```

## When to Stay Silent

If you're uncertain whether something is an issue, don't comment. False positives create noise and reduce trust in the review process.
