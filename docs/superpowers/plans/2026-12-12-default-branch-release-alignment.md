# Default Branch and Release Alignment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make `main` the 0.02.06 release branch while retaining current 0.03.00-SNAPSHOT development.

**Architecture:** Preserve existing history through branch references only. Create rollback and release references before moving the default branch, then move PR targets before deleting old `master`.

**Tech Stack:** Git, GitHub CLI

**Spec:** `docs/superpowers/specs/2026-12-12-default-branch-release-alignment-design.md`

## Global Constraints

- Do not modify source files, tags, commit hashes, `.idea/`, `target/`, or Java 21 branches.
- Preserve the former master as `release/0.3.0` and `archive/master-before-release-realignment`.
- Verify every shared change before continuing; never force-push or rewrite history.
- Do not merge current PRs or alter their head branches.

## Review Focus

- A mistaken release reference could silently move the default to non-release code; verify the tag's version and exact dereferenced commit before pushing.
- Deleting `master` before PR retargeting could close PRs automatically; verify all open PR bases before deletion.
- Missing rollback references would make recovery difficult; verify remote archive and release SHAs before default changes.
- Local branch/upstream state may differ from remote state; inspect and explicitly align both after the remote operation.

---

### Task 1: Re-align Release and Development Branches

**Files:**
- No file modifications.

**Interfaces:**
- Consumes: `Simple-Marauroa-0.02.06` at `ddc5728c` and former master at `1e73e7ea`.
- Produces: `main` at the release; `release/0.3.0` at development; preserved PR heads.

- [x] **Step 1: Capture and verify current state**

Fetch remote refs. Confirm local `master` equals `origin/master`, the release tag dereferences to `ddc5728c`, its parent POM declares `0.02.06`, and exactly PRs 6, 7, 12, and 13 target `master`. Record their head SHAs. Check for conflicting `main`, release, or archive branches before creating them. Abort on unexpected state.

- [x] **Step 2: Create rollback, development, and release references**

Push current `master` to `archive/master-before-release-realignment` and `release/0.3.0`; push the exact release-tag commit to new `main`. Use explicit refspecs, with no force. Verify their remote commit IDs.

- [x] **Step 3: Preserve all open PRs before deleting their base**

For each captured open PR, use `gh pr edit --base release/0.3.0`. Re-read each PR and confirm it is open, retains the original head SHA, and has base `release/0.3.0`. Do not continue on failure.

- [x] **Step 4: Move the default branch and remove old master**

Set GitHub default branch to `main`. Verify it through `gh repo view`. Only then delete remote `master`, prune local remote refs, and set `origin/HEAD` to `origin/main`.

- [x] **Step 5: Align local references and report**

Rename local `master` to `main`, move it to the verified release commit, create local `release/0.3.0` at former master, and set upstreams. Leave `chore/java-21` checked out. Verify local and remote branch SHAs and PR states, and report rollback instructions.
