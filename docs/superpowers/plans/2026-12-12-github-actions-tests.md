# GitHub Actions Tests Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Run Java 21 Maven tests in GitHub Actions for current development and pull requests.

**Architecture:** One read-only Java 21 job recursively checks out the repository and submodule, then executes the same Maven reactor tests validated locally.

**Tech Stack:** GitHub Actions, Java 21, Maven

**Spec:** `docs/superpowers/specs/2026-12-12-github-actions-tests-design.md`

## Global Constraints

- Do not alter application code, Travis/Sonar configuration, old release code, or unrelated PRs.
- Use `pull_request`, never `pull_request_target`; use no secrets and `contents: read`.
- Push only PR 13's existing `chore/java-21` branch with explicit user-approved changes.
- CircleCI application administration is outside scope.

## Review Focus

- Forgetting recursive submodules would cause missing-project compilation; verify the checked-out submodule and compiled reactor in the Actions run.
- Wrong working directory would miss the parent POM; use its explicit path with Maven `--file`.
- Java 21 and branch filtering must match current development, not old released 0.02.06; verify Actions runtime and PR event details.
- Excess permissions/secrets could expose fork PRs to risk; verify read-only contents and no secrets or elevated PR event.

---

### Task 1: Add and Verify Maven Test Workflow

**Files:**
- Create: `.github/workflows/maven-test.yml`
- Create: `docs/superpowers/specs/2026-12-12-github-actions-tests-design.md`
- Create: `docs/superpowers/plans/2026-12-12-github-actions-tests.md`

**Interfaces:**
- Consumes: Existing `chore/java-21` PR branch and Maven test command.
- Produces: A passing GitHub Actions Java 21 test job on PR 13.

- [ ] **Step 1: Capture failing CI baseline**

PR 13's CircleCI Pipeline is ERROR; no repository CircleCI or Actions workflow exists. CircleCI is not branch-protected.

- [ ] **Step 2: Add the workflow**

Implement the triggers, checkout, Java version, permissions, and command exactly as described by the design.

- [ ] **Step 3: Validate locally**

Run `actionlint` if installed, otherwise parse the YAML safely using available tools. Run the identical Maven command with installed Java 21. Ensure it finishes successfully and leaves no tracked generated artifacts.

- [ ] **Step 4: Commit and push the approved change**

Review staging explicitly; omit `.idea/`, `target/`, default-branch administration records, and generated files. Use a conventional `ci:` commit, attribution, and push the existing PR branch.

- [ ] **Step 5: Verify actual Actions execution**

Find the workflow run for the new PR head and watch it to completion. Read logs for its Linux/Java runtime, recursive submodule setup, and reactor results. Do not claim success without both workflow and tests passing.
