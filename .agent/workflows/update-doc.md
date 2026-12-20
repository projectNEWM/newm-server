---
description: Update agent documentation based on codebase changes
---

# Documentation Update Workflow

This workflow guides updating the `.agent/` documentation to reflect codebase changes.

## When to Update

Run this workflow when:

- Adding new modules or significant features
- Changing `newm_chain.proto` gRPC endpoints or behaviors
- Modifying `newm-chain-db` database schema or migrations
- Adding new workflows or processes
- Resolving issues that should become SOPs
- Completing a feature that should be documented in `.agent/task/`

---

## Quick Update Procedure

### Step 1: Identify What Changed

```bash
# Recent commits
git log --oneline -20

# Changed files
git diff --name-only HEAD~10

# Files changed in specific module
git diff --name-only HEAD~10 -- newm-chain/ newm-chain-db/
```

### Step 2: Update Relevant Documentation

| Change Type | Files to Update |
|-------------|-----------------|
| Architecture / module changes | `.agent/system/architecture.md` |
| Database / migration changes | `.agent/system/database-schema.md` |
| gRPC skill / endpoint tooling | `.agent/skills/newm-chain-grpc/SKILL.md` |
| New workflow | `.agent/workflows/{name}.md` |
| Resolved issue | `.agent/SOPs/{category}/{name}.md` |
| Completed feature | `.agent/task/{domain}/{feature}.md` |

### Step 3: Update Index

If adding or removing files, update `.agent/readme.md`, `AGENTS.md`, and `CLAUDE.md` to stay in sync.

### Step 4: Validate

1. Check all internal markdown links resolve
2. Verify command examples work
3. Confirm documentation matches current code
